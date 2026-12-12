package io.github.kucchi0001.dideo.ui.stream

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.kucchi0001.dideo.data.remote.DideoClient
import io.github.kucchi0001.dideo.data.remote.Video
import io.github.kucchi0001.dideo.data.remote.toFriendlyMessage
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * 轨迹模型（与 Web 版的 trail engine 同一套语义）。
 *
 * `index` 是唯一真相。前进走到轨迹尾部才拉新批次，所以**后退回到的是
 * 你自己随机走过的那一步**，不是文件系统顺序 —— 这是 TikTok 手感与
 * 「不按目录顺序回退」两条约束的公共解。
 */
data class StreamState(
    val trail: List<Video> = emptyList(),
    val index: Int = 0,
    val loading: Boolean = false,
    val loadingMore: Boolean = false,
    val error: String? = null,
    val exhausted: Boolean = false,
    val degraded: String = "none",
) {
    val current: Video? get() = trail.getOrNull(index)
}

class StreamViewModel(
    private val client: DideoClient,
) : ViewModel() {

    private val _state = MutableStateFlow(StreamState())
    val state: StateFlow<StreamState> = _state.asStateFlow()

    /** 已看过/已装载过的 id，给后端做随机去重用 */
    private val seen = LinkedHashSet<Int>()

    private var loadJob: Job? = null

    init {
        ensureAhead(0)
    }

    /** 滑到某一页：index 变化时补齐后方数据 */
    fun onIndexChange(index: Int) {
        _state.update { it.copy(index = index.coerceAtLeast(0)) }
        ensureAhead(index)
    }

    fun onVideoShown(index: Int) {
        val state = _state.value
        val video = state.trail.getOrNull(index) ?: return
        if (video.id in seen) return
        seen.add(video.id)
        viewModelScope.launch {
            client.reportHistory(video.id, 0.0, 0.0)
        }
    }

    fun advance() {
        val s = _state.value
        if (s.index + 1 < s.trail.size) {
            onIndexChange(s.index + 1)
        } else if (!s.exhausted) {
            ensureAhead(s.index + 1)
        }
    }

    fun retreat() {
        val s = _state.value
        if (s.index > 0) onIndexChange(s.index - 1)
    }

    fun retry() {
        _state.update { it.copy(error = null) }
        ensureAhead(_state.value.index)
    }

    /**
     * 从指定视频开始一条新轨迹。
     *
     * 仓库页点开某条时调用。和 Web 版的 `?v=<id>` 是同一件事：
     * 轨迹的起点由用户指定，之后的随机仍然照旧。
     */
    fun startFrom(videoId: Int) {
        val existing = _state.value.trail.indexOfFirst { it.id == videoId }
        if (existing >= 0) {
            onIndexChange(existing)
            return
        }
        viewModelScope.launch {
            _state.update { it.copy(loading = true, error = null) }
            runCatching { client.videoById(videoId) }
                .onSuccess { v ->
                    val abs = v.copy(
                        streamUrl = client.streamUrl(v),
                        coverUrl = client.coverUrl(v),
                    )
                    // 重置轨迹：旧的随机历史不再有意义
                    _state.value = StreamState(trail = listOf(abs), index = 0)
                    seen.clear()
                    seen.add(abs.id)
                    ensureAhead(0)
                }
                .onFailure { e ->
                    _state.update { it.copy(loading = false, error = e.toFriendlyMessage()) }
                }
        }
    }

    /**
     * 保证 index 之后至少还有 [AHEAD] 条。
     * 池子小于 10 条时后端会放开去重，这里把 degraded 透传给界面提示。
     */
    private fun ensureAhead(index: Int) {
        val s = _state.value
        val remaining = s.trail.size - index - 1
        if (remaining >= AHEAD) return
        if (loadJob?.isActive == true) return

        loadJob = viewModelScope.launch {
            _state.update { it.copy(loading = s.trail.isEmpty(), loadingMore = s.trail.isNotEmpty()) }
            runCatching {
                client.nextBatch(limit = BATCH, exclude = seen)
            }.onSuccess { batch ->
                // streamUrl / coverUrl 后端给的是相对路径，ExoPlayer 会把
                // "/media/1" 当成文件路径去打开（FileDataSource），必须补成绝对地址。
                val fresh = batch.items
                    .filter { it.isPlayable }
                    .map { v ->
                        v.copy(
                            streamUrl = client.streamUrl(v),
                            coverUrl = client.coverUrl(v),
                        )
                    }

                // ★ 必须去重。
                //
                // 后端的 exclude 只是「尽量」避开已看过的，池子小的时候会放开去重
                // （degraded 模式），或者 startFrom 之后 seen 被重置 —— 这些都
                // 会让批次里重新出现轨迹中已有的 id。
                //
                // 一旦 trail 里出现重复 id，VerticalPager 的 key 就撞了，直接崩：
                //   IllegalArgumentException: Key "14" was already used.
                // 表现是滑几下突然黑屏回到桌面。
                val existingIds = _state.value.trail.mapTo(HashSet()) { it.id }
                val deduped = fresh.filterNot { it.id in existingIds }

                val merged = _state.value.trail + deduped
                _state.update {
                    it.copy(
                        trail = merged,
                        loading = false,
                        loadingMore = false,
                        error = null,
                        exhausted = deduped.isEmpty(),
                        degraded = batch.pool?.degraded ?: "none",
                    )
                }
                // 把整条轨迹的 id 都记为已看，而不只是这一批新的 ——
                // 否则 startFrom 之后的历史不会被 exclude，重复会更频繁
                seen.addAll(merged.map { it.id })
            }.onFailure { e ->
                _state.update {
                    it.copy(
                        loading = false,
                        loadingMore = false,
                        error = e.toFriendlyMessage(),
                    )
                }
            }
        }
    }

    private companion object {
        const val BATCH = 8
        /** 前方至少保留几条，和 PlayerPool 的槽数对齐 */
        const val AHEAD = 2
    }
}
