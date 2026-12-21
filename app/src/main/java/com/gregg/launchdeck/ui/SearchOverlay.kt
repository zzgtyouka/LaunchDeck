package com.gregg.launchdeck.ui

import android.graphics.PixelFormat
import android.provider.Settings
import android.view.Gravity
import android.view.KeyEvent
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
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
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.findViewTreeLifecycleOwner
import androidx.lifecycle.findViewTreeViewModelStoreOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.findViewTreeSavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.gregg.launchdeck.apps.AppEntry
import com.gregg.launchdeck.apps.AppNameSort
import com.gregg.launchdeck.iconpack.IconMask

/**
 * 搜索应用的全屏浮层：支持名称、全拼和拼音首字母（如 wx 匹配微信）。
 * 主窗应用是盖在桌面窗口之上的独立任务，桌面的子窗口（普通对话框）会被它挡住，
 * 所以搜索页用系统悬浮窗显示，层级高于应用窗口；悬浮窗权限由 shell 服务授予。
 * 与任务栏菜单不同，这里需要键盘输入，悬浮窗必须可聚焦（不加 FLAG_NOT_FOCUSABLE）。
 * 权限未就绪（Shizuku 未连接）时退回普通对话框：此时应用全屏打开，不存在遮挡。
 */
@Composable
fun SearchOverlay(
    apps: List<AppEntry>,
    iconPack: String,
    iconMask: IconMask?,
    onOpen: (AppEntry) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    if (!Settings.canDrawOverlays(context)) {
        Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            SearchContent(apps, iconPack, iconMask, onOpen, onDismiss)
        }
        return
    }
    val view = LocalView.current
    val content: @Composable () -> Unit = { SearchContent(apps, iconPack, iconMask, onOpen, onDismiss) }
    val currentContent by rememberUpdatedState(content)
    val currentDismiss by rememberUpdatedState(onDismiss)
    DisposableEffect(Unit) {
        val composeView = ComposeView(context).apply {
            setContent {
                MaterialTheme(colorScheme = darkColorScheme()) { currentContent() }
            }
        }
        // 悬浮窗不走 Activity 的返回键分发，返回键在这里拦截后收起搜索页。
        val container = object : FrameLayout(context) {
            override fun dispatchKeyEvent(event: KeyEvent): Boolean {
                if (event.keyCode == KeyEvent.KEYCODE_BACK) {
                    if (event.action == KeyEvent.ACTION_UP) currentDismiss()
                    return true
                }
                return super.dispatchKeyEvent(event)
            }
        }
        // 悬浮窗是独立的视图树，Compose 需要的生命周期等所有者必须挂在它的根视图上。
        container.setViewTreeLifecycleOwner(view.findViewTreeLifecycleOwner())
        container.setViewTreeViewModelStoreOwner(view.findViewTreeViewModelStoreOwner())
        container.setViewTreeSavedStateRegistryOwner(view.findViewTreeSavedStateRegistryOwner())
        container.addView(
            composeView,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT),
        )
        val params = WindowManager.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
        }
        val manager = context.getSystemService(WindowManager::class.java)
        manager.addView(container, params)
        onDispose { manager.removeView(container) }
    }
}

@Composable
private fun SearchContent(
    apps: List<AppEntry>,
    iconPack: String,
    iconMask: IconMask?,
    onOpen: (AppEntry) -> Unit,
    onDismiss: () -> Unit,
) {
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
