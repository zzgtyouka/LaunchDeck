package com.gregg.launchdeck

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier

/**
 * 应用入口。当前只显示一个空白页，用于确认工程能在真机上安装运行。
 */
class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MaterialTheme {
                // 避开状态栏和导航栏，内容不与系统界面重叠。
                Surface(modifier = Modifier.fillMaxSize().safeDrawingPadding()) {
                    Text(text = "LaunchDeck")
                }
            }
        }
    }
}