package com.gregg.launchdeck.apps

import android.content.ComponentName
import android.content.Context
import android.content.pm.LauncherApps
import android.os.Process
import android.os.UserHandle

/** 桌面上的一个应用。 */
data class AppEntry(
    val packageName: String,
    val component: ComponentName,
    val label: String,
)

/** 读取有启动入口的应用列表。 */
object AppCatalog {

    /** 返回所有有启动入口的应用，按名称排序，不包含启动器自己。 */
    fun load(context: Context): List<AppEntry> {
        val launcherApps = context.getSystemService(Context.LAUNCHER_APPS_SERVICE) as? LauncherApps
            ?: return emptyList()
        val user: UserHandle = Process.myUserHandle()
        return launcherApps.getActivityList(null, user)
            .filter { it.componentName.packageName != context.packageName }
            .map { AppEntry(it.componentName.packageName, it.componentName, it.label.toString()) }
            .sortedBy { it.label.lowercase() }
    }
}