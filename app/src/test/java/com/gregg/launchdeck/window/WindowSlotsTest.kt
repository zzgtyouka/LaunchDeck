package com.gregg.launchdeck.window

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WindowSlotsTest {

    // ---------- 规则 1：主窗口为空 ----------

    @Test
    fun 主窗口为空时新应用进入主窗口且不影响侧窗() {
        val slots = WindowSlots<Int>(mainOccupant = null, sideOccupant0 = 10, sideOccupant1 = 20, sideOccupant2 = 30)

        val result = slots.placeNew(1)

        assertEquals(SlotPosition.Main, result.newPosition)
        assertNull(result.movedOccupant)
        assertNull(result.movedTo)
        assertNull(result.closedOccupant)
        assertEquals(1, slots.occupantAt(SlotPosition.Main))
        assertEquals(10, slots.occupantAt(SlotPosition.Side(0)))
        assertEquals(20, slots.occupantAt(SlotPosition.Side(1)))
        assertEquals(30, slots.occupantAt(SlotPosition.Side(2)))
    }

    // ---------- 规则 2：存在空侧窗 ----------

    @Test
    fun 有空侧窗时原主窗口应用移到编号最小的空侧窗() {
        // 侧窗 0 和 2 已占用，只有侧窗 1 为空
        val slots = WindowSlots<Int>(mainOccupant = 100, sideOccupant0 = 10, sideOccupant1 = null, sideOccupant2 = 30)

        val result = slots.placeNew(200)

        assertEquals(SlotPosition.Main, result.newPosition)
        assertEquals(100, result.movedOccupant)
        assertEquals(SlotPosition.Side(1), result.movedTo)
        assertNull(result.closedOccupant)
        assertEquals(200, slots.occupantAt(SlotPosition.Main))
        assertEquals(10, slots.occupantAt(SlotPosition.Side(0)))
        assertEquals(100, slots.occupantAt(SlotPosition.Side(1)))
        assertEquals(30, slots.occupantAt(SlotPosition.Side(2)))
    }

    // ---------- 规则 3：侧窗全满 ----------

    @Test
    fun 侧窗全满时新应用替换主窗口并关闭原应用() {
        val slots = WindowSlots<Int>(mainOccupant = 100, sideOccupant0 = 10, sideOccupant1 = 20, sideOccupant2 = 30)

        val result = slots.placeNew(200)

        assertEquals(SlotPosition.Main, result.newPosition)
        assertNull(result.movedOccupant)
        assertNull(result.movedTo)
        assertEquals(100, result.closedOccupant)
        assertEquals(200, slots.occupantAt(SlotPosition.Main))
        assertEquals(10, slots.occupantAt(SlotPosition.Side(0)))
        assertEquals(20, slots.occupantAt(SlotPosition.Side(1)))
        assertEquals(30, slots.occupantAt(SlotPosition.Side(2)))
    }

    // ---------- 规则 4：互换 ----------

    @Test
    fun 主窗口为空时点击侧窗把该侧窗应用移到主窗口() {
        val slots = WindowSlots<Int>(sideOccupant1 = 20)

        val result = slots.swapWithMain(1)

        assertEquals(1, result.sideIndex)
        assertEquals(20, result.toMain)
        assertNull(result.toSide)
        assertEquals(20, slots.occupantAt(SlotPosition.Main))
        assertNull(slots.occupantAt(SlotPosition.Side(1)))
    }

    @Test
    fun 主窗口不为空时点击侧窗互换两个应用() {
        val slots = WindowSlots<Int>(mainOccupant = 100, sideOccupant2 = 30)

        val result = slots.swapWithMain(2)

        assertEquals(2, result.sideIndex)
        assertEquals(30, result.toMain)
        assertEquals(100, result.toSide)
        assertEquals(30, slots.occupantAt(SlotPosition.Main))
        assertEquals(100, slots.occupantAt(SlotPosition.Side(2)))
    }

    @Test(expected = IllegalArgumentException::class)
    fun 互换时侧窗编号越界会抛出异常() {
        val slots = WindowSlots<Int>()
        slots.swapWithMain(3)
    }

    @Test(expected = IllegalArgumentException::class)
    fun 互换时侧窗编号为负数会抛出异常() {
        val slots = WindowSlots<Int>()
        slots.swapWithMain(-1)
    }

    // ---------- 规则 5：关闭 ----------

    @Test
    fun 关闭位置上的应用后该位置为空且其他位置不变() {
        val slots = WindowSlots<Int>(mainOccupant = 100, sideOccupant0 = 10, sideOccupant1 = 20, sideOccupant2 = 30)

        assertEquals(10, slots.clear(SlotPosition.Side(0)))
        assertEquals(20, slots.clear(SlotPosition.Side(1)))
        assertEquals(100, slots.clear(SlotPosition.Main))

        assertNull(slots.occupantAt(SlotPosition.Main))
        assertNull(slots.occupantAt(SlotPosition.Side(0)))
        assertNull(slots.occupantAt(SlotPosition.Side(1)))
        assertEquals(30, slots.occupantAt(SlotPosition.Side(2)))
    }

    @Test
    fun 关闭空位置返回空() {
        val slots = WindowSlots<Int>()

        assertNull(slots.clear(SlotPosition.Main))
        assertNull(slots.clear(SlotPosition.Side(2)))
    }

    // ---------- 查询 ----------

    @Test
    fun 查询主窗口和侧窗的占用者() {
        val slots = WindowSlots<Int>(mainOccupant = 100, sideOccupant1 = 20)

        assertEquals(100, slots.occupantAt(SlotPosition.Main))
        assertNull(slots.occupantAt(SlotPosition.Side(0)))
        assertEquals(20, slots.occupantAt(SlotPosition.Side(1)))
        assertNull(slots.occupantAt(SlotPosition.Side(2)))
    }

    @Test
    fun find返回占用者所在位置() {
        val slots = WindowSlots<Int>(mainOccupant = 100, sideOccupant0 = 10, sideOccupant2 = 30)

        assertEquals(SlotPosition.Main, slots.find(100))
        assertEquals(SlotPosition.Side(0), slots.find(10))
        assertEquals(SlotPosition.Side(2), slots.find(30))
        assertNull(slots.find(999))
    }

    @Test
    fun 构造参数可以恢复各位置的状态() {
        val slots = WindowSlots<Int>(mainOccupant = 100, sideOccupant0 = 10, sideOccupant1 = 20, sideOccupant2 = 30)

        assertEquals(100, slots.occupantAt(SlotPosition.Main))
        assertEquals(10, slots.occupantAt(SlotPosition.Side(0)))
        assertEquals(20, slots.occupantAt(SlotPosition.Side(1)))
        assertEquals(30, slots.occupantAt(SlotPosition.Side(2)))
    }

    // ---------- 点击空侧窗加号：把主窗口应用移到侧窗 ----------

    @Test
    fun 主窗口应用可以移到指定的空侧窗() {
        val slots = WindowSlots<Int>(mainOccupant = 100, sideOccupant0 = 10)

        val moved = slots.moveMainToSide(2)

        assertEquals(100, moved)
        assertNull(slots.occupantAt(SlotPosition.Main))
        assertEquals(10, slots.occupantAt(SlotPosition.Side(0)))
        assertNull(slots.occupantAt(SlotPosition.Side(1)))
        assertEquals(100, slots.occupantAt(SlotPosition.Side(2)))
    }

    @Test
    fun 主窗口为空时移到侧窗不做改动() {
        val slots = WindowSlots<Int>(sideOccupant0 = 10)

        assertNull(slots.moveMainToSide(1))
        assertNull(slots.occupantAt(SlotPosition.Main))
        assertEquals(10, slots.occupantAt(SlotPosition.Side(0)))
        assertNull(slots.occupantAt(SlotPosition.Side(1)))
    }

    @Test
    fun 目标侧窗已被占用时移到侧窗不做改动() {
        val slots = WindowSlots<Int>(mainOccupant = 100, sideOccupant1 = 20)

        assertNull(slots.moveMainToSide(1))
        assertEquals(100, slots.occupantAt(SlotPosition.Main))
        assertEquals(20, slots.occupantAt(SlotPosition.Side(1)))
    }

    // ---------- 直接放进侧窗（拖拽放置） ----------

    @Test
    fun 空侧窗可以直接放入应用且不影响其他位置() {
        val slots = WindowSlots<Int>(mainOccupant = 100, sideOccupant0 = 10)

        assertEquals(true, slots.placeInSide(1, 20))
        assertEquals(20, slots.occupantAt(SlotPosition.Side(1)))
        assertEquals(100, slots.occupantAt(SlotPosition.Main))
        assertEquals(10, slots.occupantAt(SlotPosition.Side(0)))
    }

    @Test
    fun 已占用的侧窗拒绝直接放入() {
        val slots = WindowSlots<Int>(sideOccupant1 = 20)

        assertEquals(false, slots.placeInSide(1, 99))
        assertEquals(20, slots.occupantAt(SlotPosition.Side(1)))
    }

    // ---------- 侧窗互换（拖拽互换） ----------

    @Test
    fun 两个侧窗互换占用者() {
        val slots = WindowSlots<Int>(mainOccupant = 100, sideOccupant0 = 10, sideOccupant2 = 30)

        slots.swapSides(0, 2)

        assertEquals(30, slots.occupantAt(SlotPosition.Side(0)))
        assertEquals(10, slots.occupantAt(SlotPosition.Side(2)))
        assertEquals(100, slots.occupantAt(SlotPosition.Main))
    }

    @Test
    fun 空侧窗参与互换时另一方变空() {
        val slots = WindowSlots<Int>(sideOccupant0 = 10)

        slots.swapSides(0, 1)

        assertNull(slots.occupantAt(SlotPosition.Side(0)))
        assertEquals(10, slots.occupantAt(SlotPosition.Side(1)))
    }
}