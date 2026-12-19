package com.gregg.launchdeck.iconpack

import android.content.Context
import android.content.res.Resources
import android.provider.Settings
import java.io.File

/**
 * 系统桌面当前的图标方式（realme/OPPO）。
 *
 * 系统把图标方式记录在系统配置的扩展部分：图标风格编号为 5 表示“图标包模式”，
 * 图标由系统桌面选中的 APK 图标包提供；但主题变更标志的第 4 位为 1 时表示仍是默认主题，
 * 这时即使处于图标包模式，系统桌面也不使用图标包。这里的判断与系统桌面的做法相同。
 */
object SystemIconMode {

    /** 图标风格编号：5 表示图标包模式。 */
    private const val ICON_PACK_THEME = 5L

    /** 主题变更标志中表示“仍是默认主题”的那一位。 */
    private const val DEFAULT_THEME_FLAG = 16L
    private const val THEME_SETTING = "key_ux_icon_config"
    private const val SHAPE_SETTING = "com.oplus.icons.icon_config"
    private const val THEME_ICONS_FILE = "/data/theme/icons"

    /** 系统桌面当前使用的 APK 图标包包名；不使用图标包或无法读取时返回 null。 */
    fun iconPackInUse(): String? = runCatching {
        val configuration = Resources.getSystem().configuration
        val extra = configuration.javaClass.getMethod("getOplusExtraConfiguration").invoke(configuration) ?: return null
        val theme = (longField(extra, "mUxIconConfig") shr 4) and 0xF
        val defaultTheme = longField(extra, "mThemeChangedFlags") and DEFAULT_THEME_FLAG != 0L
        val name = extra.javaClass.getDeclaredField("mIconPackName").apply { isAccessible = true }.get(extra) as? String
        name?.takeIf { it.isNotEmpty() && theme == ICON_PACK_THEME && !defaultTheme }
    }.getOrNull()

    /**
     * 当前图标方式的标识：图标包、图标形状设置、图标风格设置和图标主题文件的修改时间。
     * 回到桌面时与上次的标识比较，不同说明系统桌面的图标已经变化。
     */
    fun describe(context: Context): String = listOf(
        iconPackInUse() ?: "",
        Settings.Secure.getString(context.contentResolver, SHAPE_SETTING) ?: "",
        Settings.System.getLong(context.contentResolver, THEME_SETTING, -1L),
        File(THEME_ICONS_FILE).lastModified(),
    ).joinToString("|")

    private fun longField(target: Any, name: String): Long =
        target.javaClass.getDeclaredField(name).apply { isAccessible = true }.getLong(target)
}
