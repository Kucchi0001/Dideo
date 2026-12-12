package io.github.kucchi0001.dideo.ui.widget

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.media3.exoplayer.ExoPlayer
import io.github.kucchi0001.dideo.ui.theme.DideoColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

/**
 * 迷你进度条 —— UI 收起后仍留在屏幕上的那一条细线。
 *
 * 解决的问题：播放页的叠层 2 秒后自动隐藏，之后画面完全干净，
 * 用户既不知道播到哪了，也没有可以抓的进度控件。这一条就是「最小值」：
 * 不占视觉，但余光能扫到，按下去能拖。
 *
 * 视觉 2dp、命中区 32dp（上下各扩 15dp）。细线本身按不准，
 * 热区必须比它宽一个数量级——这是移动端进度条的通用做法。
 *
 * 和 [PlaybackBar] 一样要处理三个坑：
 *  - 拖动时不跟手   → 拖动期间用本地 fraction，不听 position 回流
 *  - 松手回弹       → 松手后暂留目标位置，等 player 追上再交还
 *  - 命中区太窄     → 视觉 2dp，外层 Box 撑到 32dp
 *
 * 刷新用 500ms 而不是每帧：12 秒的视频上 500ms 是 4% 的进度差，
 * 视觉上仍然连续，而每帧轮询 currentPosition 会让主线程每 16ms 醒一次。
 *
 * @param enabled 完整叠层展开时传 false。此时这条只作为视觉残留淡出，
 *   必须让出触摸，否则底部 32dp 的热区会吃掉画面点击。
 */

/** 进度采样间隔。动画补间时长与它对齐，两者必须一致。 */
private const val POLL_MS = 120

/** 拖动时 seek 的节流间隔。每帧 seek 会把解码器打爆。 */
private const val SEEK_THROTTLE_MS = 80L

@Composable
fun MiniProgressBar(
    player: ExoPlayer,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onScrubStart: () -> Unit = {},
    onScrubFraction: (Float) -> Unit = {},
    onScrubEnd: () -> Unit = {},
) {
    var duration by remember { mutableLongStateOf(0L) }
    var positionFrac by remember { mutableFloatStateOf(0f) }
    var dragFrac by remember { mutableFloatStateOf(0f) }
    var dragging by remember { mutableStateOf(false) }
    var pendingFrac by remember { mutableStateOf<Float?>(null) }
    var lastSeekAt by remember { mutableLongStateOf(0L) }

    LaunchedEffect(player) {
        while (isActive) {
            val d = player.duration.coerceAtLeast(0L)
            duration = d
            if (!dragging) {
                positionFrac = if (d > 0) (player.currentPosition.toFloat() / d) else 0f
            }
            delay(POLL_MS.toLong())
        }
    }

    // 用动画把 500ms 一格的采样补成连续的。
    //
    // 直接拿 positionFrac 画会明显「一块一块」：12 秒的视频上 500ms 是 4.2%，
    // 眼睛看得很清楚。这里让目标值照旧 500ms 更新，动画在两次采样之间线性
    // 插值，视觉上就顺了。
    //
    // tween 的时长和轮询间隔对齐，否则会出现「追不上」或者「提前到站」的抖动。
    //
    // 注意保留 State 对象本身（不是 by 解包）：在 Canvas 的 draw lambda 里读
    // `.value`，只会触发重绘，不会让整个组件重组。
    val animatedFrac = animateFloatAsState(
        targetValue = positionFrac,
        animationSpec = tween(durationMillis = POLL_MS, easing = LinearEasing),
        label = "miniBarProgress",
    )

    LaunchedEffect(positionFrac, pendingFrac) {
        val target = pendingFrac ?: return@LaunchedEffect
        if (kotlin.math.abs(positionFrac - target) < 0.02f) pendingFrac = null
    }
    LaunchedEffect(pendingFrac) {
        if (pendingFrac != null) {
            delay(1200)
            pendingFrac = null
        }
    }

    // 拖动和「松手后等待 player 追上」的阶段必须直连真实值，
    // 不能走动画 —— 否则手指拖到哪进度条慢半拍，手感是糊的。
    val directFrac = when {
        dragging -> dragFrac
        pendingFrac != null -> pendingFrac!!
        else -> null
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            // 视觉只有 2dp，但热区 32dp —— 手指按得准才有可能拖得动
            .height(32.dp)
            .pointerInput(player, duration, enabled) {
                // 完整 UI 展开时这条只是视觉残留，不能抢触摸 ——
                // 否则底部 32dp 的热区会吃掉画面点击
                if (!enabled) return@pointerInput
                detectTapGestures { offset ->
                    if (duration <= 0) return@detectTapGestures
                    val frac = (offset.x / size.width).coerceIn(0f, 1f)
                    player.seekTo((frac * duration).toLong())
                    pendingFrac = frac
                }
            }
            .pointerInput(player, duration, enabled) {
                if (!enabled) return@pointerInput
                detectHorizontalDragGestures(
                    onDragStart = { offset ->
                        if (duration <= 0) return@detectHorizontalDragGestures
                        dragging = true
                        dragFrac = (offset.x / size.width).coerceIn(0f, 1f)
                        pendingFrac = null
                        onScrubStart()
                    },
                    onHorizontalDrag = { change, _ ->
                        if (duration <= 0) return@detectHorizontalDragGestures
                        dragFrac = (change.position.x / size.width).coerceIn(0f, 1f)

                        // 把拖动位置广播出去 —— 叠层展开后由 PlaybackBar 显示。
                        // 不广播的话，用户手指在动、画面里那条粗进度条却纹丝不动。
                        onScrubFraction(dragFrac)

                        // 顺带节流 seek，让画面也跟着走。不节流会把解码器打爆。
                        val now = System.currentTimeMillis()
                        if (now - lastSeekAt >= SEEK_THROTTLE_MS) {
                            lastSeekAt = now
                            player.seekTo((dragFrac * duration).toLong())
                        }
                    },
                    onDragEnd = {
                        if (duration > 0) {
                            player.seekTo((dragFrac * duration).toLong())
                            pendingFrac = dragFrac
                        }
                        dragging = false
                        onScrubEnd()
                    },
                    onDragCancel = {
                        dragging = false
                        onScrubEnd()
                    },
                )
            },
    ) {
        Canvas(modifier = Modifier.fillMaxWidth().height(32.dp)) {
            // 在 draw 阶段读 State，避免每次动画帧都重组组件
            val shown = directFrac ?: animatedFrac.value
            val cy = size.height / 2f
            val trackH = 2.dp.toPx()
            val radius = trackH / 2f
            val corner = CornerRadius(radius, radius)

            // 未播：白 12%。不用 Line 色，因为那条太暗，
            // 在纯黑画面上会完全消失。
            drawRoundRect(
                color = Color.White.copy(alpha = 0.12f),
                topLeft = Offset(0f, cy - radius),
                size = Size(size.width, trackH),
                cornerRadius = corner,
            )
            // 已播：品牌琥珀。这是整条上唯一的彩色，也是「余光能扫到」的来源。
            drawRoundRect(
                color = DideoColors.Accent,
                topLeft = Offset(0f, cy - radius),
                size = Size(size.width * shown, trackH),
                cornerRadius = corner,
            )
        }
    }
}
