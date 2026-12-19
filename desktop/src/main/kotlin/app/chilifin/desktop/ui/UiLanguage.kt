package app.chilifin.desktop.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.chilifin.shared.runCatchingCancellable
import app.chilifin.shared.store.SettingsStore
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlinx.serialization.json.Json

/** Only tags from the packaged catalog can be used as resource paths. */
class UiLanguage private constructor(val storedCode: String?) {
    internal val locale: Locale by lazy { Locale.forLanguageTag(requireNotNull(storedCode)) }
    internal val nativeName: String by lazy {
        if (storedCode == "kab") "Taqbaylit"
        else locale.getDisplayName(locale).ifBlank { locale.toLanguageTag() }.replaceFirstChar { it.titlecase(locale) }
    }
    private val catalog: Map<String, String> by lazy {
        if (this === ENGLISH || this === GERMAN) emptyMap()
        else Json.decodeFromString<Map<String, String>>(resource(requireNotNull(storedCode)))
    }

    /** Existing German labels stay next to their English equivalents. */
    internal fun text(english: String, german: String = english): String = when (this) {
        SYSTEM -> error("Expected a resolved language")
        GERMAN -> german
        else -> catalog[english]?.takeIf { it.isNotBlank() } ?: english
    }

    /** Substitute each argument once. Braces and dollar signs in server data are literal. */
    internal fun format(english: String, vararg args: Any): String =
        placeholder.replace(text(english)) { match ->
            match.groupValues[1].toIntOrNull()?.let { args.getOrNull(it) }?.toString() ?: match.value
        }

    fun resolveStrings(systemLanguage: String = Locale.getDefault().toLanguageTag()): Strings =
        stringsFor(storedCode ?: systemLanguage)

    companion object {
        val SYSTEM = UiLanguage(null)
        val GERMAN = UiLanguage("de")
        val ENGLISH = UiLanguage("en")
        private val placeholder = Regex("""\{(\d+)}""")

        private fun resource(name: String): String =
            requireNotNull(UiLanguage::class.java.getResourceAsStream("/i18n/$name.json")).bufferedReader().use { it.readText() }

        val languages: List<UiLanguage> by lazy {
            Json.decodeFromString<List<String>>(resource("languages")).map { tag ->
                when (tag) {
                    "en" -> ENGLISH
                    "de" -> GERMAN
                    else -> UiLanguage(tag)
                }
            }.sortedBy { it.nativeName.lowercase(Locale.ROOT) }
        }

        val entries: List<UiLanguage> by lazy { listOf(SYSTEM) + languages }
        private val byTag by lazy { languages.associateBy { it.storedCode } }

        /** Prefer an exact regional translation, then the base language or its available variant. */
        fun fromStored(value: String?): UiLanguage {
            if (value.isNullOrBlank()) return SYSTEM
            byTag[value]?.let { return it }
            val locale = Locale.forLanguageTag(value.trim().replace('_', '-'))
            val regional = when {
                locale.language == "zh" && locale.script == "Hans" -> "zh-CN"
                locale.language == "zh" && (locale.script == "Hant" || locale.country in setOf("HK", "MO", "TW")) -> "zh-TW"
                locale.language == "zh" -> "zh-CN"
                locale.language == "no" -> "nb-NO"
                locale.language == "nb" -> "nb-NO"
                else -> "${locale.language}-${locale.country}"
            }
            return byTag[regional] ?: byTag[locale.language] ?: SYSTEM
        }

        internal fun resolve(value: String): UiLanguage = fromStored(value).takeUnless { it === SYSTEM } ?: ENGLISH

        fun fromCliFlag(value: String?): UiLanguage? = value?.takeIf { it.isNotBlank() }?.let(::resolve)
    }
}

/** Cache a feature's labels once per selected language, including the built-in German translations. */
internal class Localized<T : Any>(private val create: (UiLanguage) -> T) {
    private val values = ConcurrentHashMap<UiLanguage, T>()
    operator fun invoke(language: UiLanguage): T = values.computeIfAbsent(language, create)
    operator fun invoke(code: String): T = invoke(UiLanguage.resolve(code))
}

/**
 * Installation-local preference. An explicit --lang bypasses first-run setup for this start only.
 * A fresh installation keeps the prompt pending until its choice is safely on disk.
 */
class DesktopUiLanguage(
    private val store: SettingsStore,
    initialOverride: UiLanguage? = null,
    private val systemLanguage: () -> String = { Locale.getDefault().toLanguageTag() },
) {
    var saved by mutableStateOf(UiLanguage.SYSTEM)
        private set
    var override by mutableStateOf(initialOverride)
        private set
    var needsSetup by mutableStateOf(false)
        private set

    init {
        val initial = runCatchingCancellable { store.loadSettings() }.getOrNull()
        saved = UiLanguage.fromStored(initial?.uiLanguage)
        needsSetup = initial?.languageSetupPending == true && initialOverride == null && initial.server == null
    }

    val active: UiLanguage get() = override ?: saved
    val isOverridden: Boolean get() = override != null
    val strings: Strings get() = active.resolveStrings(systemLanguage())

    fun select(choice: UiLanguage): Boolean {
        var persisted = false
        val result = runCatchingCancellable {
            store.updateSettings { settings ->
                persisted = true
                settings.copy(uiLanguage = choice.storedCode, languageSetupPending = false)
            }
        }
        if (result.isFailure || !persisted) return false
        saved = choice
        override = null
        needsSetup = false
        return true
    }
}

internal class UiLanguageStrings(lang: UiLanguage) {
    val heading = lang.text("Interface language", "Oberflächensprache")
    val choose = lang.text("Choose your language", "Wähle deine Sprache")
    val continueLabel = lang.text("Continue", "Weiter")
    val systemDefault = lang.text("System default", "Systemstandard")
    val localHint = lang.text("Applies only to this PC's interface.", "Gilt nur für die Oberfläche auf diesem PC.")
    val cliOverrideHint = lang.text(
        "Temporary for this start (--lang). Choosing a language saves it for future starts.",
        "Vorübergehend für diesen Start (--lang). Eine Auswahl hier wird für künftige Starts gespeichert.",
    )

    fun optionName(language: UiLanguage): String = if (language === UiLanguage.SYSTEM) systemDefault else language.nativeName
}

private val pickerLabels = Localized(::UiLanguageStrings)
internal fun uiLanguageStrings(strings: Strings): UiLanguageStrings = pickerLabels(strings.lang)
