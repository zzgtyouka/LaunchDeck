package com.gregg.launchdeck.window

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class LayoutCalculatorTest {

    private val width = 1440
    private val height = 3136

    @Test
    fun 侧窗在右侧时各区域坐标正确() {
        val areas = LayoutCalculator.calculate(width, height, sidesOnLeft = false)

        // 任务栏高度为总高度的 8%（四舍五入）：3136 * 8% = 250.88 -> 251
        assertEquals(Bounds(0, 0, 1440, 251), areas.taskBar)

        // 侧窗栏宽度为总宽度的 24%（四舍五入）：1440 * 24% = 345.6 -> 346
        assertEquals(Bounds(0, 251, 1094, 3136), areas.main)
        assertEquals(Bounds(1094, 251, 1440, 1213), areas.sides[0])
        assertEquals(false, areas.sidesOnLeft)
    }

    @Test
    fun 侧窗在左侧时各区域坐标正确() {
        val areas = LayoutCalculator.calculate(width, height, sidesOnLeft = true)

        assertEquals(Bounds(0, 0, 1440, 251), areas.taskBar)
        // 主窗口在右侧，侧窗栏在左侧
        assertEquals(Bounds(346, 251, 1440, 3136), areas.main)
        assertEquals(Bounds(0, 251, 346, 1213), areas.sides[0])
        assertEquals(true, areas.sidesOnLeft)
    }

    @Test
    fun 三个侧窗从上到下排列且高度之和等于可用高度() {
        val areas = LayoutCalculator.calculate(width, height, sidesOnLeft = false)

        assertEquals(3, areas.sides.size)
        // 可用高度 3136 - 251 = 2885，2885 / 3 = 961 余 2，余数分给靠上的两个侧窗
        assertEquals(962, areas.sides[0].height)
        assertEquals(962, areas.sides[1].height)
        assertEquals(961, areas.sides[2].height)
        assertEquals(3136 - 251, areas.sides.sumOf { it.height })

        // 从上到下无缝衔接
        assertEquals(251, areas.sides[0].top)
        assertEquals(areas.sides[0].bottom, areas.sides[1].top)
        assertEquals(areas.sides[1].bottom, areas.sides[2].top)
        assertEquals(3136, areas.sides[2].bottom)
    }

    @Test
    fun 高度不能整除时余数分给靠上的侧窗() {
        // 103 * 8% = 8.24 -> 8，可用高度 95，95 / 3 = 31 余 2
        val areas = LayoutCalculator.calculate(300, 103, sidesOnLeft = false)

        assertEquals(8, areas.taskBar.height)
        assertEquals(32, areas.sides[0].height)
        assertEquals(32, areas.sides[1].height)
        assertEquals(31, areas.sides[2].height)
        assertEquals(95, areas.sides.sumOf { it.height })
    }

    @Test
    fun 区域之间无重叠() {
        for (sidesOnLeft in listOf(false, true)) {
            val areas = LayoutCalculator.calculate(width, height, sidesOnLeft)
            val all = listOf(areas.taskBar, areas.main) + areas.sides
            for (i in all.indices) {
                for (j in i + 1 until all.size) {
                    assertNoOverlap(all[i], all[j])
                }
            }
        }
    }

    @Test
    fun 虚拟屏幕的尺寸和密度与主屏幕相同() {
        val spec = LayoutCalculator.virtualDisplayFor(1440, 3136, 560)

        assertEquals(1440, spec.width)
        assertEquals(3136, spec.height)
        assertEquals(560, spec.densityDpi)
    }

    @Test
    fun 虚拟屏幕的尺寸和密度必须为正数() {
        assertThrows(IllegalArgumentException::class.java) { LayoutCalculator.virtualDisplayFor(0, 3136, 560) }
        assertThrows(IllegalArgumentException::class.java) { LayoutCalculator.virtualDisplayFor(1440, 0, 560) }
        assertThrows(IllegalArgumentException::class.java) { LayoutCalculator.virtualDisplayFor(1440, 3136, 0) }
    }

    private fun assertNoOverlap(a: Bounds, b: Bounds) {
        val overlaps = a.left < b.right && b.left < a.right && a.top < b.bottom && b.top < a.bottom
        assertTrue("区域 $a 与 $b 重叠", !overlaps)
    }
}