package io.github.kucchi0001.dideo.ui.stream

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateFloatAsState
import coil.compose.AsyncImage
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.VolumeOff
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.kucchi0001.dideo.data.PlaybackPrefs
import io.github.kucchi0001.dideo.data.remote.Video
import io.github.kucchi0001.dideo.player.PlayerPool
import io.github.kucchi0001.dideo.player.VideoSurface
import io.github.kucchi0001.dideo.ui.theme.DideoColors
import io.github.kucchi0001.dideo.ui.theme.DideoMotion
import io.github.kucchi0001.dideo.ui.theme.DideoRadius
import io.github.kucchi0001.dideo.ui.widget.MiniProgressBar
import io.github.kucchi0001.dideo.ui.widget.PlaybackBar
import kotlin.math.abs
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

/**
 * 播放页。
 *
 * 三件事必须同时成立，缺一个手感就塌：
 *  1. 竖向分页（VerticalPager）—— 手指跟手
 *  2. 三槽播放器池 —— 切换不闪黑
 *  3. UI 自动隐藏 —— 沉浸，且换条时不闪（Web 版踩过的坑）
 */
@Composable
fun StreamScreen(
    viewModel: StreamViewModel,
    pool: PlayerPool,
    /** 底部导航栏占用的高度；叠层要避开它，否则会和 Tab 叠在一起 */
    bottomInset: Dp = 0.dp,
    /** 播放偏好；null 表示还在读取，先按默认值跑 */
    prefs: PlaybackPrefs? = null,
    /** 矮屏（手机横屏）：叠层收紧，别把视频盖掉大半 */
    compact: Boolean = false,
    /**
     * 左侧叠层要避开的宽度（横屏悬浮侧栏占位）。
     *
     * 视频本身是全屏居中的，不该被推；但页码/标题这些文字如果从最左边起，
     * 会被浮在上面的侧栏盖住。所以只把文字层推开，画面不动。
     */
    leftInset: Dp = 0.dp,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    // UI 可见性：播放中隐藏，暂停/交互后短暂显示
    var uiVisible by remember { mutableStateOf(false) }
    // 真实播放状态（会因换条加载而短暂为 false）
    var playing by remember { mutableStateOf(false) }
    /**
     * 用户意图上的暂停。
     *
     * 不能用 `!playing` 判断「暂停」：换条时新 mediaItem 还在 prepare，
     * playing 必然短暂为 false，于是 UI 和暂停图标会闪一下 ——
     * Web 版就是因为这个出现了「切换时下方断层」。
     * 这里只认用户的显式操作。
     */
    var userPaused by remember { mutableStateOf(false) }
    var muted by remember { mutableStateOf(prefs?.mutedByDefault ?: true) }

    // 预加载条数：0/1/2，直接决定池里保留几个 ExoPlayer 的解码器。
    // 必须在下面那个 LaunchedEffect 之前声明，它是 key 的一部分。
    val preloadCount = prefs?.preloadCount ?: 2

    val player = pool.player(pool.slotFor(state.index))

    // 跟随播放器状态
    LaunchedEffect(player) {
        while (isActive) {
            playing = player.isPlaying
            delay(200)
        }
    }

    // 拖动进度条时临时显示 UI
    var scrubbing by remember { mutableStateOf(false) }

    /**
     * 迷你进度条正在拖到哪。
     *
     * 拖动时这条会接管 PlaybackBar 的显示 —— 不然叠层展开之后，
     * 用户手指在动、画面里那条粗进度条却显示 player 的旧位置，
     * 看起来像拖动没反应。
     */
    var miniScrubFrac by remember { mutableStateOf<Float?>(null) }

    /** 长按加速是否生效中 —— 只用来驱动中间那个 2× 提示 */
    var holding by remember { mutableStateOf(false) }

    // index 变化时：装载当前槽 → 播放 → 按预加载策略收缩其余槽 → 重置暂停意图
    //
    // 这里显式 load 一次是必须的：VideoSurface 的 LaunchedEffect 以 (slot, video.id)
    // 为 key，页面被 beyondViewportPageCount 保活后 key 不变，就不会重跑。
    // 而 trimTo 可能把相邻槽 stop 掉了（loadedVideoId 置 -1），
    // 滑过去时若没有这次显式 load，画面就会是空的。
    LaunchedEffect(state.index, preloadCount) {
        val slot = pool.slotFor(state.index)
        state.trail.getOrNull(state.index)?.let { pool.load(slot, it.id, it.streamUrl) }
        pool.playExclusive(slot)
        pool.trimTo(slot, preloadCount)
        userPaused = false
        uiVisible = false
        viewModel.onVideoShown(state.index)
    }

    // 用户暂停或正在拖动 → 常驻；否则交互后 2 秒隐去
    LaunchedEffect(userPaused, uiVisible, scrubbing) {
        if (userPaused || scrubbing) {
            uiVisible = true
        } else if (uiVisible) {
            delay(2000)
            if (!scrubbing) uiVisible = false
        }
    }

    LaunchedEffect(muted) { pool.setMuted(muted) }

    // 偏好从磁盘读回来后应用一次默认静音。
    // 只应用一次：否则用户手动取消静音后，任何重组都会把设置又套回去。
    var prefsApplied by remember { mutableStateOf(false) }
    LaunchedEffect(prefs) {
        val p = prefs ?: return@LaunchedEffect
        if (prefsApplied) return@LaunchedEffect
        prefsApplied = true
        muted = p.mutedByDefault
        if (!p.autoplay) pool.pauseAll()
    }


    Box(Modifier.fillMaxSize().background(DideoColors.Void)) {
        when {
            state.loading -> LoadingState()
            state.error != null && state.trail.isEmpty() -> ErrorState(state.error!!, viewModel::retry)
            state.trail.isEmpty() -> EmptyState()
            else -> {
                val pagerState = rememberPagerState(
                    initialPage = state.index,
                    pageCount = { state.trail.size },
                )

                // 分页变化 → 通知 ViewModel 补数据
                LaunchedEffect(pagerState) {
                    snapshotFlow { pagerState.currentPage }.collect { page ->
                        viewModel.onIndexChange(page)
                    }
                }
                // 外部 index 变化（如「下一条」按钮）→ 驱动分页
                LaunchedEffect(state.index) {
                    if (pagerState.currentPage != state.index) {
                        pagerState.animateScrollToPage(state.index)
                    }
                }
                // 轨迹被重置（从仓库点开某条）→ 分页必须回到 0，
                // 否则 pageCount 变小后停留在越界位置会闪白
                LaunchedEffect(state.trail.firstOrNull()?.id) {
                    if (pagerState.currentPage >= state.trail.size) {
                        pagerState.scrollToPage(0)
                    }
                }

                VerticalPager(
                    state = pagerState,
                    modifier = Modifier.fillMaxSize(),
                    beyondViewportPageCount = 1,
                    // key 用「页码 + 视频 id」而不是纯 id。
                    //
                    // 纯 id 依赖 trail 绝对不重复，一旦上游漏了去重就崩
                    // （IllegalArgumentException: Key "14" was already used）。
                    // 去重已经在 ViewModel 里做了，但这是最后一道防线：
                    // 页码天然唯一，拼上去之后无论 trail 怎样都不会撞 key。
                    key = { page ->
                        val id = state.trail.getOrNull(page)?.id ?: -1
                        "$page-$id"
                    },
                ) { page ->
                    val video = state.trail.getOrNull(page)
                    if (video != null) {
                        // 只有离当前页 ±1 的页才允许占用播放器槽。
                        //
                        // 槽位按 page % 3 分配，而 pager 在滑动过程中会临时
                        // 组合更远的页 —— page + 2 在 mod 3 下正好等于 page - 1
                        // 的槽，两页抢一个 player，谁最后绑定谁有画面，另一个黑。
                        // 这就是回滑黑屏的根因。限死 ±1 之后，占用槽的页永远
                        // 只有 3 个且互不冲突。
                        //
                        // ★ 这里必须用外部的 state.index，**不能读 pagerState**。
                        //   在 VerticalPager 的 item 内容里读 pagerState.currentPage
                        //   会造成循环依赖：currentPage 变 → item 重组 → 又去读
                        //   currentPage，结果是 pager 完全滚不动（表现为滑动无反应、
                        //   页码卡在原地）。这个坑踩过，注释留在这里。
                        val attached = abs(page - state.index) <= 1
                        VideoPage(
                            video = video,
                            index = page,
                            pool = pool,
                            attached = attached,
                            onTap = {
                                val slot = pool.slotFor(pagerState.currentPage)
                                val p = pool.player(slot)
                                if (p.isPlaying) {
                                    p.pause()
                                    userPaused = true
                                } else {
                                    p.play()
                                    userPaused = false
                                }
                                uiVisible = true
                            },
                            // 长按 2x。只认这一页自己的槽，别去动别人的 player。
                            onHoldStart = {
                                pool.player(pool.slotFor(page)).setPlaybackSpeed(HOLD_SPEED)
                                holding = true
                            },
                            onHoldEnd = {
                                pool.player(pool.slotFor(page)).setPlaybackSpeed(1f)
                                holding = false
                            },
                            onEnded = { viewModel.advance() },
                        )
                    }
                }

                // 长按加速提示。
                //
                // 长按只改播放速度，画面本身没有可感知的变化 —— 不给提示的话
                // 用户会怀疑是不是没按到。放在中间偏上，是因为中间正下方
                // 可能压着暂停指示（虽然两者互斥，但位置留着更稳）。
                AnimatedVisibility(
                    visible = holding,
                    enter = fadeIn(animationSpec = tween(90)),
                    exit = fadeOut(animationSpec = tween(160)),
                    modifier = Modifier
                        .align(Alignment.Center)
                        .offset(y = (-72).dp),
                ) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color(0xA608080A))
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                    ) {
                        Text(
                            text = "${HOLD_SPEED.toInt()}×",
                            fontSize = 17.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = DideoColors.Fg,
                        )
                    }
                }

                // 暂停指示：只认用户意图，换条加载中不显示
                AnimatedVisibility(
                    visible = userPaused && !state.loading,
                    enter = fadeIn(),
                    exit = fadeOut(),
                    modifier = Modifier.align(Alignment.Center),
                ) {
                    Box(
                        modifier = Modifier
                            .size(82.dp)
                            .clip(CircleShape)
                            .background(Color(0x6108080A)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PlayArrow,
                            contentDescription = null,
                            tint = Color(0xEBFFFFFF),
                            modifier = Modifier
                                .padding(start = 4.dp)
                                .size(36.dp),
                        )
                    }
                }

                // 底部叠层
                AnimatedVisibility(
                    visible = uiVisible || userPaused,
                    enter = fadeIn(),
                    exit = fadeOut(),
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = bottomInset),
                ) {
                    StreamOverlay(
                        compact = compact,
                        leftInset = leftInset,
                        video = state.current,
                        index = state.index,
                        total = state.trail.size,
                        player = player,
                        playing = !userPaused,
                        muted = muted,
                        onTogglePlay = {
                            if (player.isPlaying) {
                                player.pause()
                                userPaused = true
                            } else {
                                player.play()
                                userPaused = false
                            }
                        },
                        onToggleMute = { muted = !muted },
                        onPrev = viewModel::retreat,
                        onNext = viewModel::advance,
                        onScrubStart = { scrubbing = true },
                        onScrubEnd = { scrubbing = false },
                        overrideFraction = miniScrubFrac,
                    )
                }

                // ── 迷你进度条：完整叠层收起后留在底部的那一条 ──
                //
                // 挂载条件只看 userPaused：暂停时叠层常驻，这条没意义。
                // 播放中始终挂载，用 alpha 淡入淡出 —— 如果用 AnimatedVisibility
                // 在拖动开始时卸载，正在进行的拖动手势会被 cancel，用户拖到一半就断。
                //
                // enabled 与 alpha 反向：叠层展开时这条只做视觉残留，
                // 触摸交给完整 UI 的进度条，避免底部 32dp 热区吃掉画面点击。
                if (!userPaused) {
                    val miniAlpha by animateFloatAsState(
                        targetValue = if (uiVisible) 0f else 1f,
                        animationSpec = tween(durationMillis = if (uiVisible) 140 else 260),
                        label = "miniBarAlpha",
                    )
                    MiniProgressBar(
                        player = player,
                        // ★ 拖动期间必须保持 enabled。
                        //
                        // onScrubStart 会把 uiVisible 置 true，若 enabled 直接取
                        // !uiVisible，pointerInput 的 key 变化会让它重建并立刻
                        // return，正在进行的拖动被 cancel —— 表现为「拖一下进度
                        // 跳了一段，但完整 UI 没保持」。加 scrubbing 兜住这一段。
                        enabled = !uiVisible || scrubbing,
                        onScrubStart = { scrubbing = true },
                        onScrubFraction = { miniScrubFrac = it },
                        onScrubEnd = {
                            scrubbing = false
                            miniScrubFrac = null
                        },
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(horizontal = 20.dp)

                            // ★ 必须和 StreamOverlay 里 PlaybackBar 的轨道中心对齐。
                            //
                            // 不对齐的话，按住迷你条拖动、完整叠层展开的那一瞬间，
                            // 进度条会从一条位置跳到另一条位置 —— 视觉上是个断层，
                            // 手感也跟着糊。
                            //
                            // 92dp 是量出来的：叠层 Column 的 16dp 底部内边距，
                            // 加上控制行 48dp、间距 6dp、PlaybackBar 半高 22dp。
                            // 迷你条这边是 76dp 内边距 + 32dp 热区的半高 16dp。
                            //
                            // 叠层布局若再调整，这个数要跟着改。
                            .padding(bottom = MINI_BAR_BOTTOM)
                    )
                }
            }
        }
    }
}


/**
 * 迷你进度条距底部的内边距。
 *
 * 目标是让它的轨道中心与 StreamOverlay 里 PlaybackBar 的轨道中心落在
 * 同一条水平线上，这样展开完整叠层时进度条不会跳位置。
 *
 * 92dp（叠层轨道中心距安全区底）= 76dp（本内边距）+ 16dp（32dp 热区的半高）。
 */
private val MINI_BAR_BOTTOM = 76.dp

/** 长按加速的倍率。2x 是移动端通行的做法，再高会显得急促。 */
private const val HOLD_SPEED = 2f

@Composable
private fun VideoPage(
    video: Video,
    index: Int,
    pool: PlayerPool,
    attached: Boolean,
    onTap: () -> Unit,
    onHoldStart: () -> Unit,
    onHoldEnd: () -> Unit,
    onEnded: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(DideoColors.Void)
            // 单击 / 长按自己识别，不用 detectTapGestures。
            //
            // 踩过的坑：原来用 `detectTapGestures(onTap, onLongPress)` 配一个
            // 并行的 pointerInput 去盯抬手，结果 onLongPress 从不触发 ——
            // 两个 pointerInput 在同一节点上互抢事件流。而 detectTapGestures
            // 本身又不给「长按松手」的回调，拿不到 onHoldEnd，只能全自己来。
            //
            // 三条规则：
            //   · 不消费 down，也不消费 move —— 纵向滑动必须留给 VerticalPager
            //   · 按住超过 longPressTimeout 且没移动 → 长按加速，松手还原
            //   · 没移动就抬起来 → 单击
            // 单击 / 长按自己识别。
            //
            // 三条规则：
            //   · 不消费 down，也不消费 move —— 纵向滑动必须留给 VerticalPager
            //   · 按住超过 longPressTimeout 且没移动 → 长按加速，松手还原
            //   · 没移动就抬起来 → 单击
            .pointerInput(attached) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    var moved = false

                    val settledEarly = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) break
                            if (change.positionChange().getDistance() > viewConfiguration.touchSlop) {
                                moved = true
                                break
                            }
                        }
                        true
                    }

                    if (settledEarly == null) {
                        // 长按成立：加速，然后盯到松手
                        if (attached) onHoldStart()
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) break
                        }
                        if (attached) onHoldEnd()
                    } else if (!moved) {
                        onTap()
                    }
                }
            },
    ) {
        // 不占用播放器槽的页（滑动时 pager 临时组合到的远处页）只画封面。
        // 这些页不在视口里，但如果不垫底就会露出纯黑，滚动过程中容易看出闪。
        if (!attached && video.coverUrl != null) {
            AsyncImage(
                model = video.coverUrl,
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize(),
            )
        }

        VideoSurface(
            slot = pool.slotFor(index),
            video = video,
            pool = pool,
            modifier = Modifier.fillMaxSize(),
            attached = attached,
            onEnded = onEnded,
        )
    }
}

@Composable
private fun StreamOverlay(
    compact: Boolean,
    leftInset: Dp,
    video: Video?,
    index: Int,
    total: Int,
    player: androidx.media3.exoplayer.ExoPlayer,
    playing: Boolean,
    muted: Boolean,
    onTogglePlay: () -> Unit,
    onToggleMute: () -> Unit,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    onScrubStart: () -> Unit,
    onScrubEnd: () -> Unit,
    overrideFraction: Float? = null,
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                Brush.verticalGradient(
                    listOf(Color.Transparent, Color(0xF5050506)),
                ),
            ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    start = (if (compact) 16.dp else 20.dp) + leftInset,
                    end = if (compact) 16.dp else 20.dp,
                )
                .padding(
                    // 顶部从 56dp 收到 32dp：侧栏改为垂直居中后，
                    // 叠层必须整体下沉并收紧，才能让出中间那段空间。
                    top = if (compact) 8.dp else 20.dp,
                    bottom = if (compact) 8.dp else 16.dp,
                ),
            verticalArrangement = Arrangement.spacedBy(if (compact) 4.dp else 6.dp),
        ) {
            Text(
                text = "${(index + 1).toString().padStart(2, '0')} / $total",
                fontFamily = FontFamily.Monospace,
                fontSize = if (compact) 10.sp else 11.5.sp,
                // 用 FgDim 不用 FgMute：这一行紧挨着侧栏的投影区，
                // 最暗的那一档在里面会彻底消失，页码就白写了
                color = DideoColors.FgDim,
            )
            Text(
                text = video?.title ?: "",
                fontSize = if (compact) 18.sp else 25.sp,
                lineHeight = if (compact) 24.sp else 32.sp,
                fontWeight = FontWeight.Medium,
                color = DideoColors.Fg,
                maxLines = if (compact) 1 else 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = buildString {
                    video?.duration?.let { append(formatTime(it)) }
                    video?.aspectRatio?.let { append("  ·  "); append(formatRatio(it)) }
                    video?.sizeBytes?.let { if (it > 0) { append("  ·  "); append(formatSize(it)) } }
                },
                fontFamily = FontFamily.Monospace,
                fontSize = if (compact) 11.sp else 13.sp,
                color = DideoColors.FgDim,
            )

            if (!compact) Spacer(Modifier.height(4.dp))

            PlaybackBar(
                player = player,
                onScrubStart = onScrubStart,
                onScrubEnd = onScrubEnd,
                overrideFraction = overrideFraction,
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OverlayIcon(
                    playing = playing,
                    muted = muted,
                    onTogglePlay = onTogglePlay,
                    onToggleMute = onToggleMute,
                    compact = compact,
                )
                Spacer(Modifier.width(8.dp))
                NowTime(player, compact = compact)

                Spacer(Modifier.weight(1f))

                OverlayButton(onClick = onPrev, compact = compact) {
                    Icon(Icons.Rounded.KeyboardArrowUp, null, tint = DideoColors.FgDim, modifier = Modifier.size(22.dp))
                }
                OverlayButton(onClick = onNext, compact = compact) {
                    Icon(Icons.Rounded.KeyboardArrowDown, null, tint = DideoColors.FgDim, modifier = Modifier.size(22.dp))
                }
            }
        }
    }
}

@Composable
private fun OverlayIcon(
    playing: Boolean,
    muted: Boolean,
    onTogglePlay: () -> Unit,
    onToggleMute: () -> Unit,
    compact: Boolean,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        OverlayButton(onClick = onTogglePlay, compact = compact) {
            Icon(
                imageVector = if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                contentDescription = if (playing) "暂停" else "播放",
                tint = DideoColors.Fg,
                modifier = Modifier.size(22.dp),
            )
        }
        OverlayButton(onClick = onToggleMute, compact = compact) {
            Icon(
                imageVector = if (muted) Icons.Rounded.VolumeOff else Icons.Rounded.VolumeUp,
                contentDescription = if (muted) "取消静音" else "静音",
                tint = DideoColors.FgDim,
                modifier = Modifier.size(22.dp),
            )
        }
    }
}

@Composable
private fun OverlayButton(
    onClick: () -> Unit,
    compact: Boolean = false,
    content: @Composable () -> Unit,
) {
    Box(
        modifier = Modifier
            // 触控目标不低于 44dp：Material 的最小可点区域，
            // compact 只缩视觉，不缩这条底线
            .size(if (compact) 44.dp else 48.dp)
            .clip(CircleShape)
            .clickableNoRipple(onClick),
        contentAlignment = Alignment.Center,
    ) {
        content()
    }
}

@Composable
private fun NowTime(player: androidx.media3.exoplayer.ExoPlayer, compact: Boolean) {
    var position by remember { mutableLongStateOf(0L) }
    var duration by remember { mutableLongStateOf(0L) }
    LaunchedEffect(player) {
        while (isActive) {
            position = player.currentPosition
            duration = player.duration.coerceAtLeast(0L)
            delay(250)
        }
    }
    Text(
        text = "${formatTime(position / 1000.0)} / ${formatTime(duration / 1000.0)}",
        fontFamily = FontFamily.Monospace,
        fontSize = if (compact) 11.5.sp else 12.5.sp,
        color = DideoColors.FgDim,
    )
}

@Composable
private fun LoadingState() {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        CircularProgressIndicator(color = DideoColors.Accent, strokeWidth = 2.dp, modifier = Modifier.size(28.dp))
    }
}

@Composable
private fun EmptyState() {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text("还没有可播放的视频", color = DideoColors.FgMute, fontSize = 14.sp)
    }
}

@Composable
private fun ErrorState(message: String, onRetry: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("连接中断", color = DideoColors.Fg, fontSize = 16.sp)
        Spacer(Modifier.height(6.dp))
        Text(message, color = DideoColors.FgMute, fontSize = 12.5.sp)
        Spacer(Modifier.height(16.dp))
        Box(
            modifier = Modifier
                .clip(androidx.compose.foundation.shape.RoundedCornerShape(DideoRadius.Sm.dp))
                .background(DideoColors.Raised)
                .clickableNoRipple(onRetry)
                .padding(horizontal = 20.dp, vertical = 12.dp),
        ) {
            Text("重试", color = DideoColors.FgDim, fontSize = 13.sp)
        }
    }
}

// ── 小工具 ────────────────────────────────────────────────────

private fun Modifier.clickableNoRipple(onClick: () -> Unit): Modifier =
    this.clickable(
        interactionSource = MutableInteractionSource(),
        indication = null,
        onClick = onClick,
    )

internal fun formatTime(seconds: Double): String {
    if (!seconds.isFinite() || seconds < 0) return "0:00"
    val total = seconds.toInt()
    val m = total / 60
    val s = total % 60
    return "%d:%02d".format(m, s)
}

/**
 * 画面比例。
 *
 * 容差 0.012：之前用 0.02，范围太宽，2.35 会被吞成 21:9（2.333）。
 * 宁可显示真实数字，也不要把 2.35 这个常见的宽银幕比例标错。
 */
internal fun formatRatio(ratio: Double): String {
    if (!ratio.isFinite() || ratio <= 0) return "—"
    val known = listOf(16.0 / 9, 4.0 / 3, 1.0, 3.0 / 4, 9.0 / 16, 21.0 / 9)
    val labels = listOf("16:9", "4:3", "1:1", "3:4", "9:16", "21:9")
    known.forEachIndexed { i, k -> if (kotlin.math.abs(ratio - k) < 0.012) return labels[i] }
    return "%.2f".format(ratio)
}

/**
 * 文件大小。
 *
 * 三个量级统一保留一位小数再抹掉 ".0" —— 之前 KB 用 %.0f、MB 用 %.0f、
 * GB 用 %.1f，同一列里精度不一致，1.5 KB 会被显示成 2 KB。
 */
internal fun formatSize(bytes: Long): String {
    if (bytes < 1024) return "$bytes B"
    val (value, unit) = when {
        bytes >= 1L shl 30 -> bytes / (1L shl 30).toDouble() to "GB"
        bytes >= 1L shl 20 -> bytes / (1L shl 20).toDouble() to "MB"
        else -> bytes / (1L shl 10).toDouble() to "KB"
    }
    val text = "%.1f".format(value).removeSuffix(".0")
    return "$text $unit"
}
