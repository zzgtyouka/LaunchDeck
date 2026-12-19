package com.gregg.launchdeck.apps

import org.junit.Assert.assertEquals
import org.junit.Test

class AppNameSortTest {

    /** 测试用的汉字转拼音替身：逐字查表，只覆盖下面用例中出现的汉字。 */
    private val fake = AppNameSort.HanToLatin { text ->
        buildString {
            for (ch in text) append(PINYIN[ch] ?: ch.toString())
        }
    }

    @Test
    fun 排序键把汉字转成拼音并忽略空格与标点() {
        assertEquals("123yunpan", AppNameSort.sortKey("123云盘", fake))
        assertEquals("aipaiyipai", AppNameSort.sortKey("AI 拍一拍", fake))
        assertEquals("applemusic", AppNameSort.sortKey("Apple Music", fake))
        assertEquals("itzhijia", AppNameSort.sortKey("IT之家", fake))
        assertEquals("wangyiyunyinyue", AppNameSort.sortKey("网易云音乐", fake))
        assertEquals("360anquanweishi", AppNameSort.sortKey("360安全卫士", fake))
        assertEquals("weixin", AppNameSort.sortKey("  微信", fake))
        assertEquals("", AppNameSort.sortKey("（）·", fake))
    }

    @Test
    fun 首字母取拼音首字母() {
        assertEquals("#", AppNameSort.sectionOf(AppNameSort.sortKey("123云盘", fake)))
        assertEquals("A", AppNameSort.sectionOf(AppNameSort.sortKey("AI 拍一拍", fake)))
        assertEquals("B", AppNameSort.sectionOf(AppNameSort.sortKey("比亚迪", fake)))
        assertEquals("W", AppNameSort.sectionOf(AppNameSort.sortKey("网易云音乐", fake)))
        assertEquals("I", AppNameSort.sectionOf(AppNameSort.sortKey("IT之家", fake)))
        assertEquals("#", AppNameSort.sectionOf(""))
        assertEquals("#", AppNameSort.sectionOf("한국어"))
    }

    @Test
    fun 应用按数字英文中文混排并填好首字母() {
        val labels = listOf(
            "微信", "123云盘", "ChatGPT", "比亚迪", "网易云音乐",
            "Apple Music", "淘宝", "高德地图", "IT之家", "QQ",
            "小红书", "招商银行", "中国银行", "Avmini", "AI 拍一拍",
        )

        val sorted = AppNameSort.sortedWithSections(labels, fake) { it }

        assertEquals(
            listOf(
                "123云盘", "AI 拍一拍", "Apple Music", "Avmini", "比亚迪",
                "ChatGPT", "高德地图", "IT之家", "QQ", "淘宝",
                "网易云音乐", "微信", "小红书", "招商银行", "中国银行",
            ),
            sorted.map { it.first },
        )
        assertEquals(
            listOf("#", "A", "A", "A", "B", "C", "G", "I", "Q", "T", "W", "W", "X", "Z", "Z"),
            sorted.map { it.second },
        )
    }

    private companion object {
        val PINYIN = mapOf(
            '云' to "yun", '盘' to "pan",
            '拍' to "pai", '一' to "yi",
            '比' to "bi", '亚' to "ya", '迪' to "di",
            '高' to "gao", '德' to "de", '地' to "di", '图' to "tu",
            '淘' to "tao", '宝' to "bao",
            '微' to "wei", '信' to "xin",
            '网' to "wang", '易' to "yi", '音' to "yin", '乐' to "yue",
            '小' to "xiao", '红' to "hong", '书' to "shu",
            '招' to "zhao", '商' to "shang", '银' to "yin", '行' to "hang",
            '中' to "zhong", '国' to "guo", '之' to "zhi", '家' to "jia",
            '安' to "an", '全' to "quan", '卫' to "wei", '士' to "shi",
        )
    }
}
