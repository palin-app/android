package org.persiansms.app.data

import org.json.JSONObject

internal enum class ThreadTheme {
    App, Light, Dark, Amoled;

    fun isDark(appDark: Boolean): Boolean = when (this) {
        App -> appDark
        Light -> false
        Dark, Amoled -> true
    }
}

internal val wallpaperKey = Regex("[0-9a-f]{32}")

internal data class ConversationStyle(
    val appearance: ThreadAppearance = ThreadAppearance.Default,
    val theme: ThreadTheme = ThreadTheme.App,
    val textScale: Float? = null,
    val photo: String? = null,
    val background: Int? = null,
    val zoom: Float = 1f,
    val cropX: Float = 0f,
    val cropY: Float = 0f,
    val blur: Int = 0,
    val brightness: Float = 1f,
    val dim: Float = 0.25f,
    val incoming: Int? = null,
    val outgoing: Int? = null,
    val incomingText: Int? = null,
    val outgoingText: Int? = null,
    val header: Int? = null,
    val composer: Int? = null,
    val radius: Int = 20,
    val spacing: Int = 16,
) {
    fun withBackground(color: Int? = null) =
        copy(photo = null, background = color, zoom = 1f, cropX = 0f, cropY = 0f, blur = 0, brightness = 1f, dim = 0.25f)

    fun json() = JSONObject()
        .put("appearance", appearance.name).put("theme", theme.name).put("scale", textScale?.toDouble())
        .put("photo", photo).put("background", background).put("zoom", zoom.toDouble())
        .put("cropX", cropX.toDouble()).put("cropY", cropY.toDouble()).put("blur", blur)
        .put("brightness", brightness.toDouble()).put("dim", dim.toDouble())
        .put("incoming", incoming).put("outgoing", outgoing).put("incomingText", incomingText)
        .put("outgoingText", outgoingText).put("header", header).put("composer", composer)
        .put("radius", radius).put("spacing", spacing)

    companion object {
        fun read(json: JSONObject): ConversationStyle {
            fun value(key: String) = json.optDouble(key).toFloat().takeIf(Float::isFinite)
            fun color(key: String) = if (json.isNull(key)) null else json.optInt(key) or 0xff000000.toInt()
            return ConversationStyle(
                appearance = ThreadAppearance.entries.firstOrNull { it.name == json.optString("appearance") }
                    ?: ThreadAppearance.Default,
                theme = ThreadTheme.entries.firstOrNull { it.name == json.optString("theme") } ?: ThreadTheme.App,
                textScale = value("scale")?.coerceIn(messageTextScaleRange),
                photo = json.optString("photo").takeIf(wallpaperKey::matches),
                background = color("background"),
                zoom = value("zoom")?.coerceIn(1f, 3f) ?: 1f,
                cropX = value("cropX")?.coerceIn(-1f, 1f) ?: 0f,
                cropY = value("cropY")?.coerceIn(-1f, 1f) ?: 0f,
                blur = json.optInt("blur").coerceIn(0, 6),
                brightness = value("brightness")?.coerceIn(0.55f, 1.45f) ?: 1f,
                dim = value("dim")?.coerceIn(0f, 0.8f) ?: 0.25f,
                incoming = color("incoming"), outgoing = color("outgoing"),
                incomingText = color("incomingText"), outgoingText = color("outgoingText"),
                header = color("header"), composer = color("composer"),
                radius = json.optInt("radius", 20).coerceIn(0, 32),
                spacing = json.optInt("spacing", 16).coerceIn(4, 28),
            )
        }
    }
}
