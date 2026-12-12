package io.github.kucchi0001.dideo.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.kucchi0001.dideo.data.remote.DideoClient
import io.github.kucchi0001.dideo.data.remote.SystemInfo
import io.github.kucchi0001.dideo.data.remote.toFriendlyMessage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class SettingsState(
    val info: SystemInfo? = null,
    val loading: Boolean = true,
    val error: String? = null,
)

class SettingsViewModel(
    private val client: DideoClient,
    private val prefsStore: io.github.kucchi0001.dideo.data.PrefsStore,
) : ViewModel() {

    /** 播放偏好：直接在界面读，写入走 PrefsStore */
    val prefs = prefsStore.prefs

    fun setMuted(value: Boolean) = viewModelScope.launch { prefsStore.setMutedByDefault(value) }
    fun setAutoplay(value: Boolean) = viewModelScope.launch { prefsStore.setAutoplay(value) }
    fun setPreload(value: Int) = viewModelScope.launch { prefsStore.setPreloadCount(value) }

    private val _state = MutableStateFlow(SettingsState())
    val state: StateFlow<SettingsState> = _state.asStateFlow()

    val baseUrl: String get() = client.baseUrl

    init {
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            _state.update { it.copy(loading = true, error = null) }
            runCatching { client.ping() }
                .onSuccess { info -> _state.update { it.copy(info = info, loading = false) } }
                .onFailure { e -> _state.update { it.copy(loading = false, error = e.toFriendlyMessage()) } }
        }
    }
}
