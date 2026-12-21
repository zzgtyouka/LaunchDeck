package com.gregg.launchdeck.settings

import android.content.Context
import android.content.SharedPreferences
import com.gregg.launchdeck.iconpack.IconMask
import org.json.JSONArray
import org.json.JSONObject

/** 保存的一组窗口组合。slots 顺序为 [主窗口, 侧窗0, 侧窗1, 侧窗2]，空位为 null，值是组件名。 */
data class WorkspacePreset(val name: String, val slots: List<String?>)

/** 启动器的设置项，使用系统提供的偏好文件保存。 */
class AppSettings(context: Context) {

    private val prefs: SharedPreferences = context.getSharedPreferences("launchdeck_settings", Context.MODE_PRIVATE)

    /** 侧窗是否显示在左侧。 */
    var sidesOnLeft: Boolean
        get() = prefs.getBoolean("sides_on_left", false)
        set(value) = prefs.edit().putBoolean("sides_on_left", value).apply()

    /** 选中的图标包包名，空字符串表示不使用图标包。 */
    var iconPack: String
        get() = prefs.getString("icon_pack", "") ?: ""
        set(value) = prefs.edit().putString("icon_pack", value).apply()

    /** 桌面应用图标的边长（dp）。 */
    var iconSize: Float
        get() = prefs.getFloat("icon_size", DEFAULT_ICON_SIZE)
        set(value) = prefs.edit().putFloat("icon_size", value).apply()

    /** 图标的遮罩形状：null 表示跟随系统桌面。 */
    var iconShape: IconMask?
        get() = IconMask.fromKey(prefs.getString("icon_shape", null))
        set(value) = prefs.edit().putString("icon_shape", value?.key).apply()

    /** 是否已完成首次启动的引导。 */
    var onboardingDone: Boolean
        get() = prefs.getBoolean("onboarding_done", false)
        set(value) = prefs.edit().putBoolean("onboarding_done", value).apply()

    /** 侧窗栏宽度占可用宽度的比例。 */
    var sideRatio: Float
        get() = prefs.getFloat("side_ratio", DEFAULT_SIDE_RATIO)
        set(value) = prefs.edit().putFloat("side_ratio", value).apply()

    /** 侧窗栏是否收起。 */
    var sidesCollapsed: Boolean
        get() = prefs.getBoolean("sides_collapsed", false)
        set(value) = prefs.edit().putBoolean("sides_collapsed", value).apply()

    /** 固定在任务栏的应用（组件名），按固定先后排列。 */
    var pinnedApps: List<String>
        get() = prefs.getString("pinned_apps", null)?.let { text ->
            runCatching {
                val array = JSONArray(text)
                (0 until array.length()).map { array.getString(it) }
            }.getOrNull()
        } ?: emptyList()
        set(value) = prefs.edit().putString("pinned_apps", JSONArray(value).toString()).apply()

    /** 保存的窗口组合。 */
    var workspaces: List<WorkspacePreset>
        get() = prefs.getString("workspaces", null)?.let { text ->
            runCatching {
                val array = JSONArray(text)
                (0 until array.length()).map { i ->
                    val obj = array.getJSONObject(i)
                    val slots = obj.getJSONArray("slots")
                    WorkspacePreset(
                        obj.getString("name"),
                        (0 until slots.length()).map { if (slots.isNull(it)) null else slots.getString(it) },
                    )
                }
            }.getOrNull()
        } ?: emptyList()
        set(value) {
            val array = JSONArray()
            value.forEach { preset ->
                array.put(JSONObject().put("name", preset.name).put("slots", JSONArray(preset.slots)))
            }
            prefs.edit().putString("workspaces", array.toString()).apply()
        }

    /** 最近一次的窗口组合（组件名，空位为 null），供进程重启后恢复；null 表示没有记录。 */
    var lastWorkspace: List<String?>?
        get() = prefs.getString("last_workspace", null)?.let { text ->
            runCatching {
                val array = JSONArray(text)
                (0 until array.length()).map { if (array.isNull(it)) null else array.getString(it) }
            }.getOrNull()
        }
        set(value) {
            if (value == null) prefs.edit().remove("last_workspace").apply()
            else prefs.edit().putString("last_workspace", JSONArray(value).toString()).apply()
        }

    companion object {
        /** 桌面图标默认的边长（dp），与加入这项设置之前桌面上的实际大小相同。 */
        const val DEFAULT_ICON_SIZE = 48f

        /** 侧窗栏默认宽度比例。 */
        const val DEFAULT_SIDE_RATIO = 0.24f

        /** 侧窗栏比例的可调范围。 */
        val SIDE_RATIO_RANGE = 0.16f..0.36f

        /** 偏好文件名，供设置页的列表监听使用。 */
        const val FILE_NAME = "launchdeck_settings"
    }
}
