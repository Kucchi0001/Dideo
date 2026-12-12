package io.github.kucchi0001.dideo.ui

import androidx.compose.animation.Crossfade
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import io.github.kucchi0001.dideo.DideoApp
import io.github.kucchi0001.dideo.R
import io.github.kucchi0001.dideo.data.PlaybackPrefs
import io.github.kucchi0001.dideo.data.remote.DideoClient
import io.github.kucchi0001.dideo.player.PlayerPool
import io.github.kucchi0001.dideo.ui.library.LibraryScreen
import io.github.kucchi0001.dideo.ui.library.LibraryViewModel
import io.github.kucchi0001.dideo.ui.settings.SettingsScreen
import io.github.kucchi0001.dideo.ui.settings.SettingsViewModel
import io.github.kucchi0001.dideo.ui.stream.StreamScreen
import io.github.kucchi0001.dideo.ui.stream.StreamViewModel
import io.github.kucchi0001.dideo.ui.theme.DideoColors
import io.github.kucchi0001.dideo.ui.widget.Island
import io.github.kucchi0001.dideo.ui.widget.IslandSurface
import io.github.kucchi0001.dideo.ui.theme.DideoRadius
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.IntOffset
import kotlin.math.roundToInt
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.border

enum class Tab(val label: String, val icon: ImageVector) {
    Stream("播放", Icons.Rounded.PlayArrow),
    Library("仓库", Icons.Rounded.VideoLibrary),
    Settings("设置", Icons.Rounded.Settings),
}

/**
 * 主壳：播放页与仓库页的切换 + 导航。
 *
 * 平板横屏（宽 ≥ 840dp）用左侧导航，其余用底部 Tab。
 * 判断依据是可用宽度而不是设备类型 —— 折叠屏展开、平板分屏都能落在
 * 正确的形态上。
 */
@Composable
fun StreamShell(baseUrl: String, onDisconnect: () -> Unit) {
    val context = LocalContext.current
    val app = context.applicationContext as DideoApp
    val configuration = LocalConfiguration.current
    val widthDp = configuration.screenWidthDp

    val client = remember(baseUrl) { DideoClient(baseUrl) }
    val pool = remember(baseUrl) { PlayerPool(context.applicationContext, client.okHttp) }

    DisposableEffect(pool) {
        onDispose { pool.release() }
    }

    val streamVm: StreamViewModel = viewModel(
        key = "stream-$baseUrl",
        factory = simpleFactory { StreamViewModel(client) },
    )
    val libraryVm: LibraryViewModel = viewModel(
        key = "library-$baseUrl",
        factory = simpleFactory { LibraryViewModel(client) },
    )
    val settingsVm: SettingsViewModel = viewModel(
        key = "settings-$baseUrl",
        factory = simpleFactory { SettingsViewModel(client, app.prefsStore) },
    )

    // 播放偏好：应用启动时读一次，之后跟随 DataStore 变化
    val prefs by app.prefsStore.prefs.collectAsStateWithLifecycle(initialValue = null)

    // 「断开并切换服务器」要顺带注销服务端会话。
    // 注销是尽力而为：网络不通也必须能断开，不能把用户困在这一页。
    val scope = rememberCoroutineScope()

    var tab by rememberSaveable { mutableStateOf(Tab.Stream) }

    // 两个独立判定，别混在一起：
    //   sideNav 看宽度 —— 够宽就放侧栏，把纵向空间全留给内容
    //   compact 看高度 —— 高不够就压缩页头与叠层，否则竖向元素会吃掉一半屏
    // 手机横屏（914×411dp）正好是 sideNav=true、compact=true：
    // 侧栏对横屏看视频有利（省的是宽度不是高度），该压的是纵向尺寸。
    val heightDp = configuration.screenHeightDp
    val sideNav = widthDp >= 840
    val compact = heightDp < 560

    // 侧栏是叠加层，不参与布局分配 —— 视频必须全屏居中。
    //
    // 上一版把侧栏做成居中悬浮，它的底边正好压到左下角的叠层文字上
    // （页码/标题/元数据），于是我改了 leftInset 把文字往右推，
    // 结果整块内容重心偏右，更难看。
    //
    // 真正的解法是让侧栏**避开**文字区域：靠上放，不跟底部叠层抢地方。
    // 文字保持原位，视频保持居中，侧栏也还在。
    val navReserve = if (sideNav) Island.SIDE_WIDTH + Island.MARGIN * 2 else 0.dp

    // 顶部标签是浮层。列表和表单要把它让出来，否则第一条内容会被压住。
    // 播放页例外 —— 它要让的是底部叠层，顶部本来就有黑边可用。
    val topReserve = if (sideNav) 0.dp else Island.TOP_HEIGHT + Island.MARGIN + 8.dp

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(DideoColors.Void)
            // edge-to-edge 下内容会延伸到系统栏下面；平板的任务栏尤其明显，
            // 不避让就会把底部控制条压住。
            .windowInsetsPadding(WindowInsets.safeDrawing),
    ) {
        // ── 内容层：铺满整屏，播放页因此是全屏居中的 ──
        Crossfade(
            targetState = tab,
            label = "tab",
            modifier = Modifier.fillMaxSize(),
        ) { current ->
            when (current) {
                // 播放页不加左内边距：视频独占整屏、几何居中
                Tab.Stream -> StreamScreen(
                    viewModel = streamVm,
                    pool = pool,
                    prefs = prefs,
                    compact = compact,
                    bottomInset = 0.dp,
                )
                // 列表和表单要避开侧栏，否则标题会被压在岛下面
                Tab.Library -> LibraryScreen(
                    viewModel = libraryVm,
                    onOpen = { video ->
                        streamVm.startFrom(video.id)
                        tab = Tab.Stream
                    },
                    compact = compact,
                    bottomInset = 0.dp,
                    topInset = topReserve,
                    modifier = Modifier.padding(start = navReserve),
                )
                Tab.Settings -> SettingsScreen(
                    viewModel = settingsVm,
                    onDisconnect = {
                        scope.launch { runCatching { client.logout() } }
                        onDisconnect()
                    },
                    bottomInset = 0.dp,
                    topInset = topReserve,
                    modifier = Modifier.padding(start = navReserve),
                )
            }
        }

        // ── 导航层：浮在内容之上 ──
        if (sideNav) {
            SideNav(
                current = tab,
                onSelect = { tab = it },
                // 正常屏高：居中偏上。
                //
                // 严格居中时，岛的底边圆角正好压在左下角「01 / 8」那一行上 ——
                // 不是文字太暗，是几何重叠。上移 24dp 后正好让出这一行，
                // 同时整体仍然看着是居中的（800dp 屏里只偏了 3%）。
                //
                // 矮屏（手机横屏 411dp）例外：侧栏和叠层各占近半屏，
                // 怎么挪都会打架，直接靠上。
                modifier = Modifier
                    .align(if (compact) Alignment.TopStart else Alignment.CenterStart)
                    .offset(y = if (compact) 0.dp else (-24).dp),
            )
        } else {
            TopTabs(
                current = tab,
                onSelect = { tab = it },
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = Island.MARGIN),
            )
        }
    }
}

/**
 * 顶部标签导航，带一点岛感。
 *
 * 为什么浮起来而不是占一行：竖屏 411dp 宽看 9:16 视频时，上下本来就有
 * 黑边，标签落在黑边里不遮画面；如果让它参与布局，视频区会直接少掉 60dp。
 *
 * 图标与文字横排而不是竖排 —— 顶部的高度比宽度金贵，
 * 横排能把 48dp 压住，竖排至少得 56dp。
 *
 * ── 长按拖动 ──────────────────────────────────────────────────
 * 长按任意标签后可以左右拖动，**拖动过程中不切换**，只认松手时的落点。
 * 同一手势内可以反复来回调整：拖到「仓库」觉得不对，拖回「播放」再拖到
 * 「设置」，全程不松手。
 *
 * 关键点是 [detectDragGesturesAfterLongPress] 只在长按成立之后才夺取手势，
 * 短按仍然穿给各标签自己的 clickable。所以「点击切换」和「拖动选择」
 * 互不干扰，不需要额外的互斥判断。
 */
@Composable
private fun TopTabs(current: Tab, onSelect: (Tab) -> Unit, modifier: Modifier = Modifier) {
    val tabs = Tab.entries
    val density = LocalDensity.current
    val haptics = LocalHapticFeedback.current

    // 槽位几何：用来把手势的像素位移换算成索引
    val itemWidthPx = with(density) { Island.TOP_ITEM_WIDTH.toPx() }
    val stepPx = with(density) { (Island.TOP_ITEM_WIDTH + 2.dp).toPx() }
    val stripWidthPx = stepPx * tabs.size - with(density) { 2.dp.toPx() }

    var dragging by remember { mutableStateOf(false) }
    /** 幽灵方块的中心 X（相对标签条左边缘） */
    var ghostCenterPx by remember { mutableFloatStateOf(0f) }
    /** 松手会落到哪个索引；-1 表示当前不在拖动态 */
    var hoverIndex by remember { mutableIntStateOf(-1) }

    fun updateHover(centerPx: Float) {
        hoverIndex = (centerPx / stepPx).toInt().coerceIn(0, tabs.lastIndex)
    }

    IslandSurface(
        shape = RoundedCornerShape(Island.TOP_RADIUS),
        modifier = modifier,
        contentPadding = PaddingValues(horizontal = 5.dp, vertical = 4.dp),
        // 深底 + 半透明：视频颜色透上来被压暗，才像磨砂玻璃
        containerColor = DideoColors.Void,
        alpha = Island.TOP_ALPHA,
    ) {
        Box {
            Row(
                modifier = Modifier.pointerInput(tabs.size) {
                    detectDragGesturesAfterLongPress(
                        onDragStart = { offset ->
                            dragging = true
                            // 长按成立给一次触觉：否则用户不知道已经进入拖动态，
                            // 会以为手指没按准
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            ghostCenterPx = offset.x.coerceIn(0f, stripWidthPx)
                            updateHover(ghostCenterPx)
                        },
                        onDrag = { change, amount ->
                            change.consume()
                            ghostCenterPx = (ghostCenterPx + amount.x).coerceIn(0f, stripWidthPx)
                            updateHover(ghostCenterPx)
                        },
                        onDragEnd = {
                            // 只在这里切换 —— 拖动过程中不响应，这是需求的核心
                            if (hoverIndex >= 0) onSelect(tabs[hoverIndex])
                            dragging = false
                            hoverIndex = -1
                        },
                        onDragCancel = {
                            dragging = false
                            hoverIndex = -1
                        },
                    )
                },
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                tabs.forEachIndexed { i, t ->
                    val active = t == current
                    // 拖动时：落点那一项提前亮起来，给「松手会去哪」的预览
                    val highlighted = dragging && i == hoverIndex
                    Row(
                        modifier = Modifier
                            .width(Island.TOP_ITEM_WIDTH)
                            .height(Island.TOP_HEIGHT - 8.dp)
                            .clip(RoundedCornerShape(Island.TOP_RADIUS - 8.dp))
                            .background(
                                when {
                                    // 拖动态下把原来的激活底色让出来，避免两个方块打架
                                    dragging -> Color.Transparent
                                    active -> DideoColors.Accent.copy(alpha = 0.13f)
                                    else -> Color.Transparent
                                },
                            )
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = { onSelect(t) },
                            ),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val tint = when {
                            highlighted -> DideoColors.Accent
                            draggedOut(dragging, active) -> DideoColors.FgOff
                            active -> DideoColors.Accent
                            else -> DideoColors.FgMute
                        }
                        Icon(
                            imageVector = t.icon,
                            contentDescription = t.label,
                            tint = tint,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(5.dp))
                        Text(
                            text = t.label,
                            fontSize = 12.sp,
                            color = tint,
                        )
                    }
                }
            }

            // 幽灵方块：跟着手指走，松手才「落」下
            if (dragging) {
                Box(
                    modifier = Modifier
                        .offset {
                            IntOffset(
                                (ghostCenterPx - itemWidthPx / 2f).roundToInt(),
                                0,
                            )
                        }
                        .width(Island.TOP_ITEM_WIDTH)
                        .height(Island.TOP_HEIGHT - 8.dp)
                        .clip(RoundedCornerShape(Island.TOP_RADIUS - 8.dp))
                        .background(DideoColors.Accent.copy(alpha = 0.20f))
                        .border(
                            width = 1.dp,
                            color = DideoColors.Accent.copy(alpha = 0.55f),
                            shape = RoundedCornerShape(Island.TOP_RADIUS - 8.dp),
                        ),
                )
            }
        }
    }
}

/** 拖动态里，原本的激活项要淡下去，让「将去哪」成为唯一的焦点 */
private fun draggedOut(dragging: Boolean, active: Boolean): Boolean = dragging && active

/**
 * 左侧悬浮岛。
 *
 * 和底部岛是同一套语言，只是方向不同：离左边缘 16dp、垂直居中、
 * 圆角卡片。不再贴边铺满整列，四周留白让它看起来是「浮在画面上」。
 */
@Composable
private fun SideNav(
    current: Tab,
    onSelect: (Tab) -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier.padding(start = Island.MARGIN, top = Island.MARGIN * 3),
        contentAlignment = Alignment.TopStart,
    ) {
        SideNavBody(current = current, onSelect = onSelect)
    }
}

@Composable
private fun SideNavBody(current: Tab, onSelect: (Tab) -> Unit) {
    val tabs = Tab.entries
    val density = LocalDensity.current
    val haptics = LocalHapticFeedback.current

    // 和顶部标签同一套逻辑，只是把 X 换成 Y
    val itemHeightPx = with(density) { Island.SIDE_ITEM.toPx() }
    val stepPx = with(density) { (Island.SIDE_ITEM + 2.dp).toPx() }
    val stripHeightPx = stepPx * tabs.size - with(density) { 2.dp.toPx() }

    var dragging by remember { mutableStateOf(false) }
    var ghostCenterPx by remember { mutableFloatStateOf(0f) }
    var hoverIndex by remember { mutableIntStateOf(-1) }

    fun updateHover(centerPx: Float) {
        hoverIndex = (centerPx / stepPx).toInt().coerceIn(0, tabs.lastIndex)
    }

    IslandSurface(
        shape = RoundedCornerShape(Island.SIDE_RADIUS),
        contentPadding = PaddingValues(vertical = 10.dp),
        // 与顶部胶囊标签同一套配方：深底 + 半透明。
        // 用 Island（#1B1B23）当底色再压低 alpha 会在亮视频上泛灰，
        // 必须换成接近纯黑的 Void。
        containerColor = DideoColors.Void,
        alpha = Island.SIDE_ALPHA,
    ) {
        Column(
            modifier = Modifier.width(Island.SIDE_WIDTH),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // 品牌标识。外层撑到和 Tab 项一样的宽度并居中 ——
            // 否则图标的右边缘会比下面的 Tab 块短一截，整列看着是歪的。
            Box(
                modifier = Modifier.size(Island.SIDE_ITEM),
                contentAlignment = Alignment.Center,
            ) {
                Image(
                    painter = painterResource(R.drawable.ic_brand),
                    contentDescription = "Dideo",
                    modifier = Modifier.size(36.dp),
                )
            }
            Spacer(Modifier.height(14.dp))

            // 只有标签这一段吃长按拖动；品牌位不参与，
            // 否则从 logo 上按下去也会进入拖动态，很怪
            Box {
                Column(
                    modifier = Modifier.pointerInput(tabs.size) {
                        detectDragGesturesAfterLongPress(
                            onDragStart = { offset ->
                                dragging = true
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                ghostCenterPx = offset.y.coerceIn(0f, stripHeightPx)
                                updateHover(ghostCenterPx)
                            },
                            onDrag = { change, amount ->
                                change.consume()
                                ghostCenterPx =
                                    (ghostCenterPx + amount.y).coerceIn(0f, stripHeightPx)
                                updateHover(ghostCenterPx)
                            },
                            onDragEnd = {
                                if (hoverIndex >= 0) onSelect(tabs[hoverIndex])
                                dragging = false
                                hoverIndex = -1
                            },
                            onDragCancel = {
                                dragging = false
                                hoverIndex = -1
                            },
                        )
                    },
                ) {
                    tabs.forEachIndexed { i, t ->
                        val active = t == current
                        val highlighted = dragging && i == hoverIndex
                        Column(
                            modifier = Modifier
                                .size(Island.SIDE_ITEM)
                                .clip(RoundedCornerShape(Island.SIDE_RADIUS - 10.dp))
                                .background(
                                    when {
                                        dragging -> Color.Transparent
                                        active -> DideoColors.Accent.copy(alpha = 0.13f)
                                        else -> Color.Transparent
                                    },
                                )
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null,
                                    onClick = { onSelect(t) },
                                ),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                        ) {
                            val tint = when {
                                highlighted -> DideoColors.Accent
                                draggedOut(dragging, active) -> DideoColors.FgOff
                                active -> DideoColors.Accent
                                else -> DideoColors.FgMute
                            }
                            Icon(
                                imageVector = t.icon,
                                contentDescription = t.label,
                                tint = tint,
                                modifier = Modifier.size(21.dp),
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = t.label,
                                fontSize = 10.sp,
                                color = tint,
                            )
                        }
                        Spacer(Modifier.height(2.dp))
                    }
                }

                // 幽灵方块
                if (dragging) {
                    Box(
                        modifier = Modifier
                            .offset {
                                IntOffset(
                                    0,
                                    (ghostCenterPx - itemHeightPx / 2f).roundToInt(),
                                )
                            }
                            .size(Island.SIDE_ITEM)
                            .clip(RoundedCornerShape(Island.SIDE_RADIUS - 10.dp))
                            .background(DideoColors.Accent.copy(alpha = 0.20f))
                            .border(
                                width = 1.dp,
                                color = DideoColors.Accent.copy(alpha = 0.55f),
                                shape = RoundedCornerShape(Island.SIDE_RADIUS - 10.dp),
                            ),
                    )
                }
            }
        }
    }
}

/** 简化 ViewModel 工厂：只有一个构造参数时不需要写一整个 Factory 类 */
private inline fun <reified T : androidx.lifecycle.ViewModel> simpleFactory(
    crossinline create: () -> T,
): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <VM : androidx.lifecycle.ViewModel> create(modelClass: Class<VM>): VM = create() as VM
}