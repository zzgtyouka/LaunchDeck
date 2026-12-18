package com.gregg.launchdeck.ui

import android.app.role.RoleManager
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.gregg.launchdeck.settings.AppSettings
import com.gregg.launchdeck.window.LauncherWindows
import rikka.shizuku.Shizuku

/** 启动器的主界面，同时是系统桌面的入口。 */
class LauncherActivity : ComponentActivity() {

    private val settings by lazy { AppSettings(this) }
    private var sidesOnLeft by mutableStateOf(false)
    private var iconPack by mutableStateOf("")
    private var refreshKey by mutableIntStateOf(0)
    private var prerequisites by mutableStateOf(Prerequisites())
    private var showOnboarding by mutableStateOf(false)
    private var confirmFreeform by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        LauncherWindows.start()
        readSettings()
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                LauncherScreen(
                    sidesOnLeft = sidesOnLeft,
                    iconPack = iconPack,
                    refreshKey = refreshKey,
                    onOpenSettings = { startActivity(Intent(this, SettingsActivity::class.java)) },
                )
                // 首次启动时逐项检查三个前提。
                if (showOnboarding) {
                    OnboardingDialog(
                        prerequisites = prerequisites,
                        onOpenHomeSettings = { openHomeSettings() },
                        onEnableFreeform = { confirmFreeform = true },
                        onOpenShizuku = { openShizuku() },
                        onDismiss = {
                            settings.onboardingDone = true
                            showOnboarding = false
                        },
                    )
                }
                // 开启自由窗口功能会修改系统设置，先让用户确认。
                if (confirmFreeform) {
                    AlertDialog(
                        onDismissRequest = { confirmFreeform = false },
                        title = { Text("开启自由窗口功能") },
                        text = { Text("需要修改系统设置来开启自由窗口功能，窗口显示依赖这项设置。是否开启？") },
                        confirmButton = {
                            TextButton(onClick = {
                                confirmFreeform = false
                                LauncherWindows.enableFreeform()
                            }) { Text("开启") }
                        },
                        dismissButton = {
                            TextButton(onClick = { confirmFreeform = false }) { Text("取消") }
                        },
                    )
                }
            }
        }
    }

    override fun onResume() {

        super.onResume()
        // 从设置页或系统页面回来后，按最新状态刷新。
        readSettings()
        refreshKey++
        LauncherWindows.refresh()
        // 作为默认桌面按 HOME 回来时，系统会把主窗口里的应用盖住，这里把它带回前台继续显示。
        LauncherWindows.bringMainToFront()
        prerequisites = checkPrerequisites()
        showOnboarding = !settings.onboardingDone
    }

    /** 逐项检查使用窗口功能的三个前提。 */
    private fun checkPrerequisites(): Prerequisites {
        val role = getSystemService(RoleManager::class.java)
        val isHome = role != null && role.isRoleAvailable(RoleManager.ROLE_HOME) && role.isRoleHeld(RoleManager.ROLE_HOME)
        val freeform = runCatching { Settings.Global.getInt(contentResolver, FREEFORM_SETTING, 0) == 1 }.getOrDefault(false)
        val shizuku = runCatching {
            Shizuku.pingBinder() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
        }.getOrDefault(false)
        return Prerequisites(isHome, freeform, shizuku)
    }

    private fun readSettings() {
        sidesOnLeft = settings.sidesOnLeft
        iconPack = settings.iconPack
    }

    /** 打开系统的默认桌面设置页，由用户在系统界面里选择本启动器。 */
    private fun openHomeSettings() {
        val intent = Intent("android.settings.HOME_SETTINGS")
        if (intent.resolveActivity(packageManager) != null) startActivity(intent)
    }

    private fun openShizuku() {
        packageManager.getLaunchIntentForPackage("moe.shizuku.privileged.api")?.let { startActivity(it) }
    }

    private companion object {
        /** 系统中自由窗口开关对应的设置项名称。 */
        const val FREEFORM_SETTING = "enable_freeform_support"
    }
}