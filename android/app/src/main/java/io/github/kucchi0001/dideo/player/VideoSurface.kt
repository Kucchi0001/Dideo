package io.github.kucchi0001.dideo.player

import android.view.LayoutInflater
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.Player
import androidx.media3.ui.PlayerView
import io.github.kucchi0001.dideo.R
import io.github.kucchi0001.dideo.data.remote.Video

/**
 * 单页的视频画面。
 *
 * ── 黑屏问题的完整排查记录 ────────────────────────────────────
 *
 * 症状：滑走再滑回来、或切去仓库/设置再切回播放页，视频区有概率全黑，
 * 进度条还在走。真机上必现，模拟器上概率性。
 *
 * 四个独立的原因叠在一起，缺一个都还会黑：
 *
 * 1. **SurfaceView 在滚动容器里会丢渲染**
 *    PlayerView 默认用 SurfaceView，它离开窗口时 Surface 被销毁，回来时
 *    重建，但 ExoPlayer 的解码器往往来不及重新绑定。日志里能看到
 *    SurfaceUtils 反复 connectToSurface(reconnect)，以及 Codec2Client 报
 *    setOutputSurface 设置 consumer usage 失败 (BAD_INDEX)。
 *    → 改用 TextureView（见 res/layout/view_video_surface.xml）。
 *
 * 2. **多个 PlayerView 抢同一个 ExoPlayer**
 *    ExoPlayer 的 surface 是排他的，谁最后 setPlayer 画面就归谁。
 *    Crossfade 切 tab 时新旧两棵 StreamScreen 会短暂共存，加上 pager 的
 *    前后页缓存，最多 6 个 view 抢 3 个 player，解码器被反复重建。
 *    → PlayerPool 里记录每个槽的当前绑定者，绑定时踢掉上一个。
 *
 * 3. **播放完毕（STATE_ENDED）后 playWhenReady 是空操作**
 *    不在播放页时 VideoSurface 被销毁、onEnded 回调跟着丢失，
 *    player 停在 ENDED；切回来时 load 幂等跳过，只设 playWhenReady
 *    不会有任何画面。
 *    → PlayerPool 在 load / playExclusive 里对 ENDED 做 seekTo(0)。
 *
 * 4. **pager 组合的页数超过槽位数**
 *    槽位按 `page % 3` 分配。VerticalPager 在滑动过程中除了可见的
 *    ±1 页，还会短暂组合更远的页；`currentPage + 2` 在 mod 3 下正好
 *    等于 `currentPage - 1` 的槽 —— 两个页共用一个 player，谁最后绑定
 *    谁才有画面，另一个黑。
 *    → 用 [attached] 控制：只有离当前位置足够近的页才允许绑定 player，
 *      其余的只画封面。见 StreamScreen 里对 attached 的计算。
 *
 * ── 关于 onRelease ────────────────────────────────────────────
 *
 * 解绑必须放在 AndroidView 的 onRelease 里，而不是 DisposableEffect 的
 * onDispose。后者在每次作用域结束时都会触发（pager 快速滑动时非常频繁），
 * 每次 player = null 都会释放解码器；而 onRelease 只在 view 真正被移除时
 * 调用一次，正好对应「这一页不需要了」的时机。
 *
 * @param attached 这一页是否允许占用播放器槽。为 false 时不绑定 player，
 *   只保留一个空的 PlayerView（由调用方在下面垫封面）。滑动过程中
 *   pager 会临时组合到更远的页，那些页不该去抢只有 3 个的播放器。
 */
@Composable
fun VideoSurface(
    slot: Int,
    video: Video,
    pool: PlayerPool,
    modifier: Modifier = Modifier,
    attached: Boolean = true,
    onEnded: () -> Unit = {},
) {
    val context = LocalContext.current
    val viewRef = remember { arrayOfNulls<PlayerView>(1) }

    // 装载媒体：同一个 id 幂等，滑回来不会重新缓冲。
    // 只有 attached 时才值得 prepare —— 不显示的页占着解码器纯属浪费。
    LaunchedEffect(slot, video.id, attached) {
        if (attached) {
            pool.load(slot, video.id, video.streamUrl)
        }
    }

    AndroidView(
        modifier = modifier,
        factory = {
            (LayoutInflater.from(context)
                .inflate(R.layout.view_video_surface, null) as PlayerView).apply {
                viewRef[0] = this
                if (attached) pool.bindView(slot, this)
            }
        },
        update = { view ->
            if (attached) {
                pool.bindView(slot, view)
            } else {
                // 让出槽位：别的页可能正等着用这个 player 显示画面
                pool.unbindView(slot, view)
            }
        },
        onRelease = { view ->
            pool.unbindView(slot, view)
            viewRef[0] = null
        },
    )

    // 播完回调：挂在池里的 player 上，页面销毁时摘掉。
    //
    // ★ key 里**不能**放 attached。
    //   踩过：加了之后页滑出视口 → listener 被移除，而视频正是在那段时间
    //   播完的，onEnded 直接丢失；滑回来时 player 停在 STATE_ENDED，
    //   playExclusive 只在 index 变化时才跑，于是永久黑屏。
    //   监听器本身几乎零成本，挂着不碍事，不随可见性启停。
    DisposableEffect(slot, video.id) {
        val player = pool.player(slot)
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_ENDED) onEnded()
            }
        }
        player.addListener(listener)
        onDispose {
            player.removeListener(listener)
        }
    }
}
