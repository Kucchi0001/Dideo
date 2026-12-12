package io.github.kucchi0001.dideo.ui.theme

import androidx.compose.ui.graphics.Color

/**
 * 与 Web 版 tokens.css 一一对应。
 *
 * 改这里的时候记得同步 frontend/src/styles/tokens.css —— 两个端用同一套色，
 * 是「同一个产品」而不是「两个不同的 App」。
 */
object DideoColors {
    val Void = Color(0xFF050506)
    val Base = Color(0xFF08080A)
    val Raised = Color(0xFF0E0E11)

    /**
     * 悬浮岛专用底色。
     *
     * 比 [Raised] 再亮一档，是为了让导航层真正「浮」在内容之上。
     * 暗色主题下投影几乎不可见（黑上叠黑），层次只能靠亮度差建立 ——
     * 这也是为什么这里非要单开一个色值，而不是复用 Raised。
     */
    val Island = Color(0xFF1B1B23)
    val Overlay = Color(0xFF141418)
    val Float = Color(0xFF1A1A1F)
    val Inset = Color(0xFF0B0B0E)

    val Fg = Color(0xFFF2F0EC)
    val FgDim = Color(0xFFA8A5A0)
    val FgMute = Color(0xFF6E6B67)
    val FgOff = Color(0xFF46443F)
    val FgInv = Color(0xFF08080A)

    val LineSoft = Color(0x0EFFFFFF)
    val Line = Color(0x18FFFFFF)
    val LineHard = Color(0x29FFFFFF)

    val Accent = Color(0xFFE8A33D)
    val AccentHi = Color(0xFFF2B455)
    val AccentLo = Color(0xFFD6902C)

    val Ok = Color(0xFF5FBF8A)
    val Warn = Color(0xFFE8A33D)
    val Danger = Color(0xFFE2585B)
    val Info = Color(0xFF6E9BE8)
}

/** 与 tokens.css 的 --radius-* 对应 */
object DideoRadius {
    const val Xs = 6
    const val Sm = 10
    const val Md = 14
    const val Lg = 18
    const val Xl = 22
}

/** 动效时长，与 tokens.css 的 --dur-* 对应（毫秒） */
object DideoMotion {
    const val Instant = 90
    const val Fast = 150
    const val Base = 240
    const val Slow = 380
}

/** 触控目标下限。Web 版用 44 CSS px，这里用 44dp 对齐 */
object DideoSize {
    const val TouchTarget = 44
    const val TouchTargetLarge = 48
}
