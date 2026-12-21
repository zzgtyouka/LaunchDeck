package com.gregg.launchdeck.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.gregg.launchdeck.apps.AppEntry
import com.gregg.launchdeck.apps.AppNameSort
import com.gregg.launchdeck.iconpack.IconMask

/** 搜索应用的全屏浮层：支持名称、全拼和拼音首字母（如 wx 匹配微信）。 */
@Composable
fun SearchOverlay(
    apps: List<AppEntry>,
    iconPack: String,
    iconMask: IconMask?,
    onOpen: (AppEntry) -> Unit,
    onDismiss: () -> Unit,
) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        var query by remember { mutableStateOf("") }
        val focusRequester = remember { FocusRequester() }
        LaunchedEffect(Unit) { focusRequester.requestFocus() }
        val results = remember(apps, query) {
            if (query.isBlank()) emptyList()
            else apps.filter { AppNameSort.matches(query, it.key, it.initials, it.label) }.take(60)
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xF2101014))
                .systemBarsPadding(),
        ) {
            Column(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 12.dp)) {
                TextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text("搜索应用：名称 / 拼音 / 首字母", color = Color(0xFF7A7A86)) },
                    singleLine = true,
                    colors = TextFieldDefaults.colors(
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White,
                        focusedContainerColor = Color(0xFF26262E),
                        unfocusedContainerColor = Color(0xFF26262E),
                        focusedIndicatorColor = Color.Transparent,
                        unfocusedIndicatorColor = Color.Transparent,
                        cursorColor = Color.White,
                    ),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth().focusRequester(focusRequester),
                )
                LazyColumn(Modifier.fillMaxSize().padding(top = 8.dp)) {
                    items(results, key = { it.component.flattenToString() }) { app ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable {
                                    onDismiss()
                                    onOpen(app)
                                }
                                .padding(horizontal = 8.dp, vertical = 8.dp),
                        ) {
                            AppIcon(component = app.component, iconPack = iconPack, iconMask = iconMask, modifier = Modifier.size(40.dp))
                            Text(
                                text = app.label,
                                color = Color.White,
                                style = MaterialTheme.typography.bodyLarge,
                                modifier = Modifier.padding(start = 12.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}