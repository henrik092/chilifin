package com.github.damontecres.wholphin.ui.preferences

import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.tv.material3.Text
import com.github.damontecres.wholphin.R
import com.github.damontecres.wholphin.data.ServerRepository
import com.github.damontecres.wholphin.ui.chili.appLanguageTags
import com.github.damontecres.wholphin.ui.chili.nativeLanguageName
import com.github.damontecres.wholphin.ui.components.BasicDialog
import com.github.damontecres.wholphin.ui.components.DialogItem
import com.github.damontecres.wholphin.ui.components.DialogPopupContent
import com.github.damontecres.wholphin.ui.components.ErrorMessage
import com.github.damontecres.wholphin.ui.components.LoadingPage
import com.github.damontecres.wholphin.ui.components.SelectedLeadingContent
import com.github.damontecres.wholphin.ui.launchDefault
import com.github.damontecres.wholphin.ui.tryRequestFocus
import com.github.damontecres.wholphin.util.LoadingState
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import timber.log.Timber
import java.util.Locale
import javax.inject.Inject

@HiltViewModel
class LocaleChoiceViewModel
    @Inject
    constructor(
        @param:ApplicationContext private val context: Context,
        private val serverRepository: ServerRepository,
    ) : ViewModel() {
        fun changeLocale(locale: Locale?) {
            val owner = serverRepository.current.value ?: return
            viewModelScope.launch { serverRepository.setUiLanguage(owner, locale?.toLanguageTag()) }
        }

        private val _state = MutableStateFlow(LocaleChoiceState())
        val state: StateFlow<LocaleChoiceState> = _state

        init {
            viewModelScope.launchDefault {
                serverRepository.currentUser?.let {
                    val availableLocales = appLanguageTags(context).map(Locale::forLanguageTag)
                    Timber.v("availableLocales=%s", availableLocales)
                    _state.update {
                        it.copy(
                            loading = LoadingState.Success,
                            availableLocales = availableLocales,
                        )
                    }
                }
            }
            viewModelScope.launchDefault {
                serverRepository.currentUserFlow.collectLatest { user ->
                    val userLocale = user?.uiLanguage?.let { Locale.forLanguageTag(it) }
                    _state.update { it.copy(userLocale = userLocale) }
                }
            }
        }
    }

data class LocaleChoiceState(
    val loading: LoadingState = LoadingState.Pending,
    val availableLocales: List<Locale> = emptyList(),
    val userLocale: Locale? = null,
)

@Composable
fun LocaleChoiceDialog(
    onDismissRequest: () -> Unit,
    viewModel: LocaleChoiceViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsState()
    BasicDialog(
        onDismissRequest = onDismissRequest,
        properties = DialogProperties(),
    ) {
        Box(Modifier.padding(24.dp)) {
            when (val st = state.loading) {
                is LoadingState.Error -> {
                    ErrorMessage(st)
                }

                LoadingState.Loading,
                LoadingState.Pending,
                -> {
                    LoadingPage()
                }

                LoadingState.Success -> {
                    val focusRequester = remember { FocusRequester() }
                    LaunchedEffect(Unit) { focusRequester.tryRequestFocus() }
                    val dialogItems =
                        remember(state.userLocale, state.availableLocales) {
                            val userLanguage = state.userLocale?.toLanguageTag()
                            val installed = (state.availableLocales + listOfNotNull(state.userLocale)).distinct()
                            (listOf(null) + installed.sortedBy { it.nativeLanguageName().lowercase(Locale.ROOT) }).map { locale ->
                                val tag = locale?.toLanguageTag()
                                DialogItem(
                                    selected = tag == userLanguage,
                                    leadingContent = {
                                        Box {
                                            SelectedLeadingContent(tag == userLanguage)
                                        }
                                    },
                                    headlineContent = {
                                        Text(locale?.nativeLanguageName() ?: stringResource(R.string.system_default))
                                    },
                                    supportingContent = {
                                        if (locale != null) Text(locale.getDisplayName(Locale.getDefault()))
                                    },
                                    dismissOnClick = true,
                                    onClick = {
                                        viewModel.changeLocale(locale)
                                    },
                                )
                            }
                        }
                    DialogPopupContent(
                        title = stringResource(R.string.user_interface_language),
                        dialogItems = dialogItems,
                        waiting = false,
                        onDismissRequest = onDismissRequest,
                        modifier = Modifier.focusRequester(focusRequester),
                    )
                }
            }
        }
    }
}
