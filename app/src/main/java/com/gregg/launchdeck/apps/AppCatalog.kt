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
    /** 字母索引首字母：A~Z，或 "#"（数字开头或无法归入字母）。 */
    val section: String = "#",
)

/** 读取有启动入口的应用列表。 */
object AppCatalog {

    /** 返回所有有启动入口的应用，按拼音混排（数字、英文、中文），并填好字母索引。 */
    fun load(context: Context): List<AppEntry> {
        val launcherApps = context.getSystemService(Context.LAUNCHER_APPS_SERVICE) as? LauncherApps
            ?: return emptyList()
        val user: UserHandle = Process.myUserHandle()
        val entries = launcherApps.getActivityList(null, user)
            .filter { it.componentName.packageName != context.packageName }
            .map { AppEntry(it.componentName.packageName, it.componentName, it.label.toString()) }
        return AppNameSort.sortedWithSections(entries) { it.label }
            .map { (entry, section) -> entry.copy(section = section) }
    }
}
