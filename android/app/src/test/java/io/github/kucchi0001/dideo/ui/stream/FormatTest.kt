package io.github.kucchi0001.dideo.ui.stream

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 播放页的格式化函数。
 *
 * 这些函数直接出现在界面上，算错会当场露馅：
 * 一个 65 秒的视频显示成 "1:5" 而不是 "1:05"，用户第一眼就看到了。
 */
class FormatTest {

    @Test
    fun `秒数补零`() {
        assertEquals("0:00", formatTime(0.0))
        assertEquals("0:05", formatTime(5.0))
        assertEquals("0:59", formatTime(59.0))
        assertEquals("1:00", formatTime(60.0))
        assertEquals("1:05", formatTime(65.0))
        assertEquals("9:59", formatTime(599.0))
    }

    @Test
    fun `超过一小时仍按分秒显示`() {
        // 不看小时：个人视频库很少有超过一小时的条目，
        // 多一个 "1:00:00" 的格式分支反而让宽度不稳定
        assertEquals("60:00", formatTime(3600.0))
        assertEquals("61:30", formatTime(3690.0))
    }

    @Test
    fun `小数秒向下取整`() {
        assertEquals("0:07", formatTime(7.9))
    }

    @Test
    fun `非法时长不会崩也不会出负数`() {
        assertEquals("0:00", formatTime(-1.0))
        assertEquals("0:00", formatTime(Double.NaN))
        assertEquals("0:00", formatTime(Double.POSITIVE_INFINITY))
    }

    @Test
    fun `常见画面比例可读化`() {
        assertEquals("16:9", formatRatio(16.0 / 9))
        assertEquals("4:3", formatRatio(4.0 / 3))
        assertEquals("1:1", formatRatio(1.0))
        assertEquals("3:4", formatRatio(3.0 / 4))
        assertEquals("9:16", formatRatio(9.0 / 16))
        assertEquals("21:9", formatRatio(21.0 / 9))
    }

    @Test
    fun `带轻微误差的比例仍被识别`() {
        // ffprobe 给出的宽高比常带小数误差，不能用精确相等
        assertEquals("16:9", formatRatio(1.777))
        assertEquals("9:16", formatRatio(0.5625))
    }

    @Test
    fun `非常见比例退回两位小数`() {
        assertEquals("2.35", formatRatio(2.35))
        assertEquals("1.85", formatRatio(1.85))
    }

    @Test
    fun `文件大小分档`() {
        assertEquals("512 B", formatSize(512))
        assertEquals("1 KB", formatSize(1024))
        assertEquals("1.5 KB", formatSize(1536))
        assertEquals("1 MB", formatSize(1024L * 1024))
        assertEquals("1.5 GB", formatSize((1.5 * 1024 * 1024 * 1024).toLong()))
    }

    @Test
    fun `零字节不显示成负数或异常`() {
        assertEquals("0 B", formatSize(0))
    }
}
