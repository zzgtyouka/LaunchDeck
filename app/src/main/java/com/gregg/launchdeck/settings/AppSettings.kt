package com.gregg.launchdeck.settings

import android.content.Context
import android.content.SharedPreferences
import com.gregg.launchdeck.iconpack.IconMask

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

    companion object {
        /** 桌面图标默认的边长（dp），与加入这项设置之前桌面上的实际大小相同。 */
        const val DEFAULT_ICON_SIZE = 48f

        /** 偏好文件名，供设置页的列表监听使用。 */
        const val FILE_NAME = "launchdeck_settings"
    }
}
