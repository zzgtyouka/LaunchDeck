package com.gregg.launchdeck.iconpack

/**
 * appfilter.xml 的解析结果。
 *
 * [drawables] 的键是“包名/启动页面完整类名”，值是图标包内 drawable 资源的名字。
 * [packageDrawables] 的键是包名，值是图标包里这个应用的第一个条目对应的资源名，
 * 供系统桌面那种“组件对不上时按应用回退”的匹配方式使用。
 * [parseFailed] 为 true 表示整个文件不是合法 XML，此时其余字段均为空；
 * 单个坏条目只会被跳过，不影响其他条目，也不会置位该标记。
 */
data class AppFilter(
    val drawables: Map<String, String> = emptyMap(),
    val packageDrawables: Map<String, String> = emptyMap(),
    val iconBacks: List<String> = emptyList(),
    val iconMask: String? = null,
    val iconUpon: String? = null,
    val scale: Float = 1f,
    val parseFailed: Boolean = false,
) {

    companion object {

        /** 整个文件无法解析时返回的空结果。 */
        val FAILED = AppFilter(parseFailed = true)
    }

    /**
     * 查找组件对应的专属图标资源名；没有匹配时返回 null。
     * [strict] 为 true 时按系统桌面使用图标包的做法匹配：先按完整组件名找，
     * 对不上时改用图标包里这个应用的第一个条目。
     */
    fun drawableFor(packageName: String, className: String, strict: Boolean = false): String? {
        val fullClass = if (className.startsWith('.')) packageName + className else className
        drawables["$packageName/$fullClass"]?.let { return it }
        if (strict) return packageDrawables[packageName]

        // 应用升级后启动页面类名常会变化，图标包里的条目还是旧类名。
        // 回退规则一：同包里类名（不含包路径）相同的条目只有一个图标时使用它。
        // 回退规则二：这个包在图标包里只有一种图标时使用它，视为同一个应用换了启动页面。
        // 同一个包在图标包里对应多个不同图标时不做猜测，继续回退原图标。
        val prefix = "$packageName/"
        val simpleName = fullClass.substringAfterLast('.')
        var singleDrawable: String? = null
        var singleDiffers = false
        var simpleDrawable: String? = null
        var simpleDiffers = false
        for ((key, drawable) in drawables) {
            if (!key.startsWith(prefix)) continue
            if (singleDrawable == null) {
                singleDrawable = drawable
            } else if (singleDrawable != drawable) {
                singleDiffers = true
            }
            if (key.substringAfterLast('/').substringAfterLast('.') == simpleName) {
                if (simpleDrawable == null) {
                    simpleDrawable = drawable
                } else if (simpleDrawable != drawable) {
                    simpleDiffers = true
                }
            }
        }
        if (simpleDrawable != null && !simpleDiffers) return simpleDrawable
        return if (!singleDiffers) singleDrawable else null
    }
}
