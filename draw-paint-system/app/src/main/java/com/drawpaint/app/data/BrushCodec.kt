package com.drawpaint.app.data

import com.drawpaint.app.engine.BrushSettings
import org.json.JSONObject

/** BrushSettings <-> JSON, untuk preset kustom (BR-06) dan goresan vektor. */
object BrushCodec {
    fun toJson(b: BrushSettings): JSONObject = JSONObject().apply {
        put("id", b.id); put("name", b.name); put("size", b.size.toDouble()); put("color", b.color)
        put("flow", b.flow.toDouble()); put("hardness", b.hardness.toDouble()); put("spacing", b.spacing.toDouble())
        put("minSizeRatio", b.minSizeRatio.toDouble()); put("sizePressure", b.sizePressure)
        put("pressureOpacity", b.pressureOpacity); put("grain", b.grain.toDouble()); put("grainScale", b.grainScale.toDouble())
        put("aspect", b.aspect.toDouble()); put("angle", b.angle.toDouble()); put("angleJitter", b.angleJitter.toDouble())
        put("sizeJitter", b.sizeJitter.toDouble()); put("opacityJitter", b.opacityJitter.toDouble())
        put("scatter", b.scatter.toDouble()); put("wet", b.wet.toDouble()); put("dual", b.dual.toDouble())
        put("dualScale", b.dualScale.toDouble()); put("grainPressure", b.grainPressure.toDouble())
        put("tipId", b.tipId ?: ""); put("custom", b.custom)
        // Hanya ditulis bila dipakai: setiap goresan membawa brush-nya.
        if (b.curve) put("curve", true)
        if (b.minOpacity != 0.1f) put("minOpacity", b.minOpacity.toDouble())
        if (b.opacity != 1f) put("opacity", b.opacity.toDouble())
        if (b.tilt != 0f) put("tilt", b.tilt.toDouble())
        if (b.fine) put("fine", true)
        if (b.px != 1f) put("px", b.px.toDouble())
    }

    fun fromJson(o: JSONObject): BrushSettings = BrushSettings(
        id = o.getString("id"),
        name = o.text("name", "Brush"),
        size = f(o, "size", 10f),
        color = o.optInt("color", 0xFF1B1B1F.toInt()),
        flow = f(o, "flow", 1f),
        hardness = f(o, "hardness", 0.85f),
        spacing = f(o, "spacing", 0.08f),
        minSizeRatio = f(o, "minSizeRatio", 0.08f),
        sizePressure = o.optBoolean("sizePressure", true),
        pressureOpacity = o.optBoolean("pressureOpacity", false),
        grain = f(o, "grain", 0f),
        grainScale = f(o, "grainScale", 1f),
        aspect = f(o, "aspect", 1f),
        angle = f(o, "angle", 0f),
        angleJitter = f(o, "angleJitter", 0f),
        sizeJitter = f(o, "sizeJitter", 0f),
        opacityJitter = f(o, "opacityJitter", 0f),
        scatter = f(o, "scatter", 0f),
        wet = f(o, "wet", 0f),
        dual = f(o, "dual", 0f),
        dualScale = f(o, "dualScale", 1f),
        grainPressure = f(o, "grainPressure", 0f),
        // "null": goresan yang diterima versi lama lewat server.
        tipId = o.text("tipId").ifEmpty { null }?.takeIf { it != "null" },
        custom = o.optBoolean("custom", false),
        curve = o.optBoolean("curve", false),
        minOpacity = f(o, "minOpacity", 0.1f),
        opacity = f(o, "opacity", 1f),
        tilt = f(o, "tilt", 0f),
        fine = o.optBoolean("fine", false),
        px = f(o, "px", 1f).takeIf { it > 0f && it <= 1f } ?: 1f,
    )

    private fun f(o: JSONObject, k: String, d: Float) = o.optDouble(k, d.toDouble()).toFloat()
}
