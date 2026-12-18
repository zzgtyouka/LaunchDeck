package com.gregg.launchdeck.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/** 使用窗口功能需要的三个前提。 */
data class Prerequisites(
    /** 本启动器已经是系统默认桌面。 */
    val isDefaultHome: Boolean = false,
    /** 系统的自由窗口开关已开启。 */
    val freeformEnabled: Boolean = false,
    /** Shizuku 正在运行，并且已经授权。 */
    val shizukuReady: Boolean = false,
) {
    val allSatisfied: Boolean get() = isDefaultHome && freeformEnabled && shizukuReady
}

/** 首次启动时的引导：逐项检查三个前提，缺哪一项就给出对应的处理按钮。 */
@Composable
fun OnboardingDialog(
    prerequisites: Prerequisites,
    onOpenHomeSettings: () -> Unit,
    onEnableFreeform: () -> Unit,
    onOpenShizuku: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("欢迎使用 LaunchDeck") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    "窗口功能需要下面三项条件。缺少的项可以点右侧按钮处理，处理完成后会自动更新状态。",
                    style = MaterialTheme.typography.bodyMedium,
                )
                PrerequisiteRow(
                    done = prerequisites.isDefaultHome,
                    text = "将 LaunchDeck 设为默认桌面",
                    action = "去设置",
                    onAction = onOpenHomeSettings,
                )
                PrerequisiteRow(
                    done = prerequisites.freeformEnabled,
                    text = "开启系统的自由窗口功能",
                    action = "开启",
                    onAction = onEnableFreeform,
                )
                PrerequisiteRow(
                    done = prerequisites.shizukuReady,
                    text = "启动 Shizuku 并授权",
                    action = "打开 Shizuku",
                    onAction = onOpenShizuku,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(if (prerequisites.allSatisfied) "完成" else "本次先进入桌面") }
        },
    )
}

@Composable
private fun PrerequisiteRow(done: Boolean, text: String, action: String, onAction: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = if (done) "✓" else "○",
            color = if (done) Color(0xFF66BB6A) else Color(0xFFFFB74D),
            modifier = Modifier.width(24.dp),
        )
        Text(
            text = text,
            color = Color.White,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(8.dp))
        Button(onClick = onAction, enabled = !done) { Text(action) }
    }
}