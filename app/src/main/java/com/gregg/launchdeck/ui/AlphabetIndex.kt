package com.gregg.launchdeck.ui

/**
 * 桌面字母索引条的纯逻辑：由应用列表的首字母算出"字母 → 第一个应用的索引"。
 *
 * 应用列表已经按数字、英文、中文拼音混排，所以输入顺序就是字母条的显示顺序：
 * "#" 在最前，其后是 A~Z。
 */
object AlphabetIndex {

    /**
     * 计算字母条上要显示的字母及其定位索引。
     *
     * @param sections 每个应用的首字母，顺序与应用列表一致；取值为 "A"~"Z" 或 "#"。
     * @return 按输入顺序去重后的（字母，第一个应用的索引）；没有应用时返回空列表。
     */
    fun starts(sections: List<String>): List<Pair<String, Int>> {
        val starts = LinkedHashMap<String, Int>()
        sections.forEachIndexed { index, section -> starts.putIfAbsent(section, index) }
        return starts.map { (section, index) -> section to index }
    }

    /**
     * 把字母条上的纵坐标换算成字母。
     *
     * 字母条上每个字母等分高度，所以按比例取整即可；坐标越界时取最上或最下的字母。
     *
     * @param heightPx 字母条的高度，单位像素；尚未布局时为 0，此时返回 null。
     */
    fun letterAt(sections: List<Pair<String, Int>>, heightPx: Int, y: Float): String? {
        if (heightPx <= 0 || sections.isEmpty()) return null
        val index = (y / heightPx * sections.size).toInt().coerceIn(0, sections.size - 1)
        return sections[index].first
    }
}