package io.github.kucchi0001.dideo.player

import android.content.Context
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import okhttp3.OkHttpClient

/**
 * 三槽播放器池。
 *
 * 为什么是三个：VerticalPager 的 beyondViewportPageCount = 1 时，
 * 屏幕上最多同时存活 3 页（上一页 / 当前 / 下一页）。索引与槽的关系是
 * `index % 3`，和 Web 版的 video 池完全一致 —— 这样「切换不闪黑」
 * 的观感才能在两个端上一致。
 *
 * 单个实例复用会让每页滑动都重新 prepare，必然黑一下；
 * 每页各建一个又会在快速滑动时堆积几十个 ExoPlayer，内存直接炸。
 */
class PlayerPool(
    context: Context,
    httpClient: OkHttpClient,
) {

    companion object {
        const val SLOTS = 3
    }

    /**
     * 媒体流走 OkHttpDataSource 而不是默认的 HttpDataSource：
     * 后端 `/media/{id}` 需要会话 Cookie，而 ExoPlayer 自己的网络栈
     * 不认识我们内存里的 CookieJar。共用同一个 OkHttpClient 就都解决了。
     */
    private val dataSourceFactory = DefaultDataSource.Factory(
        context,
        OkHttpDataSource.Factory(httpClient),
    )

    val players: List<ExoPlayer> = List(SLOTS) { index ->
        ExoPlayer.Builder(context)
            .build()
            .apply {
                // 播放页自带控制条，不要 Media3 的默认控制器
                repeatMode = Player.REPEAT_MODE_OFF
                playWhenReady = false
                volume = 1f


            }
    }



    /** 每个槽当前装载的是哪条视频，避免重复 prepare */
    private val loadedVideoId = IntArray(SLOTS) { -1 }

    /**
     * 每个槽当前绑定到哪个 PlayerView。
     *
     * ExoPlayer 的 surface 是排他的：谁最后 setPlayer，画面就归谁。
     * Crossfade 切换 tab 时新旧两棵 StreamScreen 会短暂共存，加上
     * VerticalPager 的前后页缓存，最多可能有 6 个 PlayerView 同时存在，
     * 去抢这 3 个 player —— 结果就是解码器反复重建输出管道、卡在 BUFFERING、
     * 画面全黑。
     *
     * 有了这张表，绑定时先解绑上一个，解绑时也只认自己，杜绝互相踢。
     */
    private val boundViews = arrayOfNulls<androidx.media3.ui.PlayerView>(SLOTS)

    fun slotFor(index: Int): Int = ((index % SLOTS) + SLOTS) % SLOTS

    fun player(slot: Int): ExoPlayer = players[slot]

    /**
     * 给某个槽装载视频。同一个 id 重复调用会被忽略（幂等），
     * 这是滑回上一页时不重新缓冲的关键。
     */
    fun load(slot: Int, videoId: Int, url: String) {
        if (loadedVideoId[slot] == videoId) {
            // 同一个视频，但如果它已经播完了，必须回到开头。
            // 否则 playWhenReady = true 对一个 ENDED 的 player 是空操作，
            // 画面就停在最后一帧（黑屏），而且要等下一次真正的 state 变化才恢复。
            val p = players[slot]
            if (p.playbackState == Player.STATE_ENDED) p.seekTo(0)
            return
        }
        val player = players[slot]
        loadedVideoId[slot] = videoId
        player.stop()
        player.clearMediaItems()
        val source = ProgressiveMediaSource.Factory(dataSourceFactory)
            .createMediaSource(MediaItem.fromUri(url))
        player.setMediaSource(source)
        player.prepare()
    }

    /** 释放某个槽（换到别的视频、或页面被回收） */
    fun release(slot: Int) {
        val player = players[slot]
        player.stop()
        player.clearMediaItems()
        loadedVideoId[slot] = -1
    }

    /** 只有当前槽播放，其余一律暂停 —— 全 App 唯一的 play() 入口 */
    fun playExclusive(slot: Int) {
        players.forEachIndexed { i, p ->
            if (i == slot) {
                // 已播完的槽先回到开头。播放页被 Crossfade 销毁期间，
                // onEnded 回调会跟着 listener 一起被移除，advance() 根本没执行；
                // 切回来时 player 停在 ENDED，只设 playWhenReady 不会有任何画面。
                if (p.playbackState == Player.STATE_ENDED) {
                    p.seekTo(0)
                }
                p.playWhenReady = true
            } else {
                p.pause()
            }
        }

    }

    /**
     * 按「预加载条数」收缩保留范围。
     *
     * 这是这个池子里唯一真正的内存开关。`pause()` 不够 —— PlayerView 暂停后
     * ExoPlayer 仍然持有 MediaCodec 解码器，而解码器才是内存大头（1080p 单个
     * 可能几十 MB）。只有 `stop()` + `clearMediaItems()` 会真正放掉它。
     *
     * @param extraSlots 除当前槽外额外保留几个（0/1/2）
     *   - 0 → 只留当前：最省内存，但每次切条都要重新 prepare，会闪一下黑
     *   - 1 → 当前 + 下一个：前进顺滑，后退要等
     *   - 2 → 三个全留：前后都顺，内存占用最高（默认）
     */
    fun trimTo(activeSlot: Int, extraSlots: Int) {
        val keep = keepSlotsFor(activeSlot, extraSlots, SLOTS)
        for (i in 0 until SLOTS) {
            if (i !in keep) {
                // 已经空着的槽不用再碰，省掉一次无意义的 stop
                if (loadedVideoId[i] != -1) release(i)
            }
        }
    }

    /** 把一个 PlayerView 绑到槽上，同时踢掉之前绑在这个槽上的 view */
    fun bindView(slot: Int, view: androidx.media3.ui.PlayerView) {
        if (boundViews[slot] === view) return
        val previous = boundViews[slot]
        if (previous != null && previous !== view) {
            previous.player = null
        }
        boundViews[slot] = view
        if (view.player !== players[slot]) {
            view.player = players[slot]
        }
    }

    /**
     * 解绑。只有当前登记的那个 view 才有权解绑。
     *
     * **刻意不调用 `view.player = null`。**
     *
     * 那个调用会让 Media3 释放解码器并销毁输出管道；等下一个 view 绑上来时
     * 又要重新 prepare，期间黑屏。而 pager 快速滑动时 page 和 state.index
     * 会短暂不一致，正在播的槽的 view 被提前移除是常态 —— 每次都重建解码器
     * 的话，回滑几次就必然黑屏。
     *
     * 所以这里只把引用从表里摘掉：player 继续播放，下一个绑上来的 view
     * 直接接管已经解码好的帧。没了引用的旧 view 会被 GC 回收。
     */
    fun unbindView(slot: Int, view: androidx.media3.ui.PlayerView) {
        if (boundViews[slot] !== view) return
        view.player = null
        boundViews[slot] = null
    }

    fun pauseAll() {
        players.forEach { it.pause() }
    }

    fun setMuted(muted: Boolean) {
        players.forEach { it.volume = if (muted) 0f else 1f }
    }


    fun release() {
        players.forEach {
            it.stop()
            it.release()
        }
    }
}
/**
 * 算出预加载策略下要保留哪些槽。前进方向优先 —— 用户的主动作是往下滑，
 * 所以 extraSlots=1 时保留「下一个」而不是「上一个」。
 *
 * 单独提成顶层函数是为了能单测：负索引取模是这里唯一的陷阱，
 * `active - 1` 在 active=0 时会得到 -1，必须补 +slots 再取模。
 *
 * @param active     当前正在播的槽
 * @param extraSlots 除当前槽外额外保留几个
 * @param slots      池的总槽数
 */
internal fun keepSlotsFor(active: Int, extraSlots: Int, slots: Int): Set<Int> {
    require(slots > 0) { "slots 必须为正" }
    val safeActive = ((active % slots) + slots) % slots
    val limit = (extraSlots + 1).coerceIn(1, slots)

    val keep = mutableListOf(safeActive)
    var distance = 1
    while (keep.size < limit && distance < slots) {
        val next = (safeActive + distance) % slots
        if (next !in keep) keep.add(next)
        if (keep.size >= limit) break
        val prev = ((safeActive - distance) % slots + slots) % slots
        if (prev !in keep) keep.add(prev)
        distance++
    }
    return keep.toSet()
}