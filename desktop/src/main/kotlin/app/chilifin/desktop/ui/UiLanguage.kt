package app.chilifin.desktop.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.chilifin.shared.runCatchingCancellable
import app.chilifin.shared.store.SettingsStore
import java.util.Locale

/**
 * UI language choice of the PC app, stored locally for this installation in AppSettings.uiLanguage
 * ("de", "en", or null for system default). Never synced to Jellyfin and independent of audio and
 * subtitle language preferences.
 */
enum class UiLanguage(val storedCode: String?) {
    SYSTEM(null),
    GERMAN("de"),
    ENGLISH("en"),
    ;

    /** The caller already resolved SYSTEM to one of the two translations. */
    internal fun text(english: String, german: String): String = when (this) {
        ENGLISH -> english
        GERMAN -> german
        SYSTEM -> error("Expected a resolved language")
    }

    /** Resolves the UI strings for this choice, using [systemLanguage] when set to [SYSTEM]. */
    fun resolveStrings(systemLanguage: String = Locale.getDefault().language): Strings = when (this) {
        SYSTEM -> stringsFor(systemLanguage)
        GERMAN -> GermanStrings
        ENGLISH -> EnglishStrings
    }

    companion object {
        /** Parses a persisted AppSettings.uiLanguage value; blank or unknown values mean [SYSTEM]. */
        fun fromStored(value: String?): UiLanguage {
            val normalized = value?.trim()?.lowercase(Locale.ROOT)?.takeIf { it.isNotEmpty() } ?: return SYSTEM
            return when {
                normalized == "de" || normalized.startsWith("de-") || normalized.startsWith("de_") -> GERMAN
                normalized == "en" || normalized.startsWith("en-") || normalized.startsWith("en_") -> ENGLISH
                else -> SYSTEM
            }
        }

        /** Parses an explicit `--lang=...` startup option, or null when absent or blank. */
        fun fromCliFlag(value: String?): UiLanguage? {
            val normalized = value?.trim()?.lowercase(Locale.ROOT)?.takeIf { it.isNotEmpty() } ?: return null
            return if (normalized.startsWith("de")) GERMAN else ENGLISH
        }
    }
}

/**
 * Holds the installation's saved UI language and an optional temporary `--lang` startup override.
 * Initial reading never writes to [store]. Selecting a language saves it to AppSettings.uiLanguage,
 * clears any temporary `--lang` override and updates [strings] immediately in the running UI.
 */
class DesktopUiLanguage(
    private val store: SettingsStore,
    initialOverride: UiLanguage? = null,
    private val systemLanguage: () -> String = { Locale.getDefault().language },
) {
    var saved by mutableStateOf(
        UiLanguage.fromStored(runCatchingCancellable { store.loadSettings()?.uiLanguage }.getOrNull()),
    )
        private set

    var override by mutableStateOf(initialOverride)
        private set

    /** Currently active language choice: temporary `--lang` override if set, otherwise [saved]. */
    val active: UiLanguage
        get() = override ?: saved

    /** True while a temporary `--lang` startup option is overriding the saved setting. */
    val isOverridden: Boolean
        get() = override != null

    /** Resolved UI strings for the running window. */
    val strings: Strings
        get() = active.resolveStrings(systemLanguage())

    /**
     * Persists [choice] to AppSettings.uiLanguage and applies it immediately.
     * Returns false if saving failed, leaving [saved] and [override] unchanged.
     */
    fun select(choice: UiLanguage): Boolean {
        var persisted = false
        val result = runCatchingCancellable {
            store.updateSettings { settings ->
                persisted = true
                settings.copy(uiLanguage = choice.storedCode)
            }
        }
        if (result.isFailure || !persisted) return false
        saved = choice
        override = null
        return true
    }
}

/** Texts for the PC UI language picker; kept apart from Strings.kt. */
internal sealed class UiLanguageStrings(lang: UiLanguage) {
    val heading = lang.text("Interface language", "Oberflächensprache")
    val systemDefault = lang.text("System default", "Systemstandard")
    val localHint = lang.text("Applies only to this PC's interface.", "Gilt nur für die Oberfläche auf diesem PC.")
    val cliOverrideHint = lang.text(
        "Temporary for this start (--lang). Choosing a language saves it for future starts.",
        "Vorübergehend für diesen Start (--lang). Eine Auswahl hier wird für künftige Starts gespeichert.",
    )

    fun optionName(language: UiLanguage): String = when (language) {
        UiLanguage.SYSTEM -> systemDefault
        UiLanguage.GERMAN -> "Deutsch"
        UiLanguage.ENGLISH -> "English"
    }
}

internal object EnglishUiLanguageStrings : UiLanguageStrings(UiLanguage.ENGLISH)

internal object GermanUiLanguageStrings : UiLanguageStrings(UiLanguage.GERMAN)

/** UI language picker texts in the language of [strings]. */
internal fun uiLanguageStrings(strings: Strings): UiLanguageStrings =
    if (strings === GermanStrings) GermanUiLanguageStrings else EnglishUiLanguageStrings
