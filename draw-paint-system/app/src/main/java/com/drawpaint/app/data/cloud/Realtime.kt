package com.drawpaint.app.data.cloud

import com.drawpaint.app.data.text
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.min

/** Info websocket dari GET /api/v1/config. */
data class RealtimeConfig(val key: String, val host: String, val port: Int, val scheme: String) {
    val url get() = "${if (scheme == "https") "wss" else "ws"}://$host:$port/app/$key?protocol=7&client=drawpaint-android&version=1.0"

    companion object {
        fun from(o: JSONObject) = RealtimeConfig(o.getString("key"), o.getString("host"), o.optInt("port", 443), o.text("scheme", "https"))
    }
}

/**
 * Klien protokol Pusher (yang dipakai Laravel Reverb) di atas OkHttp WebSocket.
 * Menyambung ulang sendiri dengan jeda bertahap, dan berlangganan ulang semua channel.
 */
class RealtimeClient(
    private val api: CloudApi,
    private val config: RealtimeConfig,
    private val scope: CoroutineScope,
) {
    /** (event, data JSON atau null) per channel. */
    fun interface Handler { fun onEvent(event: String, data: JSONObject?) }

    private val handlers = ConcurrentHashMap<String, Handler>()
    private var ws: WebSocket? = null
    private var active = false
    private var attempt = 0
    private var pinger: Job? = null

    private val _socketId = MutableStateFlow<String?>(null)
    val socketId: StateFlow<String?> = _socketId
    private val _connected = MutableStateFlow(false)
    val connected: StateFlow<Boolean> = _connected

    fun connect() {
        if (active) return
        active = true
        open()
    }

    fun disconnect() {
        active = false
        pinger?.cancel()
        ws?.close(1000, "bye")
        ws = null
        _connected.value = false
        _socketId.value = null
    }

    fun subscribe(channel: String, handler: Handler) {
        handlers[channel] = handler
        _socketId.value?.let { sid -> scope.launch { authorizeAndSubscribe(channel, sid) } }
    }

    fun unsubscribe(channel: String) {
        handlers.remove(channel)
        send(JSONObject().put("event", "pusher:unsubscribe").put("data", JSONObject().put("channel", channel)))
    }

    /** Client event ke anggota lain (nama otomatis diberi awalan client-). */
    fun whisper(channel: String, event: String, data: JSONObject) {
        send(JSONObject().put("event", "client-$event").put("channel", channel).put("data", data))
    }

    private fun send(o: JSONObject) { ws?.send(o.toString()) }

    private fun open() {
        val req = Request.Builder().url(config.url).build()
        ws = CloudApi.http.newWebSocket(req, object : WebSocketListener() {
            override fun onMessage(webSocket: WebSocket, text: String) = handle(text)
            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) = dropped()
            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) = dropped()
        })
    }

    private fun dropped() {
        _connected.value = false
        _socketId.value = null
        pinger?.cancel()
        if (!active) return
        val wait = min(30_000L, 1_000L shl min(attempt, 5))
        attempt++
        scope.launch { delay(wait); if (active) open() }
    }

    private fun handle(text: String) {
        val msg = runCatching { JSONObject(text) }.getOrNull() ?: return
        val event = msg.text("event")
        // Pusher mengirim data sebagai string JSON.
        val data = msg.opt("data").let { d ->
            when (d) {
                is JSONObject -> d
                is String -> runCatching { JSONObject(d) }.getOrNull()
                else -> null
            }
        }
        when (event) {
            "pusher:connection_established" -> {
                val sid = data?.text("socket_id") ?: return
                attempt = 0
                _socketId.value = sid
                _connected.value = true
                startPinger(data.optInt("activity_timeout", 30))
                handlers.keys.forEach { ch -> scope.launch { authorizeAndSubscribe(ch, sid) } }
            }
            "pusher:ping" -> send(JSONObject().put("event", "pusher:pong").put("data", JSONObject()))
            "pusher:error" -> Unit
            else -> {
                val channel = msg.text("channel")
                handlers[channel]?.onEvent(event, data)
            }
        }
    }

    private fun startPinger(activitySec: Int) {
        pinger?.cancel()
        pinger = scope.launch {
            while (isActive) {
                delay((activitySec.coerceIn(10, 120) * 1000L * 3) / 4)
                send(JSONObject().put("event", "pusher:ping").put("data", JSONObject()))
            }
        }
    }

    private suspend fun authorizeAndSubscribe(channel: String, socketId: String) {
        val data = JSONObject().put("channel", channel)
        if (channel.startsWith("private-") || channel.startsWith("presence-")) {
            val auth = runCatching { api.broadcastAuth(socketId, channel) }.getOrElse { e ->
                handlers[channel]?.onEvent("drawpaint:subscription_error", JSONObject().put("message", e.message ?: "")
                    .put("status", (e as? ApiException)?.status ?: 0))
                return
            }
            data.put("auth", auth.getString("auth"))
            auth.text("channel_data").takeIf { it.isNotEmpty() }?.let { data.put("channel_data", it) }
        }
        if (_socketId.value == socketId) send(JSONObject().put("event", "pusher:subscribe").put("data", data))
    }
}
