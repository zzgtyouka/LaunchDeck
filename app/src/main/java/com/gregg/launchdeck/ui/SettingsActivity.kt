package com.gregg.launchdeck.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.gregg.launchdeck.iconpack.IconPackInfo
import com.gregg.launchdeck.settings.AppSettings

/** 设置页背景色，与主界面的深色面板保持一致。 */
private val SettingsBackground = Color(0xFF1B1B22)

/** 设置页：侧窗位置和图标包。 */
class SettingsActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 设置页是深色背景，状态栏和导航栏图标要改用浅色。
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        val settings = AppSettings(this)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                SettingsScreen(settings)
            }
        }
        // 设置页的滚动同样请求高刷新率；界面内容在窗口挂到界面之后才创建，所以稍后再逐个设置。
        window.decorView.post { window.decorView.requestHighFrameRate() }
    }
}

@Composable
private fun SettingsScreen(settings: AppSettings) {
    val context = LocalContext.current
    var sidesOnLeft by remember { mutableStateOf(settings.sidesOnLeft) }
    var iconPack by remember { mutableStateOf(settings.iconPack) }
    var packs by remember { mutableStateOf<List<IconPackInfo>>(emptyList()) }
    LaunchedEffect(Unit) { packs = AppIcons.listIconPacks(context) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(SettingsBackground)
            .systemBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
    ) {
        Text("侧窗位置", style = MaterialTheme.typography.titleMedium, color = Color.White)
        Choice("侧窗在右，主窗口在左", sidesOnLeft == false) {
            sidesOnLeft = false
            settings.sidesOnLeft = false
        }
        Choice("侧窗在左，主窗口在右", sidesOnLeft) {
            sidesOnLeft = true
            settings.sidesOnLeft = true
        }

        Text(
            "图标包",
            style = MaterialTheme.typography.titleMedium,
            color = Color.White,
            modifier = Modifier.padding(top = 24.dp),
        )
        Choice("无（使用原图标）", iconPack.isEmpty()) {
            iconPack = ""
            settings.iconPack = ""
        }
        packs.forEach { pack ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable {
                        iconPack = pack.packageName
                        settings.iconPack = pack.packageName
                    }
                    .padding(vertical = 6.dp),
            ) {
                RadioButton(selected = iconPack == pack.packageName, onClick = null)
                AppIconIcon(pack.icon)
                Text(
                    text = pack.label.toString(),
                    color = Color.White,
                    modifier = Modifier.padding(start = 8.dp),
                )
            }
        }
    }
}

@Composable
private fun Choice(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 6.dp),
    ) {
        RadioButton(selected = selected, onClick = null)
        Text(text = label, color = Color.White, modifier = Modifier.padding(start = 8.dp))
    }
}

/** 显示图标包自己的图标。 */
@Composable
private fun AppIconIcon(icon: android.graphics.drawable.Drawable) {
    val painter = remember(icon) { DrawablePainter(icon) }
    Icon(painter = painter, contentDescription = null, tint = Color.Unspecified, modifier = Modifier.padding(start = 8.dp).size(32.dp))
}
