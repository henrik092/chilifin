package com.github.damontecres.wholphin.ui.chili

import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import android.os.Build
import androidx.annotation.StringRes
import androidx.appcompat.app.AppCompatDelegate
import com.github.damontecres.wholphin.R
import kotlinx.serialization.json.Json
import java.util.Locale

/** The same catalog as desktop and web, without locales contributed by Android dependencies. */
internal fun appLanguageTags(context: Context): List<String> =
    context.resources.openRawResource(R.raw.chili_languages).bufferedReader().use {
        Json.decodeFromString<List<String>>(it.readText())
    }

/** Older Android releases may return only the code for Kabyle. */
internal fun Locale.nativeLanguageName(): String =
    if (language == "kab") {
        "Taqbaylit"
    } else {
        getDisplayName(this).ifBlank { toLanguageTag() }.replaceFirstChar { it.titlecase(this) }
    }

/** Prefer the device region, then the base language, then a supported regional variant. */
internal fun suggestedLanguage(
    tags: List<String>,
    device: Locale,
): String {
    val language =
        when (val code = device.toLanguageTag().substringBefore('-')) {
            "no" -> if (device.variant == "NY") "nn" else "nb"
            "iw" -> "he"
            "in" -> "id"
            else -> code
        }
    val region =
        when {
            language == "zh" && device.script == "Hans" -> "CN"
            language == "zh" && (device.script == "Hant" || device.country in listOf("HK", "MO")) -> "TW"
            else -> device.country
        }
    return tags.firstOrNull { it == "$language-$region" }
        ?: tags.firstOrNull { it == language }
        ?: tags.firstOrNull { it.startsWith("$language-") }
        ?: "en"
}

/** On Android 12 and below the application context can still have the device locale.
 * Cache the locale override for repeated formatting in TV rows. A configuration with only
 * a locale override still follows the system's other configuration changes.
 */
internal val Context.uiResources: Resources
    get() {
        if (Build.VERSION.SDK_INT >= 33) return resources
        val locale = AppCompatDelegate.getApplicationLocales()[0] ?: return resources
        return LocalizedResources.forLocale(applicationContext, locale)
    }

private object LocalizedResources {
    @Volatile private var current: Pair<Locale, Resources>? = null

    fun forLocale(context: Context, locale: Locale): Resources {
        current?.let { if (it.first == locale) return it.second }
        val resources = context.createConfigurationContext(Configuration().apply { setLocale(locale) }).resources
        current = locale to resources
        return resources
    }
}

internal fun Context.uiString(
    @StringRes id: Int,
    vararg args: Any,
): String = if (args.isEmpty()) uiResources.getString(id) else uiResources.getString(id, *args)
