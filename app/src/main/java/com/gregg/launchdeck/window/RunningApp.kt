package com.gregg.launchdeck.window

import android.content.ComponentName

/**
 * 正在某个窗口位置上运行的应用。
 * taskId 为系统任务编号，还没识别出来时为 -1；stale 表示画面已失效，等待用户点击重新打开。
 */
data class RunningApp(
    val packageName: String,
    val component: ComponentName,
    val label: String,
    var taskId: Int = -1,
    var stale: Boolean = false,
)