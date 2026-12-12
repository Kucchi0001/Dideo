package io.github.kucchi0001.dideo.ui.widget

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
@Composable
fun MiniProgressBar(
    player: ExoPlayer,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onScrubStart: () -> Unit = {},
    onScrubEnd: () -> Unit = {},
) {
    var duration by remember { mutableLongStateOf(0L) }
    var positionFrac by remember { mutableFloatStateOf(0f) }
    var dragFrac by remember { mutableFloatStateOf(0f) }
    var dragging by remember { mutableStateOf(false) }
    var pendingFrac by remember { mutableStateOf<Float?>(null) }

    LaunchedEffect(player) {
        while (isActive) {
            val d = player.duration.coerceAtLeast(0L)
            duration = d
            if (!dragging) {
                positionFrac = if (d > 0) (player.currentPosition.toFloat() / d) else 0f
            }
            delay(500)
        }
    }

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

    val shown = when {
        dragging -> dragFrac
        pendingFrac != null -> pendingFrac!!
        else -> positionFrac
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
