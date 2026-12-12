package io.github.kucchi0001.dideo.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.kucchi0001.dideo.ui.theme.DideoColors
import io.github.kucchi0001.dideo.ui.theme.DideoRadius
import io.github.kucchi0001.dideo.ui.widget.PageHeader
import io.github.kucchi0001.dideo.ui.widget.PageMetrics
import io.github.kucchi0001.dideo.ui.widget.SectionLabel

/**
 * 设置页。
 *
 * 手机上不该管服务器的目录与扫描 —— 那些留在 Web 端。
 * 这里只放三件事：连的是谁、播放偏好、断开。
 */
/** 设置页内容的最大宽度。窄于此值（手机）时自动占满 */
private val SETTINGS_MAX_WIDTH = 720.dp

@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel,
    onDisconnect: () -> Unit,
    bottomInset: androidx.compose.ui.unit.Dp = 0.dp,
    topInset: androidx.compose.ui.unit.Dp = 0.dp,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    // 居中而不是靠左。
    //
    // 平板上可用宽度有 1088dp，靠左会让右侧空出一大片，页头孤零零贴在
    // 左边看着很空。居中的代价是切页时标题会横向移动，但设置页是表单，
    // 视觉重心本来就该在中间，这点位移比「左重右空」容易接受。
    //
    // 宽度给到 720dp：560 太窄（两侧各留 264dp 空得明显），
    // 再宽就要跨过一行 90 多个字符，读起来累。720 是这两者之间的落点。
    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(DideoColors.Base),
        contentAlignment = Alignment.TopCenter,
    ) {
        val contentWidth = if (maxWidth > SETTINGS_MAX_WIDTH) SETTINGS_MAX_WIDTH else maxWidth
        Column(
            modifier = Modifier
                .width(contentWidth)
                .fillMaxHeight()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = PageMetrics.H_PADDING)
                .padding(top = 20.dp + topInset, bottom = bottomInset + 24.dp),
        ) {
            PageHeader(title = "设置")
            Spacer(Modifier.height(PageMetrics.HEADER_GAP))

            SectionCard(title = "服务器") {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = "地址",
                            fontSize = 13.5.sp,
                            color = DideoColors.Fg,
                        )
                        Spacer(Modifier.height(3.dp))
                        Text(
                            text = viewModel.baseUrl,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.5.sp,
                            color = DideoColors.FgMute,
                        )
                    }
                    IconButtonNoRipple(onClick = viewModel::refresh) {
                        Icon(
                            Icons.Rounded.Refresh,
                            contentDescription = "刷新",
                            tint = DideoColors.FgMute,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
                Divider()
                when {
                    state.loading -> Row(
                        Modifier.fillMaxWidth().padding(vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        CircularProgressIndicator(
                            color = DideoColors.FgMute,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.size(10.dp))
                        Text("读取中…", fontSize = 12.5.sp, color = DideoColors.FgMute)
                    }

                    state.error != null -> Row(
                        Modifier.fillMaxWidth().padding(vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = state.error!!,
                            fontSize = 12.5.sp,
                            color = DideoColors.Danger,
                        )
                    }

                    else -> {
                        val info = state.info
                        InfoRow("版本", info?.version ?: "—")
                        InfoRow("视频总数", info?.db?.videoCount?.toString() ?: "—")
                        InfoRow("封面就绪", "${info?.db?.readyCount ?: 0} / ${info?.db?.videoCount ?: 0}")
                    }
                }
            }

            Spacer(Modifier.height(16.dp))

            val playback by viewModel.prefs.collectAsStateWithLifecycle(
                initialValue = io.github.kucchi0001.dideo.data.PlaybackPrefs(),
            )

            SectionCard(title = "播放") {
                SwitchRow(
                    label = "默认静音",
                    checked = playback.mutedByDefault,
                    onChange = viewModel::setMuted,
                )
                Divider()
                SwitchRow(
                    label = "自动播放",
                    checked = playback.autoplay,
                    onChange = viewModel::setAutoplay,
                )
                Divider()
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("预加载", fontSize = 13.5.sp, color = DideoColors.Fg, modifier = Modifier.weight(1f))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(0, 1, 2).forEach { n ->
                            val active = playback.preloadCount == n
                            Box(
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(RoundedCornerShape(DideoRadius.Xs.dp))
                                    .background(
                                        if (active) DideoColors.Accent.copy(alpha = 0.16f)
                                        else DideoColors.Void,
                                    )
                                    .border(
                                        1.dp,
                                        if (active) DideoColors.Accent.copy(alpha = 0.5f) else DideoColors.Line,
                                        RoundedCornerShape(DideoRadius.Xs.dp),
                                    )
                                    .clickable(
                                        interactionSource = remember { MutableInteractionSource() },
                                        indication = null,
                                        onClick = { viewModel.setPreload(n) },
                                    ),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = n.toString(),
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 12.5.sp,
                                    color = if (active) DideoColors.Accent else DideoColors.FgDim,
                                )
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(16.dp))

            SectionCard(title = "连接") {
                ActionRow(
                    label = "断开并切换服务器",
                    danger = true,
                    onClick = onDisconnect,
                )
            }

            Spacer(Modifier.height(16.dp))

            Text(
                text = "Dideo for Android",
                fontSize = 11.5.sp,
                color = DideoColors.FgOff,
                modifier = Modifier.padding(start = 4.dp),
            )
        }
    }
}

@Composable
private fun SectionCard(
    title: String,
    content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit,
) {
    Column {
        SectionLabel(text = title)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(DideoRadius.Md.dp))
                .background(DideoColors.Raised)
                .border(1.dp, DideoColors.LineSoft, RoundedCornerShape(DideoRadius.Md.dp))
                .padding(horizontal = 16.dp),
            content = content,
        )
    }
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = { onChange(!checked) },
            ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, fontSize = 13.5.sp, color = DideoColors.Fg, modifier = Modifier.weight(1f))
        androidx.compose.material3.Switch(
            checked = checked,
            onCheckedChange = onChange,
            colors = androidx.compose.material3.SwitchDefaults.colors(
                checkedThumbColor = DideoColors.FgInv,
                checkedTrackColor = DideoColors.Accent,
                uncheckedThumbColor = DideoColors.FgMute,
                uncheckedTrackColor = DideoColors.Void,
                uncheckedBorderColor = DideoColors.Line,
            ),
        )
    }
}

@Composable
private fun Divider() {
    Box(
        Modifier
            .fillMaxWidth()
            .height(1.dp)
            .background(DideoColors.LineSoft),
    )
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, fontSize = 13.5.sp, color = DideoColors.Fg, modifier = Modifier.weight(1f))
        Text(
            text = value,
            fontFamily = FontFamily.Monospace,
            fontSize = 12.5.sp,
            color = DideoColors.FgDim,
        )
    }
}

@Composable
private fun ActionRow(label: String, danger: Boolean = false, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            fontSize = 13.5.sp,
            color = if (danger) DideoColors.Danger else DideoColors.Fg,
        )
    }
}

@Composable
private fun IconButtonNoRipple(onClick: () -> Unit, content: @Composable () -> Unit) {
    Box(
        modifier = Modifier
            .size(44.dp)
            .clip(RoundedCornerShape(DideoRadius.Xs.dp))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        content()
    }
}
