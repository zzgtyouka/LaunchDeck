package com.gregg.launchdeck.apps

import android.icu.text.Transliterator
import java.util.Locale

/**
 * 应用名称的排序与字母索引。
 *
 * 排序键的生成规则：
 * 1. 汉字转成无声调的小写拼音（使用系统自带的 ICU，不引入第三方依赖）；
 * 2. 其余字符转成小写；
 * 3. 去掉空格、标点等非字母数字字符，数字保留。
 *
 * 因此数字开头的名称排在最前（ASCII 数字小于字母），英文和中文按拼音混排。
 * 多音字按 ICU 的常用读音处理，例如"重庆"可能读成 zhong 而不是 chong。
 */
object AppNameSort {

    /** 把汉字转成拉丁字母的转换器；测试时可注入替身，避免依赖 Android 运行时。 */
    fun interface HanToLatin {
        /** 返回汉字转成拼音后的文本，其余字符原样保留。 */
        fun toLatin(text: String): String
    }

    /** 系统自带的 ICU 转换器，创建开销较大，全局只创建一次。 */
    private val transliterator: Transliterator by lazy {
        Transliterator.getInstance("Han-Latin; Latin-ASCII")
    }

    /** 生产环境使用的转换器：汉字转拼音并去掉声调。 */
    val icu: HanToLatin = HanToLatin { text ->
        synchronized(transliterator) {
            transliterator.transliterate(text)
        }
    }

    /** 生成排序键：汉字转小写拼音，去掉空格和标点，数字保留。 */
    fun sortKey(label: String, toLatin: HanToLatin = icu): String = keys(label, toLatin).first

    /**
     * 排序键和拼音首字母缩写。例如“微信”→ ("weixin", "wx")，“QQ音乐”→ ("qqyinyue", "qyy")。
     * 首字母取转换结果里每个词（空格分隔）的第一个字母或数字，供搜索按缩写匹配。
     */
    fun keys(label: String, toLatin: HanToLatin = icu): Pair<String, String> {
        val latin = toLatin.toLatin(label).lowercase(Locale.ROOT)
        val key = StringBuilder(latin.length)
        val initials = StringBuilder()
        var atWordStart = true
        for (ch in latin) {
            if (ch.isLetterOrDigit()) {
                key.append(ch)
                if (atWordStart) {
                    initials.append(ch)
                    atWordStart = false
                }
            } else {
                atWordStart = true
            }
        }
        return key.toString() to initials.toString()
    }

    /** 搜索词是否命中：全拼包含、首字母缩写开头，或原名包含（忽略大小写）。 */
    fun matches(query: String, key: String, initials: String, label: String): Boolean {
        val q = query.lowercase(Locale.ROOT).filter { it.isLetterOrDigit() }
        if (q.isEmpty()) return false
        return key.contains(q) || initials.startsWith(q) || label.contains(query.trim(), ignoreCase = true)
    }

    /** 由排序键的首字符得出字母索引：A~Z；数字开头或无法归入字母时返回 "#"。 */
    fun sectionOf(sortKey: String): String {
        val first = sortKey.firstOrNull() ?: return "#"
        return if (first in 'a'..'z') first.uppercaseChar().toString() else "#"
    }

    /**
     * 按排序键排列条目，并为每个条目算出字母索引。
     *
     * 不依赖 [AppEntry]，方便在不启动 Android 运行时的单元测试中验证排序规则。
     */
    fun <T> sortedWithSections(
        items: List<T>,
        toLatin: HanToLatin = icu,
        label: (T) -> String,
    ): List<Pair<T, String>> =
        sortedWithKeys(items, toLatin, label).map { it.item to it.section }

    /** 排序并附带搜索用的键：条目、字母索引、全拼键、首字母缩写。 */
    fun <T> sortedWithKeys(
        items: List<T>,
        toLatin: HanToLatin = icu,
        label: (T) -> String,
    ): List<SortedEntry<T>> =
        items
            .map { item ->
                val (key, initials) = keys(label(item), toLatin)
                SortedEntry(item, sectionOf(key), key, initials)
            }
            .sortedBy { it.key }

    data class SortedEntry<T>(val item: T, val section: String, val key: String, val initials: String)
}
