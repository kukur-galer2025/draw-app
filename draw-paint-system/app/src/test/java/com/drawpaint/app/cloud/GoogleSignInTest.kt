package com.drawpaint.app.cloud

import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialProviderConfigurationException
import androidx.credentials.exceptions.GetCredentialUnknownException
import androidx.credentials.exceptions.NoCredentialException
import com.drawpaint.app.data.cloud.ApiException
import com.drawpaint.app.data.cloud.Cloud
import com.drawpaint.app.data.cloud.CloudApi
import com.drawpaint.app.ui.GoogleSignIn
import com.drawpaint.app.ui.cloudError
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetSocketAddress

/** Masuk dengan Google sejauh yang bisa diuji tanpa Google: percakapan dengan server, dan alasan kalau gagal. */
class GoogleSignInTest {
    private val asked = ArrayList<Pair<String, JSONObject>>()
    /** Jawaban per alamat, dari isi permintaannya. */
    private var answer: (String, JSONObject) -> Pair<Int, String> = { _, _ -> 404 to "{}" }
    private val http = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        createContext("/") { x ->
            val body = x.requestBody.readBytes().decodeToString()
            val sent = if (body.isBlank()) JSONObject() else JSONObject(body)
            val at = "${x.requestMethod} ${x.requestURI.path}"
            asked += at to sent
            val (status, said) = answer(at, sent)
            val bytes = said.toByteArray()
            x.responseHeaders.add("Content-Type", "application/json")
            x.sendResponseHeaders(status, bytes.size.toLong()); x.responseBody.use { it.write(bytes) }
        }
        start()
    }
    private val account = MemoryAccount("http://127.0.0.1:${http.address.port}")
    private val cloud = Cloud(account)

    @After fun stop() = http.stop(0)

    private fun user(hasPassword: Boolean) = """{"id":7,"name":"Sari","email":"sari@contoh.id","color":"#3949AB","has_password":$hasPassword}"""

    @Test fun theButtonNeedsAServerThatOffersIt() = runBlocking {
        for ((config, want) in listOf("""{"google":{"client_id":"abc.apps"}}""" to "abc.apps", """{"google":null}""" to null, """{"google_login":true}""" to null)) {
            answer = { _, _ -> 200 to config }
            assertEquals(config, want, cloud.googleClient())
        }
        // Alamat yang sedang diketik ditanya langsung, tanpa mengubah server yang tersimpan.
        val saved = account.server; account.server = "http://127.0.0.1:1"
        answer = { _, _ -> 200 to """{"google":{"client_id":"lain.apps"}}""" }
        assertEquals("lain.apps", cloud.googleClient("$saved/"))
        assertEquals("http://127.0.0.1:1", account.server)
    }

    @Test fun anOldAccountIsConnectedOnceWithItsPassword() = runBlocking {
        val said = "Email ini sudah punya akun. Masukkan kata sandinya sekali untuk menghubungkannya dengan Google."
        answer = { _, sent ->
            if (sent.optString("password") == "rahasia-lama") 200 to """{"token":"t1","user":${user(true)}}"""
            else 409 to JSONObject().put("code", "password_needed").put("email", "sari@contoh.id").put("message", said).toString()
        }
        val e = runCatching { cloud.loginGoogle("token-google") }.exceptionOrNull() as ApiException
        assertEquals(Cloud.PASSWORD_NEEDED, e.code)
        assertEquals("sari@contoh.id", e.body?.optString("email"))
        assertEquals(said, cloudError(e))
        assertFalse("belum masuk", account.signedIn)
        assertFalse(asked.last().second.has("password"))

        assertTrue(cloud.loginGoogle("token-google", "rahasia-lama").hasPassword)
        assertEquals("token-google", asked.last().second.getString("id_token"))
        assertTrue(account.signedIn); assertEquals("t1", account.token)
    }

    @Test fun anAccountWithoutPasswordIsDeletedWithGoogle() = runBlocking {
        answer = { at, _ -> if (at.startsWith("DELETE")) 200 to "{}" else 200 to """{"token":"t2","user":${user(false)}}""" }
        assertFalse(cloud.loginGoogle("token-google").hasPassword)
        cloud.deleteAccount(password = "", idToken = "token-baru")
        assertEquals("DELETE /api/v1/me", asked.last().first)
        assertEquals("token-baru", asked.last().second.getString("id_token"))
        assertFalse(asked.last().second.has("password"))
        assertFalse(account.signedIn)
    }

    @Test fun serversFromBeforeThisFieldMeanAPassword() =
        assertTrue(CloudApi.userFrom(JSONObject("""{"id":7,"name":"Sari","email":"sari@contoh.id"}""")).hasPassword)

    @Test fun closingThePickerIsNotAFailure() {
        assertNull(GoogleSignIn.whyNot(GetCredentialCancellationException("activity is cancelled by the user.")))
        val unknown = GoogleSignIn.whyNot(GetCredentialCancellationException("[16] Account reauth failed."))
        assertNotNull(unknown)
        val others = listOf(NoCredentialException("x"), GetCredentialProviderConfigurationException("x"), GetCredentialUnknownException("x")).map { GoogleSignIn.whyNot(it) }
        assertEquals("tiap sebab punya kalimat sendiri", 4, (others + unknown).filterNotNull().toSet().size)
        assertEquals("kalimatnya tampil apa adanya", unknown, cloudError(GoogleSignIn.Failed(unknown!!)))
    }
}
