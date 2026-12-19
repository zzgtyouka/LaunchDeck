package com.gregg.launchdeck.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AlphabetIndexTest {

    @Test
    fun 每个字母只保留第一个应用的索引() {
        val sections = listOf("#", "A", "A", "B", "W", "W", "Z")

        assertEquals(
            listOf("#" to 0, "A" to 1, "B" to 3, "W" to 4, "Z" to 6),
            AlphabetIndex.starts(sections),
        )
    }

    @Test
    fun 没有应用时返回空列表() {
        assertEquals(emptyList<Pair<String, Int>>(), AlphabetIndex.starts(emptyList()))
    }

    @Test
    fun 只有一个应用时只返回一个字母() {
        assertEquals(listOf("B" to 0), AlphabetIndex.starts(listOf("B")))
    }

    @Test
    fun 字母条纵坐标按比例换算成字母() {
        val starts = AlphabetIndex.starts(listOf("#", "A", "B", "W"))

        assertEquals("#", AlphabetIndex.letterAt(starts, 400, 0f))
        assertEquals("#", AlphabetIndex.letterAt(starts, 400, 99f))
        assertEquals("A", AlphabetIndex.letterAt(starts, 400, 100f))
        assertEquals("B", AlphabetIndex.letterAt(starts, 400, 299f))
        assertEquals("W", AlphabetIndex.letterAt(starts, 400, 300f))
        // 越界时取最上或最下的字母。
        assertEquals("#", AlphabetIndex.letterAt(starts, 400, -50f))
        assertEquals("W", AlphabetIndex.letterAt(starts, 400, 500f))
        // 字母条尚未布局时无法换算。
        assertNull(AlphabetIndex.letterAt(starts, 0, 100f))
        assertNull(AlphabetIndex.letterAt(emptyList(), 400, 100f))
    }
}