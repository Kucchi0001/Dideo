package io.github.kucchi0001.dideo.ui.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.kucchi0001.dideo.data.remote.DideoClient
import io.github.kucchi0001.dideo.data.remote.Video
import io.github.kucchi0001.dideo.data.remote.toFriendlyMessage
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class LibraryFilter(val label: String, val status: String) {
    All("全部", "ok"),
    NeedsConvert("需转换", "ok"),
}

data class LibraryState(
    val items: List<Video> = emptyList(),
    val total: Int = 0,
    val query: String = "",
    val filter: LibraryFilter = LibraryFilter.All,
    val loading: Boolean = true,
    val loadingMore: Boolean = false,
    val error: String? = null,
    val reachedEnd: Boolean = false,
) {
    /** 需转换的在前端过滤：后端没有 playable=no_browser 的筛选位 */
    val visible: List<Video>
        get() = when (filter) {
            LibraryFilter.All -> items
            LibraryFilter.NeedsConvert -> items.filter { it.playable == "no_browser" }
        }
}

class LibraryViewModel(private val client: DideoClient) : ViewModel() {

    private val _state = MutableStateFlow(LibraryState())
    val state: StateFlow<LibraryState> = _state.asStateFlow()

    private var loadJob: Job? = null
    private var searchJob: Job? = null

    init {
        reload()
    }

    fun onQueryChange(text: String) {
        _state.update { it.copy(query = text) }
        searchJob?.cancel()
        searchJob = viewModelScope.launch {
            // 输入防抖：每敲一个字都发请求既浪费也让列表抖动
            delay(300)
            reload()
        }
    }

    fun onFilterChange(filter: LibraryFilter) {
        _state.update { it.copy(filter = filter) }
    }

    fun reload() {
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            _state.update { it.copy(loading = true, error = null) }
            runCatching { client.videos(limit = PAGE, offset = 0, query = _state.value.query) }
                .onSuccess { list ->
                    _state.update {
                        it.copy(
                            items = list.items.map(::absolutize),
                            total = list.total,
                            loading = false,
                            reachedEnd = list.items.size < PAGE,
                        )
                    }
                }
                .onFailure { e ->
                    _state.update { it.copy(loading = false, error = e.toFriendlyMessage()) }
                }
        }
    }

    fun loadMore() {
        val s = _state.value
        if (s.loading || s.loadingMore || s.reachedEnd) return
        loadJob = viewModelScope.launch {
            _state.update { it.copy(loadingMore = true) }
            runCatching {
                client.videos(limit = PAGE, offset = s.items.size, query = s.query)
            }.onSuccess { list ->
                _state.update {
                    it.copy(
                        items = it.items + list.items.map(::absolutize),
                        loadingMore = false,
                        reachedEnd = list.items.size < PAGE,
                    )
                }
            }.onFailure { e ->
                _state.update { it.copy(loadingMore = false, error = e.toFriendlyMessage()) }
            }
        }
    }

    private fun absolutize(v: Video): Video = v.copy(
        coverUrl = client.coverUrl(v),
        streamUrl = client.streamUrl(v),
    )

    private companion object {
        const val PAGE = 60
    }
}
