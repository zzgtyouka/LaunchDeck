package com.gregg.launchdeck.iconpack

import org.w3c.dom.Element
import java.io.StringReader
import javax.xml.parsers.DocumentBuilderFactory

/**
 * 解析图标包的通用 appfilter.xml（Nova/ADW 兼容格式）。
 *
 * 只使用 Java 自带的 XML 解析器，不依赖 Android 框架，便于单元测试。
 * 解析尽量宽容：标签和属性名不区分大小写，允许注释和多余空白；
 * 格式不对的单个条目会被跳过，只有整个文件不是合法 XML 时才报告解析失败。
 */
object AppFilterParser {

    /** 形如 ComponentInfo{包名/类名}，前后空白可有可无。 */
    private val COMPONENT = Regex(
        """(?i)^\s*ComponentInfo\s*\{\s*([^/{}\s]+)\s*/\s*([^{}\s]+?)\s*\}\s*$"""
    )

    /**
     * 解析 appfilter.xml 的文本内容。
     * 文本不是合法 XML 时返回 [AppFilter.FAILED]，不抛异常。
     */
    fun parse(text: String): AppFilter {
        val root = try {
            parseDocument(text)
        } catch (e: Exception) {
            return AppFilter.FAILED
        }

        val drawables = LinkedHashMap<String, String>()
        val packageDrawables = LinkedHashMap<String, String>()
        val iconBacks = ArrayList<String>()
        var iconMask: String? = null
        var iconUpon: String? = null
        var scale = 1f

        val nodes = root.childNodes
        for (index in 0 until nodes.length) {
            val element = nodes.item(index) as? Element ?: continue
            when (element.tagName.lowercase()) {
                "item" -> {
                    val match = COMPONENT.matchEntire(element.attr("component") ?: "") ?: continue
                    val drawable = element.attr("drawable") ?: continue
                    val packageName = match.groupValues[1]
                    // 类名写成“.MainActivity”时补全包名，否则永远对不上系统给出的完整类名。
                    val rawClass = match.groupValues[2]
                    val className = if (rawClass.startsWith('.')) packageName + rawClass else rawClass
                    drawables["$packageName/$className"] = drawable
                    // 每个应用只记录第一个条目，与系统桌面的做法一致。
                    packageDrawables.putIfAbsent(packageName, drawable)
                }
                "iconback" -> {
                    // 背景图的属性名是 img、img1、img2……按属性顺序收集。
                    for (index in 0 until element.attributes.length) {
                        val attribute = element.attributes.item(index)
                        if (attribute.nodeName.startsWith("img", ignoreCase = true) && !attribute.nodeValue.isNullOrBlank()) {
                            iconBacks += attribute.nodeValue.trim()
                        }
                    }
                }
                // 只认标准的 img 属性。CraftEcho 会把反向的挖空图写成 img1，不能当裁切蒙版用。
                "iconmask" -> element.attr("img")?.let { iconMask = it }
                "iconupon" -> element.attr("img")?.let { iconUpon = it }
                "scale" -> element.attr("factor")?.toFloatOrNull()?.let { scale = it }
            }
        }
        return AppFilter(drawables, packageDrawables, iconBacks, iconMask, iconUpon, scale)
    }

    /** 读取属性值，属性名不区分大小写；缺失或为空时返回 null。 */
    private fun Element.attr(name: String): String? {
        var node = attributes.getNamedItem(name)
        if (node == null) {
            for (index in 0 until attributes.length) {
                val candidate = attributes.item(index)
                if (candidate.nodeName.equals(name, ignoreCase = true)) {
                    node = candidate
                    break
                }
            }
        }
        return node?.nodeValue?.trim()?.takeIf { it.isNotEmpty() }
    }

    private fun parseDocument(text: String): Element {
        val factory = DocumentBuilderFactory.newInstance()
        // 图标包来自其他应用，禁止文档类型声明，避免实体展开带来的风险；
        // 个别实现不支持这些开关时忽略即可。
        // 第一项禁止文档类型声明，后两项关闭外部实体。
        for ((feature, enabled) in listOf(
            "http://apache.org/xml/features/disallow-doctype-decl" to true,
            "http://xml.org/sax/features/external-general-entities" to false,
            "http://xml.org/sax/features/external-parameter-entities" to false,
        )) {
            try {
                factory.setFeature(feature, enabled)
            } catch (e: Throwable) {
                // 忽略不支持的开关。
            }
        }
        return factory.newDocumentBuilder().parse(org.xml.sax.InputSource(StringReader(text))).documentElement
    }
}