package com.github.damontecres.wholphin.ui.chili

import android.content.Context
import android.content.res.XmlResourceParser
import timber.log.Timber

/**
 * Reads the generated Android locale config,
 * falling back to `context.assets.locales`.
 */
internal fun appLanguageTags(context: Context): List<String> {
    val id =
        context.resources.getIdentifier(
            "_generated_res_locale_config",
            "xml",
            context.packageName,
        )
    return if (id != 0) {
        try {
            val tags = mutableListOf<String>()
            context.resources.getXml(id).use { parser ->
                var eventType = parser.eventType
                while (eventType != XmlResourceParser.END_DOCUMENT) {
                    if (eventType == XmlResourceParser.START_TAG && parser.name == "locale") {
                        parser
                            .getAttributeValue("http://schemas.android.com/apk/res/android", "name")
                            ?.let(tags::add)
                    }
                    eventType = parser.next()
                }
            }
            tags.ifEmpty { context.assets.locales.toList() }
        } catch (ex: Exception) { // not a coroutine: XML resource parsing
            Timber.w(ex, "Exception while parsing generated available locales")
            context.assets.locales.toList()
        }
    } else {
        context.assets.locales.toList()
    }
}

/** Phone settings page for choosing the app's UI language (system default or any app locale). */
