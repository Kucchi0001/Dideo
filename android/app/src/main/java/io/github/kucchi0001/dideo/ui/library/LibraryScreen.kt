package io.github.kucchi0001.dideo.ui.library

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import io.github.kucchi0001.dideo.data.remote.Video
import io.github.kucchi0001.dideo.ui.stream.formatRatio
import io.github.kucchi0001.dideo.ui.stream.formatSize
import io.github.kucchi0001.dideo.ui.stream.formatTime
import io.github.kucchi0001.dideo.ui.theme.DideoColors
import io.github.kucchi0001.dideo.ui.theme.DideoRadius
import io.github.kucchi0001.dideo.ui.widget.PageHeader
import io.github.kucchi0001.dideo.ui.widget.PageMetrics

/**
 * 仓库页。
 *
 * 列数自适应：手机 2 列、平板 4–5 列。Compose 的 `GridCells.Adaptive`
 * 比手写断点稳，宽度变了自动重排，不需要维护一套档位表。
 */
@Composable
fun LibraryScreen(
    viewModel: LibraryViewModel,
    onOpen: (Video) -> Unit,
    /** 底部导航栏高度；网格要给它留出空间，否则最后一行会被压住 */
    bottomInset: androidx.compose.ui.unit.Dp = 0.dp,
    /** 矮屏（手机横屏）：页头压成两行，否则网格只剩一行的空间 */
    compact: Boolean = false,
    /** 顶部标签浮层占用的高度 */
    topInset: androidx.compose.ui.unit.Dp = 0.dp,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val gridState = rememberLazyGridState()

    // 接近底部时自动加载下一页
    val shouldLoadMore by remember {
        derivedStateOf {
            val last = gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            last >= state.items.size - 8 && state.items.isNotEmpty()
        }
    }
    androidx.compose.runtime.LaunchedEffect(shouldLoadMore) {
        if (shouldLoadMore) viewModel.loadMore()
    }

    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = 168.dp),
        state = gridState,
        modifier = modifier
            .fillMaxSize()
            .background(DideoColors.Base),
        contentPadding = PaddingValues(
            start = PageMetrics.H_PADDING,
            end = PageMetrics.H_PADDING,
            top = 12.dp + topInset,
            bottom = 24.dp + bottomInset,
        ),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        // 头部：标题 + 搜索 + 筛选，跨满整行
        item(span = { GridItemSpan(maxLineSpan) }) {
            Column {
                if (compact) {
                    // 横屏矮屏：标题和搜索并排，省掉一整行的高度
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        PageHeader(
                            title = "视频仓库",
                            trailing = "${state.visible.size} / ${state.total}",
                            compact = true,
                        )
                        Spacer(Modifier.width(16.dp))
                        Box(Modifier.weight(1f)) {
                            SearchField(
                                value = state.query,
                                onValueChange = viewModel::onQueryChange,
                                compact = true,
                            )
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        LibraryFilter.entries.forEach { f ->
                            FilterChip(
                                label = f.label,
                                active = state.filter == f,
                                onClick = { viewModel.onFilterChange(f) },
                                compact = true,
                            )
                        }
                    }
                    Spacer(Modifier.height(2.dp))
                } else {
                    PageHeader(
                        title = "视频仓库",
                        trailing = "${state.visible.size} / ${state.total}",
                    )
                    Spacer(Modifier.height(14.dp))
                    SearchField(
                        value = state.query,
                        onValueChange = viewModel::onQueryChange,
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        LibraryFilter.entries.forEach { f ->
                            FilterChip(
                                label = f.label,
                                active = state.filter == f,
                                onClick = { viewModel.onFilterChange(f) },
                            )
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                }
            }
        }

        when {
            state.loading -> {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Box(
                        Modifier.fillMaxWidth().height(160.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator(
                            color = DideoColors.Accent,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(26.dp),
                        )
                    }
                }
            }

            state.error != null -> {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    ErrorBlock(state.error!!, viewModel::reload)
                }
            }

            state.visible.isEmpty() -> {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Box(
                        Modifier.fillMaxWidth().height(160.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = if (state.query.isNotBlank()) "没有匹配的视频" else "还没有索引到视频",
                            color = DideoColors.FgMute,
                            fontSize = 13.sp,
                        )
                    }
                }
            }

            else -> {
                items(state.visible, key = { it.id }) { video ->
                    LibraryCard(video = video, onClick = { onOpen(video) })
                }
                if (state.loadingMore) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        Box(
                            Modifier.fillMaxWidth().height(60.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            CircularProgressIndicator(
                                color = DideoColors.FgMute,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchField(
    value: String,
    onValueChange: (String) -> Unit,
    compact: Boolean = false,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = if (compact) 40.dp else 48.dp)
            .clip(RoundedCornerShape(DideoRadius.Sm.dp))
            .background(DideoColors.Inset)
            .border(1.dp, DideoColors.Line, RoundedCornerShape(DideoRadius.Sm.dp))
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = Icons.Rounded.Search,
            contentDescription = null,
            tint = DideoColors.FgMute,
            modifier = Modifier.size(18.dp),
        )
        Spacer(Modifier.size(10.dp))
        Box(Modifier.weight(1f)) {
            if (value.isEmpty()) {
                Text(
                    text = "搜索标题或文件名",
                    fontSize = 13.sp,
                    color = DideoColors.FgOff,
                )
            }
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = true,
                textStyle = TextStyle(fontSize = 13.5.sp, color = DideoColors.Fg),
                cursorBrush = SolidColor(DideoColors.Accent),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun FilterChip(
    label: String,
    active: Boolean,
    onClick: () -> Unit,
    compact: Boolean = false,
) {
    Box(
        modifier = Modifier
            .heightIn(min = if (compact) 36.dp else 44.dp)
            .clip(RoundedCornerShape(DideoRadius.Xs.dp))
            .background(if (active) DideoColors.Accent.copy(alpha = 0.16f) else DideoColors.Raised)
            .border(
                1.dp,
                if (active) DideoColors.Accent.copy(alpha = 0.5f) else DideoColors.Line,
                RoundedCornerShape(DideoRadius.Xs.dp),
            )
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            )
            .padding(horizontal = if (compact) 14.dp else 16.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            fontSize = 12.5.sp,
            color = if (active) DideoColors.Accent else DideoColors.FgDim,
        )
    }
}

/**
 * 卡片。
 *
 * 画面用 `ContentScale.Fit` 而不是 `Crop` —— 和播放页的 `contain` 一致，
 * 封面永不裁切。容器固定 3:4，画面完整落在中间，留白由暗底填充。
 */
@Composable
private fun LibraryCard(video: Video, onClick: () -> Unit) {
    Column(
        modifier = Modifier
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            ),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(3f / 4f)
                .clip(RoundedCornerShape(DideoRadius.Sm.dp))
                .background(DideoColors.Void),
        ) {
            if (video.coverUrl != null) {
                AsyncImage(
                    model = video.coverUrl,
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            // 时长角标
            if (video.duration != null) {
                Text(
                    text = formatTime(video.duration),
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.5.sp,
                    color = DideoColors.Fg,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(6.dp)
                        .clip(RoundedCornerShape(DideoRadius.Xs.dp))
                        .background(DideoColors.Void.copy(alpha = 0.7f))
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                )
            }
            // 需转换标记
            if (video.playable == "no_browser") {
                Text(
                    text = "需转换",
                    fontSize = 10.sp,
                    color = DideoColors.Warn,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(6.dp)
                        .clip(RoundedCornerShape(DideoRadius.Xs.dp))
                        .background(DideoColors.Warn.copy(alpha = 0.16f))
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                )
            }
        }

        Spacer(Modifier.height(7.dp))
        Text(
            text = video.title,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            color = DideoColors.Fg,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = buildString {
                video.duration?.let { append(formatTime(it)); append("  ·  ") }
                video.aspectRatio?.let { append(formatRatio(it)); append("  ·  ") }
                append(formatSize(video.sizeBytes))
            },
            fontFamily = FontFamily.Monospace,
            fontSize = 10.5.sp,
            color = DideoColors.FgMute,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun ErrorBlock(message: String, onRetry: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(vertical = 40.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(message, color = DideoColors.FgMute, fontSize = 13.sp)
        Spacer(Modifier.height(14.dp))
        Row(
            modifier = Modifier
                .heightIn(min = 44.dp)
                .clip(RoundedCornerShape(DideoRadius.Xs.dp))
                .background(DideoColors.Raised)
                .clickable(onClick = onRetry)
                .padding(horizontal = 18.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                Icons.Rounded.Refresh,
                contentDescription = null,
                tint = DideoColors.FgDim,
                modifier = Modifier.size(16.dp),
            )
            Spacer(Modifier.size(6.dp))
            Text("重试", color = DideoColors.FgDim, fontSize = 13.sp)
        }
    }
}
