package com.gregg.launchdeck.settings

import android.content.Context
import android.content.SharedPreferences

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

    /** 是否已完成首次启动的引导。 */
    var onboardingDone: Boolean
        get() = prefs.getBoolean("onboarding_done", false)
        set(value) = prefs.edit().putBoolean("onboarding_done", value).apply()

    companion object {
        /** 偏好文件名，供设置页的列表监听使用。 */
        const val FILE_NAME = "launchdeck_settings"
    }
}
