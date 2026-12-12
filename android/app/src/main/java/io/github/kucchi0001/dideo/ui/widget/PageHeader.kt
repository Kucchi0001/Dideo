package io.github.kucchi0001.dideo.ui.widget

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.kucchi0001.dideo.ui.theme.DideoColors

/**
 * 统一的页面尺寸常量。
 *
 * 之前仓库页左边距 16dp、设置页 20dp，标题都写死 26sp —— 各自看着都对，
 * 并排放就不像同一个 App。这些值集中在这里，改一处三个页面一起动。
 */
object PageMetrics {
    /** 页面内容的左右边距。所有带页头的页面都用它 */
    val H_PADDING = 20.dp

    /** 页面标题字号 */
    val TITLE_SIZE = 26.sp
    val TITLE_LINE = 32.sp

    /** 页头到正文的间距 */
    val HEADER_GAP = 20.dp
}

/**
 * 页面头：标题 + 可选右侧计数。
 *
 * 抽出来是为了让「仓库」「设置」以及以后任何页面长得一样。
 * 标题与计数用 baseline 对齐而不是 center —— 两者字号差一倍，
 * 居中对齐会让计数的视觉重心偏高。
 */
@Composable
fun PageHeader(
    title: String,
    modifier: Modifier = Modifier,
    trailing: String? = null,
    trailingColor: Color = DideoColors.FgMute,
    /** 矮屏用：标题缩到 20sp，省出纵向空间给内容 */
    compact: Boolean = false,
) {
    val titleSize = if (compact) 20.sp else PageMetrics.TITLE_SIZE
    val titleLine = if (compact) 26.sp else PageMetrics.TITLE_LINE

    Row(
        modifier = if (compact) modifier else modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Bottom,
        horizontalArrangement = Arrangement.Start,
    ) {
        Text(
            text = title,
            fontSize = titleSize,
            lineHeight = titleLine,
            fontWeight = FontWeight.Medium,
            letterSpacing = (-0.5).sp,
            color = DideoColors.Fg,
        )
        if (trailing != null) {
            Spacer(Modifier.width(10.dp))
            Text(
                text = trailing,
                fontFamily = FontFamily.Monospace,
                fontSize = if (compact) 11.sp else 12.sp,
                color = trailingColor,
                // 目测 4dp 让等宽数字的小写字母高度与标题基线对齐
                modifier = Modifier.padding(bottom = if (compact) 2.dp else 4.dp),
            )
        }
    }
}

/**
 * 分组小标题（设置页的「服务器」「播放」这类）。
 *
 * 字号统一放在这里，也是为了避免各页各写一个值。
 */
@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    Column(modifier) {
        Text(
            text = text,
            fontSize = 11.sp,
            lineHeight = 14.sp,
            letterSpacing = 0.8.sp,
            color = DideoColors.FgOff,
        )
        Spacer(Modifier.height(8.dp))
    }
}
