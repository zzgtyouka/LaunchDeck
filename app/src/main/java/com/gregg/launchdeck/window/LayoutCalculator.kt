package com.gregg.launchdeck.window

/**
 * 一个矩形区域，单位为整数像素。
 *
 * @property left 左边界。
 * @property top 上边界。
 * @property right 右边界。
 * @property bottom 下边界。
 */
data class Bounds(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
) {
    /** 区域宽度。 */
    val width: Int get() = right - left

    /** 区域高度。 */
    val height: Int get() = bottom - top
}

/**
 * 启动器界面上各区域的位置和大小。
 *
 * @property taskBar 顶部任务栏。
 * @property main 主窗口。
 * @property sides 三个侧窗，按编号从上到下排列。
 * @property sidesOnLeft 侧窗栏是否位于左侧。
 */
data class LayoutAreas(
    val taskBar: Bounds,
    val main: Bounds,
    val sides: List<Bounds>,
    val sidesOnLeft: Boolean,
)

/**
 * 侧窗虚拟屏幕的参数。
 *
 * @property width 虚拟屏幕宽度（像素）。
 * @property height 虚拟屏幕高度（像素）。
 * @property densityDpi 虚拟屏幕的显示密度。
 */
data class VirtualDisplaySpec(
    val width: Int,
    val height: Int,
    val densityDpi: Int,
)

/**
 * 根据屏幕可用区域计算界面布局和侧窗虚拟屏幕参数的纯计算工具。
 */
object LayoutCalculator {
    /** 侧窗数量。 */
    private const val SIDE_COUNT = 3

    /** 侧窗内应用布局所用的逻辑宽度，单位 dp。 */
    private const val SIDE_LOGICAL_WIDTH_DP = 393

    /** 显示密度的下限。 */
    private const val MIN_DENSITY_DPI = 120

    /**
     * 计算各界面区域的位置和大小。
     *
     * 布局：顶部一条任务栏，高度为总高度的 8%（四舍五入）；下方为主窗口和侧窗栏，
     * 侧窗栏总宽度为总宽度的 24%（四舍五入），[sidesOnLeft] 为 true 时位于左侧。
     * 三个侧窗等高，分配不均的余数分给靠上的侧窗。
     *
     * @param width 可用区域宽度（像素）。
     * @param height 可用区域高度（像素）。
     * @param sidesOnLeft 侧窗栏是否位于左侧。
     * @throws IllegalArgumentException 宽高不是正数。
     */
    fun calculate(width: Int, height: Int, sidesOnLeft: Boolean): LayoutAreas {
        require(width > 0 && height > 0) { "宽和高必须是正数，实际为 ${width}x${height}" }

        val taskBarHeight = roundPercent(height, 8)
        val sideWidth = roundPercent(width, 24)
        val contentTop = taskBarHeight
        val contentHeight = height - taskBarHeight
        val mainWidth = width - sideWidth

        val taskBar = Bounds(0, 0, width, taskBarHeight)
        val sideLeft = if (sidesOnLeft) 0 else mainWidth
        val mainLeft = if (sidesOnLeft) sideWidth else 0
        val main = Bounds(mainLeft, contentTop, mainLeft + mainWidth, height)

        val baseHeight = contentHeight / SIDE_COUNT
        val remainder = contentHeight % SIDE_COUNT
        val sides = ArrayList<Bounds>(SIDE_COUNT)
        var top = contentTop
        for (index in 0 until SIDE_COUNT) {
            val sideHeight = baseHeight + if (index < remainder) 1 else 0
            sides.add(Bounds(sideLeft, top, sideLeft + sideWidth, top + sideHeight))
            top += sideHeight
        }
        return LayoutAreas(taskBar, main, sides, sidesOnLeft)
    }

    /**
     * 计算侧窗显示区域对应的虚拟屏幕参数。
     *
     * 虚拟屏幕分辨率取显示区域的 2 倍；显示密度为“虚拟屏幕宽度×160÷393”四舍五入，下限为 120。
     *
     * @param viewWidth 侧窗显示区域宽度（像素）。
     * @param viewHeight 侧窗显示区域高度（像素）。
     * @throws IllegalArgumentException 宽高不是正数。
     */
    fun virtualDisplayFor(viewWidth: Int, viewHeight: Int): VirtualDisplaySpec {
        require(viewWidth > 0 && viewHeight > 0) { "宽和高必须是正数，实际为 ${viewWidth}x${viewHeight}" }
        val virtualWidth = viewWidth * 2
        val virtualHeight = viewHeight * 2
        // 四舍五入：加上分母的一半后做整数除法。
        val density = (virtualWidth * 160 + SIDE_LOGICAL_WIDTH_DP / 2) / SIDE_LOGICAL_WIDTH_DP
        return VirtualDisplaySpec(virtualWidth, virtualHeight, maxOf(density, MIN_DENSITY_DPI))
    }

    /** 计算 [total] 的 [percent] 百分比，四舍五入。 */
    private fun roundPercent(total: Int, percent: Int): Int = (total * percent + 50) / 100
}