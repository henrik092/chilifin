package com.github.damontecres.wholphin.data

import android.content.Context
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import androidx.preference.PreferenceManager
import com.github.damontecres.wholphin.R
import com.github.damontecres.wholphin.data.model.JellyfinUser
import com.github.damontecres.wholphin.services.AppUpgradeHandler
import com.github.damontecres.wholphin.ui.chili.uiString
import com.github.damontecres.wholphin.ui.showToast
import com.github.damontecres.wholphin.util.WholphinDispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext

private const val LANGUAGE = "setup.language"

/** Installation default for server setup and new profiles. Existing profiles own their choice, including system default. */
internal fun setupLanguage(context: Context): String? =
    PreferenceManager.getDefaultSharedPreferences(context).getString(LANGUAGE, null)?.takeIf { it.isNotBlank() }

private suspend fun applyLanguage(tag: String?) {
    val locales = tag?.let(LocaleListCompat::forLanguageTags) ?: LocaleListCompat.getEmptyLocaleList()
    withContext(WholphinDispatchers.Main) {
        AppCompatDelegate.setApplicationLocales(locales)
    }
}

/** A signed-in profile with no override follows the system. Signing out restores the setup language. */
internal suspend fun applyProfileLanguage(
    context: Context,
    profile: JellyfinUser?,
) = applyLanguage(if (profile != null) profile.uiLanguage else setupLanguage(context))

internal class SetupLanguage {
    enum class Phase { CHECKING, CHOOSING, READY }

    private val current = MutableStateFlow(Phase.CHECKING)
    val phase: StateFlow<Phase> = current

    /**
     * Called under the startup mutex, before the upgrade handler writes the installation marker.
     * Leaving the chooser without confirming must still prompt on the next launch.
     */
    suspend fun prepare(
        context: Context,
        signedIn: Boolean,
        selection: String?,
    ): Boolean {
        when (current.value) {
            Phase.READY -> return selection == null // Ignore a second click.
            Phase.CHOOSING -> if (selection == null) return false
            Phase.CHECKING -> Unit
        }
        return withContext(WholphinDispatchers.IO) {
            val prefs = PreferenceManager.getDefaultSharedPreferences(context)
            if (selection != null && !prefs.edit().putString(LANGUAGE, selection).commit()) {
                showToast(context, context.uiString(R.string.error))
                return@withContext false
            }
            val tag = setupLanguage(context)
            if (!signedIn && tag == null && !prefs.contains(AppUpgradeHandler.VERSION_NAME_CURRENT_KEY)) {
                current.value = Phase.CHOOSING
                return@withContext false
            }
            // AppCompat automatic locale storage is disabled. Restore the pre-login language
            // after process death too. UserSwitchListener applies the profile choice after login.
            if (!signedIn && tag != null) applyLanguage(tag)
            current.value = Phase.READY
            true
        }
    }
}
