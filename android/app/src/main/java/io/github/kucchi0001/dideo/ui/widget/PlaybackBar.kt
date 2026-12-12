package io.github.kucchi0001.dideo.ui.widget

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import io.github.kucchi0001.dideo.ui.theme.DideoColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

/**
 * 播放进度条。
 *
 * Web 版在这里踩过三个坑，Android 上逐一对应处理：
 *
 *  - 拖动时不跟手   → 拖动期间用本地 fraction，不听 position 回流
 *  - 松手回弹       → 松手后暂留目标位置，等 player 追上再交还
 *  - 触控命中区太窄 → 视觉 4dp，外层 Box 撑到 44dp 的命中高度
 *
 * ExoPlayer 的 seekTo 本身就是帧级定位，不需要额外精度处理。
 */
@Composable
fun PlaybackBar(
    player: ExoPlayer,
    onScrubStart: () -> Unit = {},
    onScrubEnd: () -> Unit = {},
    overrideFraction: Float? = null,
) {
    var duration by remember { mutableLongStateOf(0L) }
    var positionFrac by remember { mutableFloatStateOf(0f) }
    var dragFrac by remember { mutableFloatStateOf(0f) }
    var dragging by remember { mutableStateOf(false) }
    var pendingFrac by remember { mutableStateOf<Float?>(null) }
    var widthPx by remember { mutableFloatStateOf(1f) }

    LaunchedEffect(player) {
        while (isActive) {
            val d = player.duration.coerceAtLeast(0L)
            duration = d
            if (!dragging) {
                positionFrac = if (d > 0) (player.currentPosition.toFloat() / d) else 0f
            }
            delay(120)
        }
    }

    // 松手后 pending 一直保持，直到真实位置靠近它，避免视觉回弹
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
        // 外部（迷你进度条）正在拖的时候以它为准。
        // 否则叠层展开的瞬间，这条会显示 player 的旧位置，
        // 而用户的手指已经在别处了 —— 看着像拖动没反应。
        overrideFraction != null -> overrideFraction
        dragging -> dragFrac
        pendingFrac != null -> pendingFrac!!
        else -> positionFrac
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(44.dp) // 命中高度；轨道画在中间 4dp
            .pointerInput(player, duration) {
                detectTapGestures { offset ->
                    if (duration <= 0) return@detectTapGestures
                    val frac = (offset.x / size.width).coerceIn(0f, 1f)
                    player.seekTo((frac * duration).toLong())
                    pendingFrac = frac
                }
            }
            .pointerInput(player, duration) {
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
        Canvas(modifier = Modifier.fillMaxWidth().height(44.dp)) {
            widthPx = size.width
            val cy = size.height / 2f
            val trackH = 4.dp.toPx()
            val radius = trackH / 2f

            // 轨道
            drawRoundRect(
                color = DideoColors.Line,
                topLeft = Offset(0f, cy - radius),
                size = Size(size.width, trackH),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(radius, radius),
            )
            // 已播放
            drawRoundRect(
                color = DideoColors.Accent,
                topLeft = Offset(0f, cy - radius),
                size = Size(size.width * shown, trackH),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(radius, radius),
            )
            // 拖点：拖动时更明显
            val knobR = if (dragging) 8.dp.toPx() else 6.dp.toPx()
            drawCircle(
                color = DideoColors.Fg,
                radius = knobR,
                center = Offset(size.width * shown, cy),
            )
        }
    }
}

