package io.github.kucchi0001.dideo.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 预加载策略的槽位算术。
 *
 * 这段逻辑决定「池里留几个 ExoPlayer 不解码器」，是内存占用的唯一切换点。
 * 算错的后果不是崩，而是要么白白多占一两个解码器（几十 MB），
 * 要么把正在播的槽 release 掉（画面直接黑）。
 *
 * 尤其 `active - 1` 在 active=0 时得到 -1，Kotlin 里 -1 % 3 == -1，
 * 不补 +slots 就会拿到不存在的槽位。
 */
class KeepSlotsTest {

    private val slots = 3

    @Test
    fun `extraSlots 为 0 时只留当前槽`() {
        assertEquals(setOf(0), keepSlotsFor(0, 0, slots))
        assertEquals(setOf(1), keepSlotsFor(1, 0, slots))
        assertEquals(setOf(2), keepSlotsFor(2, 0, slots))
    }

    @Test
    fun `extraSlots 为 1 时优先保留前进方向`() {
        // 用户主要往下滑，所以留「下一个」而不是「上一个」
        assertEquals(setOf(0, 1), keepSlotsFor(0, 1, slots))
        assertEquals(setOf(1, 2), keepSlotsFor(1, 1, slots))
        // 回绕：槽 2 的下一个是槽 0
        assertEquals(setOf(2, 0), keepSlotsFor(2, 1, slots))
    }

    @Test
    fun `extraSlots 为 2 时三个槽全留`() {
        assertEquals(setOf(0, 1, 2), keepSlotsFor(0, 2, slots))
        assertEquals(setOf(1, 2, 0), keepSlotsFor(1, 2, slots))
        assertEquals(setOf(2, 0, 1), keepSlotsFor(2, 2, slots))
    }

    @Test
    fun `额外的值被夹到池容量`() {
        // 池只有 3 个槽，要 5 个也只能给 3 个，不能返回不存在的槽号
        assertEquals(setOf(0, 1, 2), keepSlotsFor(0, 5, slots))
        assertEquals(setOf(0, 1, 2), keepSlotsFor(0, 99, slots))
        // 负数被当成 0
        assertEquals(setOf(0), keepSlotsFor(0, -3, slots))
    }

    @Test
    fun `负的 active 也能正确回绕`() {
        // 真实调用不会传负数，但取模逻辑错了会静默返回空集合，
        // 那样 trimTo 就会把三个槽全部 release，正在播的也没了
        assertEquals(setOf(5 % 3), keepSlotsFor(5, 0, slots))
        assertEquals(setOf(1), keepSlotsFor(4, 0, slots))
    }

    @Test
    fun `任何返回值都是合法槽号且一定包含当前槽`() {
        for (active in 0 until 6) {
            for (extra in -1..4) {
                val keep = keepSlotsFor(active, extra, slots)
                val safeActive = active % slots
                assertTrue("active=$active extra=$extra 丢了当前槽", safeActive in keep)
                assertTrue("active=$active extra=$extra 越界", keep.all { it in 0 until slots })
                assertTrue("active=$active extra=$extra 为空", keep.isNotEmpty())
                assertTrue("active=$active extra=$extra 超出上限", keep.size <= slots)
            }
        }
    }

    @Test
    fun `单槽池不会算出多余槽位`() {
        assertEquals(setOf(0), keepSlotsFor(0, 2, 1))
    }

    @Test
    fun `两槽池的两种配置`() {
        assertEquals(setOf(0), keepSlotsFor(0, 0, 2))
        assertEquals(setOf(0, 1), keepSlotsFor(0, 1, 2))
        assertEquals(setOf(0, 1), keepSlotsFor(1, 1, 2))
    }
}
