package com.github.damontecres.wholphin.ui.chili

// ChiliFin: own file, not from Wholphin.

import org.json.JSONArray
import org.json.JSONObject

private val tokenFeld = Regex("""(?i)(\b(?:api_?key|access_?token|x-emby-token|token)\s*[=:]\s*["']?)[^\s"'&,}]+""")
private val authorizationFeld = Regex("""(?i)(\bauthorization\s*[:=]\s*(?:bearer|basic)\s+)[^\s"',}]+""")
private val geheimnisSchluessel = Regex("(?i)^(api_?key|access_?token|x-emby-token|token|password|authorization)$")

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
