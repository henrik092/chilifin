package com.github.damontecres.wholphin.ui.chili

// ChiliFin: own file, not from Wholphin.

import org.json.JSONArray
import org.json.JSONObject

private const val TOKEN_NAMEN = "api_?key|access_?token|x-emby-token|x-api-key"
private const val TOKEN_ANFANG = """(?:\b|%3f|%26)"""
// Stop at literal and encoded delimiters instead of consuming adjacent diagnostic fields.
private const val TOKEN_WERT = """(?:(?!%(?:22|27|26|29|3b|5d|7d))[^\s"'&,;)\]}])+"""
private val tokenFeld = Regex(
    """(?i)((?:["'](?:$TOKEN_NAMEN|token)["']\s*:\s*|$TOKEN_ANFANG(?:$TOKEN_NAMEN)\s*(?:[=:]|%3d)\s*|${TOKEN_ANFANG}token\s*(?:=|%3d)\s*)(?:["']|%22|%27)?)$TOKEN_WERT""",
)
private val authorizationFeld = Regex("""(?i)(\bauthorization\s*[:=]\s*(?:bearer|basic)\s+)$TOKEN_WERT""")
private val geheimnisSchluessel = Regex("(?i)^($TOKEN_NAMEN|token|password|authorization)$")

/** Removes authentication values from diagnostic text before it leaves the app. */
internal fun berichtBereinigen(
    text: String,
    accessToken: String? = null,
): String {
    val bereinigt = authorizationFeld.replace(tokenFeld.replace(text) { "${it.groupValues[1]}[REDACTED]" }) { "${it.groupValues[1]}[REDACTED]" }
    // Also cover the active token in an exception, preference or serialized value without a key.
    return if (accessToken.isNullOrBlank()) bereinigt else bereinigt.replace(accessToken, "[REDACTED]")
}

/** Redacts ACRA's nested preferences/custom data without changing the report's JSON shape. */
internal fun berichtWertBereinigen(
    wert: Any?,
    accessToken: String?,
): Any? =
    when (wert) {
        is String -> berichtBereinigen(wert, accessToken)
        is JSONObject -> JSONObject().apply {
            wert.keys().forEach { key ->
                put(key, if (geheimnisSchluessel.matches(key)) "[REDACTED]" else berichtWertBereinigen(wert.get(key), accessToken))
            }
        }
        is JSONArray -> JSONArray().apply {
            for (i in 0 until wert.length()) put(berichtWertBereinigen(wert.get(i), accessToken))
        }
        else -> wert
    }
