package com.gregg.launchdeck.ui

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.gregg.launchdeck.apps.AppEntry
import com.gregg.launchdeck.settings.AppSettings
import com.gregg.launchdeck.settings.WorkspacePreset
import com.gregg.launchdeck.window.LauncherWindows

/** 窗口组合的管理浮层：保存当前主窗与侧窗的组合，一键整组恢复。 */
@Composable
fun WorkspaceDialog(apps: List<AppEntry>, settings: AppSettings, onDismiss: () -> Unit) {
    val context = LocalContext.current
    var presets by remember { mutableStateOf(settings.workspaces) }
    var name by remember { mutableStateOf("") }
    val byComponent = remember(apps) { apps.associateBy { it.component.flattenToString() } }
    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(Color(0xFF26262E))
                .padding(16.dp)
                .verticalScroll(rememberScrollState()),
        ) {
            Text("窗口组合", style = MaterialTheme.typography.titleLarge, color = Color.White)
            Text(
                text = "把主窗口和侧窗里的应用保存成一组，之后一键整组打开。",
                style = MaterialTheme.typography.bodySmall,
                color = Color(0xFF9E9EA8),
                modifier = Modifier.padding(top = 4.dp, bottom = 8.dp),
            )
            if (presets.isEmpty()) {
                Text(
                    text = "还没有保存的组合。先打开几个应用，再在下方保存。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color(0xFF9E9EA8),
                    modifier = Modifier.padding(vertical = 8.dp),
                )
            }
            presets.forEach { preset ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(preset.name, style = MaterialTheme.typography.bodyLarge, color = Color.White)
                        Text(
                            text = preset.slots.mapNotNull { it?.let(byComponent::get)?.label }.joinToString(" · ").ifEmpty { "应用已卸载" },
                            style = MaterialTheme.typography.bodySmall,
                            color = Color(0xFF9E9EA8),
                        )
                    }
                    TextButton(onClick = {
                        LauncherWindows.applyWorkspace(preset.slots.map { it?.let(byComponent::get) })
                        onDismiss()
                    }) { Text("应用") }
                    TextButton(onClick = {
                        presets = presets - preset
                        settings.workspaces = presets
                    }) { Text("删除", color = Color(0xFFEF9A9A)) }
                }
            }
            HorizontalDivider(color = Color(0x33FFFFFF), modifier = Modifier.padding(vertical = 8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextField(
                    value = name,
                    onValueChange = { name = it },
                    placeholder = { Text("组合名称", color = Color(0xFF7A7A86)) },
                    singleLine = true,
                    colors = TextFieldDefaults.colors(
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White,
                        focusedContainerColor = Color(0xFF1B1B22),
                        unfocusedContainerColor = Color(0xFF1B1B22),
                        focusedIndicatorColor = Color.Transparent,
                        unfocusedIndicatorColor = Color.Transparent,
                        cursorColor = Color.White,
                    ),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = {
                    val state = LauncherWindows.state.value
                    val slots = listOf(state.main?.component?.flattenToString()) + state.sides.map { it?.component?.flattenToString() }
                    if (slots.all { it == null }) {
                        Toast.makeText(context, "当前没有打开的窗口", Toast.LENGTH_SHORT).show()
                    } else {
                        val preset = WorkspacePreset(name.trim().ifEmpty { "组合 ${presets.size + 1}" }, slots)
                        presets = presets + preset
                        settings.workspaces = presets
                        name = ""
                    }
                }) { Text("保存当前") }
            }
        }
    }
}