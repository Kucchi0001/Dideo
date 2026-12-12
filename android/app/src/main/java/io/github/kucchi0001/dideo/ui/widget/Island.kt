package io.github.kucchi0001.dideo.ui.widget

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.kucchi0001.dideo.ui.theme.DideoColors

/**
 * 悬浮岛：导航容器的统一外观。
 *
 * 这是一条设计系统层面的修订 —— 之前 tokens 里写的是
 * 「层次靠 4 级底色差 + 1px hairline，不用阴影」。
 * 侧栏和底部导航改成离边留白的圆角卡片后，光靠色差撑不起「浮起来」的
 * 观感，必须补一层阴影。规则改为：**静态区块仍用色差，可交互的浮层才用阴影**。
 *
 * 阴影参数刻意压得很轻：暗底上不透明度一高就发灰，
 * 看起来不是「浮起」而是「脏了」。
 * 真正让层次成立的是 [DideoColors.Island] 比页面亮一档，
 * 阴影只是补一层边缘的柔化，别指望它单独扛起「浮起」的观感。
 */
object Island {
    /**
     * 离屏幕边缘的留白。
     *
     * 侧栏参与布局（不叠加），所以这两个值直接决定内容区被占掉多少。
     * 16/76 的组合吃掉 108dp，占 1280dp 屏宽的 8.4%，看着太重；
     * 12/68 收到 92dp，比例舒服一些。
     */
    val MARGIN = 12.dp

    val SIDE_WIDTH = 68.dp
    val SIDE_RADIUS = 24.dp
    val SIDE_ITEM = 56.dp

    /**
     * 顶部标签岛。
     *
     * 比侧栏矮：竖屏 411dp 宽的设备上，顶部每多占 8dp 都从视频里扣。
     * 48dp 是「图标+文字横排」还能看清的下限。
     */
    val TOP_HEIGHT = 48.dp
    val TOP_RADIUS = 24.dp
    val TOP_ITEM_WIDTH = 84.dp

    /**
     * 顶部标签半透明。
     *
     * 配方和侧栏不同：侧栏用的是 [DideoColors.Island]（较亮的灰）+ 0.78，
     * 那套放在亮色视频上会透出灰调，显脏。顶部标签压在画面正上方，
     * 所以换成**更深的底色 + 更低的透明度** —— 视频的颜色透上来会被压暗，
     * 看着像磨砂玻璃，而不是一块被染色的塑料。
     *
     * 0.66 的下限：再低，浅色视频会让 FgMute 的文字彻底读不清。
     */
    const val TOP_ALPHA = 0.66f

    /**
     * 侧栏的底透明度。
     *
     * 比顶部标签略高一点：侧栏面积大、里面还有图标和文字，
     * 底太透会让文字丢对比度。0.72 在「透出视频」和「读得清」
     * 之间比较稳。
     *
     * 注意底色必须配 Void（近黑）而不是 Island —— 亮底 + 高透明度
     * 在浅色视频上会泛灰，看着脏。这条和顶部标签是同一个道理。
     */
    const val SIDE_ALPHA = 0.72f


    /** 浮层阴影：低不透明度 + 大高度，柔和而非硬边 */
    val SHADOW_ELEVATION = 28.dp
    val SHADOW_ALPHA = 0.45f
}

/**
 * 把内容包成一块悬浮岛。
 *
 * 顺序有讲究：shadow → clip → background → border。
 * 先 clip 再 shadow 会把阴影裁掉，必须让 shadow 作用在最外层。
 */
@Composable
fun IslandSurface(
    shape: RoundedCornerShape,
    modifier: Modifier = Modifier,
    containerColor: Color = DideoColors.Island,
    /**
     * 不透明度。
     *
     * 横屏时侧栏是浮在视频上的，完全不透明会把画面切掉一块；
     * 0.78 让背景透出来一层，像磨砂玻璃，同时保证图标和文字的对比度。
     * 低于 0.7 时浅色视频会让白字发灰，高于 0.85 就失去浮层感了。
     */
    alpha: Float = 1f,
    contentPadding: PaddingValues = PaddingValues(0.dp),
    content: @Composable () -> Unit,
) {
    Box(
        modifier = modifier
            .shadow(
                elevation = Island.SHADOW_ELEVATION,
                shape = shape,
                clip = false,
                ambientColor = Color.Black.copy(alpha = Island.SHADOW_ALPHA),
                spotColor = Color.Black.copy(alpha = Island.SHADOW_ALPHA),
            )
            .clip(shape)
            .background(containerColor.copy(alpha = alpha))
            // 顶部内高光。暗色界面上这条 1px 的亮边比投影有效得多 ——
            // 它模拟「光从上方打在卡片上沿」，眼睛立刻读出弧度与浮起感。
            .drawWithContent {
                drawContent()
                drawLine(
                    brush = Brush.verticalGradient(
                        colors = listOf(
                            Color.White.copy(alpha = 0.10f),
                            Color.White.copy(alpha = 0.02f),
                        ),
                    ),
                    start = Offset(shape.topStart.toPx(Size.Zero, this), 0f),
                    end = Offset(size.width - 24.dp.toPx(), 0f),
                    strokeWidth = 1.dp.toPx(),
                )
            }
            // 描边用 Line 而不是 LineSoft：岛比背景亮了一档之后，
            // 需要一条稍强的轮廓线把边缘「收住」，否则大圆角会显得糊
            .border(1.dp, DideoColors.Line, shape)
            .padding(contentPadding),
    ) {
        content()
    }
}
