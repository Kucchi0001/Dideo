package io.github.kucchi0001.dideo.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/**
 * 只有暗色。整个产品是「影院暗黑」，没有浅色版本 —— 给视频播放器配浅色主题
 * 会让画面失去包围感。
 */
private val DideoColorScheme = darkColorScheme(
    primary = DideoColors.Accent,
    onPrimary = DideoColors.FgInv,
    secondary = DideoColors.AccentHi,
    onSecondary = DideoColors.FgInv,
    background = DideoColors.Base,
    onBackground = DideoColors.Fg,
    surface = DideoColors.Raised,
    onSurface = DideoColors.Fg,
    surfaceVariant = DideoColors.Overlay,
    onSurfaceVariant = DideoColors.FgDim,
    outline = DideoColors.Line,
    outlineVariant = DideoColors.LineSoft,
    error = DideoColors.Danger,
    onError = DideoColors.Fg,
)

/**
 * Web 版用系统字体栈（-apple-system / Segoe UI / Noto Sans CJK），
 * Android 上同样不内嵌字体，交给系统。等宽用 FontFamily.Monospace，
 * 与 Web 的 ui-monospace 栈对应。
 */
private val DideoTypography = Typography(
    displayLarge = TextStyle(fontSize = 40.sp, lineHeight = 45.sp, fontWeight = FontWeight.Medium, letterSpacing = (-0.6).sp),
    headlineLarge = TextStyle(fontSize = 28.sp, lineHeight = 34.sp, fontWeight = FontWeight.Medium, letterSpacing = (-0.5).sp),
    headlineMedium = TextStyle(fontSize = 21.sp, lineHeight = 28.sp, fontWeight = FontWeight.Medium, letterSpacing = (-0.25).sp),
    headlineSmall = TextStyle(fontSize = 17.sp, lineHeight = 24.sp, fontWeight = FontWeight.Medium),
    titleMedium = TextStyle(fontSize = 15.sp, lineHeight = 22.sp, fontWeight = FontWeight.Medium),
    bodyLarge = TextStyle(fontSize = 15.sp, lineHeight = 23.sp),
    bodyMedium = TextStyle(fontSize = 13.5.sp, lineHeight = 21.sp),
    bodySmall = TextStyle(fontSize = 12.sp, lineHeight = 18.sp),
    labelMedium = TextStyle(fontSize = 11.5.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium),
    labelSmall = TextStyle(fontSize = 10.5.sp, lineHeight = 15.sp, letterSpacing = 0.5.sp),
)

/** 数字与路径统一用等宽，避免计时器抖动 */
val MonoTextStyle = TextStyle(
    fontFamily = FontFamily.Monospace,
    fontSize = 12.sp,
    lineHeight = 18.sp,
    letterSpacing = 0.2.sp,
)

@Composable
fun DideoTheme(content: @Composable () -> Unit) {
    // 系统是否深色不影响本产品；保留调用是为了将来可能加「跟随系统降低动效」
    @Suppress("UNUSED_VARIABLE")
    val unused = isSystemInDarkTheme()
    MaterialTheme(
        colorScheme = DideoColorScheme,
        typography = DideoTypography,
        content = content,
    )
}
