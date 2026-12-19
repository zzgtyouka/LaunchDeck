package com.gregg.launchdeck.iconpack

import android.content.ComponentName
import android.graphics.BitmapFactory
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.util.Log
import android.util.Xml
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import java.io.File
import java.util.zip.ZipFile

/**
 * 主题商店的图标主题（realme/OPPO）。
 *
 * 主题商店的主题库里同一个应用会有多套图标，不能到主题库里按应用名去找。
 * 系统用两份记录标明当前应用的是哪一个：资源记录（按图标、字体、壁纸等登记当前使用的主题编号）
 * 和主题配置（登记解包后当前生效的图标文件及其来源主题）。两处登记的主题编号一致时，
 * 才读取解包好的 /data/theme/icons：一个压缩包，allApps.xml 记录“应用包名 → 图片文件名”，
 * 图片放在 res/drawable-<密度>/ 下。
 * 系统桌面优先使用这里的图标，主题没有收录的应用再用 APK 图标包，最后用应用原图标。
 *
 * 所有方法都会读取文件，必须在后台线程调用。
 */
class ThemeIcons {

    /** 已读取的主题；[Theme.stamp] 是图标压缩包的修改时间，重新应用主题后这个文件会被改写。 */
    private var cached: Theme? = null

    /** 每个包最近一次查询的结果；值为 null 表示主题没有收录这个应用。 */
    private val icons = HashMap<String, Drawable?>()

    /** 最近一次尝试读取时的图标压缩包修改时间；相同则不再重复读取。 */
    private var attemptedStamp = -1L

    /**
     * 返回主题给应用入口准备的图标；没有生效的主题、主题未收录或读取失败时返回 null。
     *
     * 主题按应用包名提供图标。电话应用包里“拨号”和“电话本”是两个入口，系统桌面只把主题图标
     * 用于电话本，拨号另用系统为它准备的图标，所以拨号入口不使用主题图标。
     */
    @Synchronized
    fun loadIcon(component: ComponentName): Drawable? {
        if (component.className.contains("Dialtacts")) return null
        val packageName = component.packageName
        val theme = currentTheme() ?: return null
        icons[packageName]?.let { return it }
        if (icons.containsKey(packageName)) return null
        val icon = runCatching { theme.loadIcon(packageName) }.getOrNull()
        icons[packageName] = icon
        return icon
    }

    /** 取当前已应用的图标主题；图标压缩包被改写过（例如更换了主题）时重新读取。 */
    private fun currentTheme(): Theme? {
        val stamp = File(ICONS_FILE).lastModified()
        cached?.takeIf { it.stamp == stamp }?.let { return it }
        if (attemptedStamp == stamp) return null
        attemptedStamp = stamp
        // 没有主题系统的设备上没有这些文件，直接使用应用原图标。
        if (stamp == 0L || !File(CONFIG_FILE).isFile) return null
        cached?.close()
        cached = null
        icons.clear()
        val theme = runCatching {
            currentIconFile()?.let {
                Log.i(TAG, "使用主题图标文件：${it.path}")
                Theme(it, stamp)
            }
        }.onFailure { Log.w(TAG, "读取主题图标失败", it) }.getOrNull()
        if (theme == null) Log.i(TAG, "当前没有可用的主题图标")
        cached = theme
        return theme
    }

    /**
     * 系统解包好的、当前生效的图标主题文件。
     * 主题配置中的来源主题必须与资源记录中登记的图标主题相同，否则说明主题正在切换，不使用。
     */
    private fun currentIconFile(): File? {
        val configFile = File(CONFIG_FILE)
        val items = JSONObject(configFile.readText()).optJSONArray("icons") ?: return null
        val item = (0 until items.length()).map(items::getJSONObject).firstOrNull { it.optString("name") == "icons" } ?: return null
        val applied = appliedIconTheme()
        if (item.optString("fromPkg") != applied) {
            Log.i(TAG, "主题配置与资源记录不一致，图标来自 ${item.optString("fromPkg")}，登记的是 $applied")
            return null
        }
        return File(configFile.parentFile, item.optString("filePath").ifEmpty { "icons" }).takeIf { it.isFile }
    }

    /** 系统资源记录中登记的、当前应用于图标的主题编号。 */
    private fun appliedIconTheme(): String? {
        val modules = JSONObject(File(RECORD_FILE).readText()).optJSONArray("modules") ?: return null
        val module = (0 until modules.length()).map(modules::getJSONObject).firstOrNull { it.optString("moduleType") == "icon" } ?: return null
        return module.optJSONObject("currentResource")?.optString("resourceId")?.takeIf { it.isNotEmpty() }
    }

    /** 一次读取到的主题：压缩包和“包名 → 图片文件名”的对应关系。 */
    private class Theme(file: File, val stamp: Long) {

        private val zip = ZipFile(file)
        private val names = HashMap<String, String>()

        init {
            val parser = Xml.newPullParser()
            val entry = zip.getEntry("allApps.xml") ?: throw IllegalStateException("主题里没有 allApps.xml")
            zip.getInputStream(entry).use { stream ->
                parser.setInput(stream, "UTF-8")
                while (parser.next() != XmlPullParser.END_DOCUMENT) {
                    if (parser.eventType != XmlPullParser.START_TAG || parser.name != "icon") continue
                    val name = parser.getAttributeValue(null, "name") ?: continue
                    val packageName = parser.getAttributeValue(null, "package") ?: continue
                    // 同一个应用可能列出多张图，以第一张为准。
                    names.putIfAbsent(packageName, name)
                }
            }
        }

        fun loadIcon(packageName: String): Drawable? {
            val name = names[packageName] ?: return null
            // 同一张图可能有多种密度的版本，取密度最高的一个。
            val entry = DENSITIES.firstNotNullOfOrNull { zip.getEntry("res/drawable-$it/$name") }
                ?: zip.getEntry("res/drawable/$name")
                ?: return null
            val bitmap = zip.getInputStream(entry).use { BitmapFactory.decodeStream(it) } ?: return null
            // 不传入资源对象，避免位图按屏幕密度再次放大。
            return BitmapDrawable(null, bitmap)
        }

        fun close() = zip.close()
    }

    companion object {
        private const val TAG = "LaunchDeckTheme"
        private const val CONFIG_FILE = "/data/theme/config"
        private const val RECORD_FILE = "/data/theme/applying/resRecord/resRecordConfig"
        private const val ICONS_FILE = "/data/theme/icons"
        private val DENSITIES = listOf("xxxhdpi", "xxhdpi", "xhdpi", "hdpi", "mdpi")
    }
}
