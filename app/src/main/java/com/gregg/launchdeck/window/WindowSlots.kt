package com.gregg.launchdeck.window

/**
 * 启动器界面上的窗口位置：一个主窗口和三个侧窗。
 */
sealed class SlotPosition {
    /** 主窗口。 */
    data object Main : SlotPosition()

    /** 三个侧窗之一，编号 0 到 2，在界面上从上到下排列。 */
    data class Side(val index: Int) : SlotPosition() {
        init {
            require(index in 0 until SIDE_COUNT) { "侧窗编号必须在 0 到 ${SIDE_COUNT - 1} 之间，实际为 $index" }
        }
    }

    companion object {
        /** 侧窗数量，固定为 3 个。 */
        const val SIDE_COUNT = 3
    }
}

/**
 * [WindowSlots.placeNew] 的分配结果。
 *
 * @property newPosition 新应用所在的位置，按规则恒为主窗口。
 * @property movedOccupant 被移动到侧窗的原主窗口占用者，没有则为空。
 * @property movedTo 被移动的占用者所在的新位置，没有移动时为空。
 * @property closedOccupant 因侧窗全满而被关闭的原主窗口占用者，没有则为空。
 */
data class PlaceResult<T>(
    val newPosition: SlotPosition,
    val movedOccupant: T?,
    val movedTo: SlotPosition?,
    val closedOccupant: T?,
)

/**
 * [WindowSlots.swapWithMain] 的互换结果。
 *
 * @property sideIndex 参与互换的侧窗编号。
 * @property toMain 从该侧窗移到主窗口的占用者，侧窗原本为空时为空。
 * @property toSide 从主窗口移到该侧窗的占用者，主窗口原本为空时为空。
 */
data class SwapResult<T>(
    val sideIndex: Int,
    val toMain: T?,
    val toSide: T?,
)

/**
 * 记录主窗口和三个侧窗各自运行中的应用，并实现打开、互换、关闭的分配规则。
 *
 * 每个位置最多运行一个应用（[T] 为应用句柄，例如任务编号）。
 *
 * @param mainOccupant 构造时主窗口的占用者，用于进程重建后恢复状态。
 * @param sideOccupant0 构造时侧窗 0 的占用者。
 * @param sideOccupant1 构造时侧窗 1 的占用者。
 * @param sideOccupant2 构造时侧窗 2 的占用者。
 */
class WindowSlots<T>(
    mainOccupant: T? = null,
    sideOccupant0: T? = null,
    sideOccupant1: T? = null,
    sideOccupant2: T? = null,
) {
    private var main: T? = mainOccupant
    private val sides = arrayListOf<T?>(null, null, null)

    init {
        sides[0] = sideOccupant0
        sides[1] = sideOccupant1
        sides[2] = sideOccupant2
    }

    /** 查询指定位置当前的占用者，位置为空时返回空。 */
    fun occupantAt(position: SlotPosition): T? = when (position) {
        SlotPosition.Main -> main
        is SlotPosition.Side -> sides[position.index]
    }

    /**
     * 按规则分配新应用：
     * 1. 主窗口为空：新应用进入主窗口。
     * 2. 主窗口有应用且存在空侧窗：原主窗口的应用移到编号最小的空侧窗，新应用进入主窗口。
     * 3. 主窗口有应用且三个侧窗都已占用：新应用替换主窗口，原主窗口的应用被关闭。
     *
     * 调用后内部状态已是分配后的状态。
     */
    fun placeNew(newOccupant: T): PlaceResult<T> {
        val previous = main
        if (previous == null) {
            main = newOccupant
            return PlaceResult(SlotPosition.Main, null, null, null)
        }
        val emptyIndex = sides.indexOfFirst { it == null }
        return if (emptyIndex >= 0) {
            sides[emptyIndex] = previous
            main = newOccupant
            PlaceResult(SlotPosition.Main, previous, SlotPosition.Side(emptyIndex), null)
        } else {
            main = newOccupant
            PlaceResult(SlotPosition.Main, null, null, previous)
        }
    }

    /**
     * 按规则把指定侧窗的应用与主窗口的应用互换。
     * 主窗口为空时，该侧窗的应用移到主窗口，侧窗变为空。
     *
     * @throws IllegalArgumentException 侧窗编号不在 0 到 2 之间。
     */
    fun swapWithMain(sideIndex: Int): SwapResult<T> {
        require(sideIndex in 0 until SlotPosition.SIDE_COUNT) {
            "侧窗编号必须在 0 到 ${SlotPosition.SIDE_COUNT - 1} 之间，实际为 $sideIndex"
        }
        val fromSide = sides[sideIndex]
        val fromMain = main
        sides[sideIndex] = fromMain
        main = fromSide
        return SwapResult(sideIndex, fromSide, fromMain)
    }

    /**
     * 点击空侧窗上的加号：把主窗口的应用移到这个侧窗，主窗口变为空。
     * 主窗口为空或该侧窗已被占用时不做改动，返回 null。
     */
    fun moveMainToSide(sideIndex: Int): T? {
        require(sideIndex in 0 until SlotPosition.SIDE_COUNT) {
            "侧窗编号必须在 0 到 ${SlotPosition.SIDE_COUNT - 1} 之间，实际为 $sideIndex"
        }
        val fromMain = main ?: return null
        if (sides[sideIndex] != null) return null
        sides[sideIndex] = fromMain
        main = null
        return fromMain
    }

    /** 把占用者直接放进指定的空侧窗；侧窗已被占用时不做改动，返回 false。 */
    fun placeInSide(sideIndex: Int, newOccupant: T): Boolean {
        require(sideIndex in 0 until SlotPosition.SIDE_COUNT) {
            "侧窗编号必须在 0 到 ${SlotPosition.SIDE_COUNT - 1} 之间，实际为 $sideIndex"
        }
        if (sides[sideIndex] != null) return false
        sides[sideIndex] = newOccupant
        return true
    }

    /** 互换两个侧窗的占用者。 */
    fun swapSides(indexA: Int, indexB: Int) {
        require(indexA in 0 until SlotPosition.SIDE_COUNT && indexB in 0 until SlotPosition.SIDE_COUNT) {
            "侧窗编号必须在 0 到 ${SlotPosition.SIDE_COUNT - 1} 之间"
        }
        val a = sides[indexA]
        sides[indexA] = sides[indexB]
        sides[indexB] = a
    }

    /** 清空指定位置，返回被清掉的占用者；该位置原本为空时返回空，其他位置不变。 */
    fun clear(position: SlotPosition): T? {
        val occupant = occupantAt(position)
        when (position) {
            SlotPosition.Main -> main = null
            is SlotPosition.Side -> sides[position.index] = null
        }
        return occupant
    }

    /** 返回该占用者所在的位置；不在任何位置时返回空。 */
    fun find(occupant: T): SlotPosition? {
        if (main == occupant) return SlotPosition.Main
        val index = sides.indexOfFirst { it == occupant }
        return if (index >= 0) SlotPosition.Side(index) else null
    }
}