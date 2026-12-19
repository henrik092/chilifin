package com.github.damontecres.wholphin.ui

// ChiliFin: own file, not from Wholphin. Texts of the history page, shared by phone and TV.

import android.content.Context
import android.text.format.DateFormat
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.github.damontecres.wholphin.R
import com.github.damontecres.wholphin.ui.chili.uiResources
import com.github.damontecres.wholphin.ui.chili.uiString
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/** "Today", "Yesterday" or weekday and date in the interface language (the year only for other years). */
fun verlaufTagText(
    context: Context,
    tag: LocalDate,
    heute: LocalDate = LocalDate.now(),
): String =
    when (tag) {
        heute -> {
            context.uiString(R.string.chilifin_history_today)
        }

        heute.minusDays(1) -> {
            context.uiString(R.string.chilifin_history_yesterday)
        }

        else -> {
            val locale = context.uiResources.configuration.locales[0]
            val muster = if (tag.year == heute.year) "EEEEdMMMM" else "EEEEdMMMMyyyy"
            tag.format(DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, muster), locale))
        }
    }

@Composable
fun verlaufTagText(tag: LocalDate): String {
    val context = LocalContext.current
    val locale = LocalConfiguration.current.locales[0]
    val heute = LocalDate.now()
    return remember(tag, heute, locale) { verlaufTagText(context, tag, heute) }
}

/** Time of day of a history entry, "17:37" (with "Uhr" in German). */
@Composable
fun verlaufZeitText(zeit: LocalDateTime): String =
    stringResource(R.string.chilifin_history_at_time, zeit.format(DateTimeFormatter.ofPattern("HH:mm")))
