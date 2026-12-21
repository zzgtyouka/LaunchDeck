package com.gregg.launchdeck.ui

import android.app.role.RoleManager
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.lifecycleScope
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.gregg.launchdeck.iconpack.IconMask
import com.gregg.launchdeck.settings.AppSettings
import com.gregg.launchdeck.window.LauncherWindows
import com.gregg.launchdeck.window.SlotPosition
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import rikka.shizuku.Shizuku

/** 启动器的主界面，同时是系统桌面的入口。 */
class LauncherActivity : ComponentActivity() {

    private val settings by lazy { AppSettings(this) }
    private var sidesOnLeft by mutableStateOf(false)
    private var iconPack by mutableStateOf("")
    private var iconMask by mutableStateOf<IconMask?>(null)
    private var iconSize by mutableFloatStateOf(AppSettings.DEFAULT_ICON_SIZE)
    private var refreshKey by mutableIntStateOf(0)
    private var prerequisites by mutableStateOf(Prerequisites())
    private var showOnboarding by mutableStateOf(false)
    private var confirmFreeform by mutableStateOf(false)
    /** 本次回到前台是否由 HOME（底部手势条上滑 / HOME 键）触发。 */
    private var returnedByHome = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        LauncherWindows.start(this)
        readSettings()
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                LauncherScreen(
                    sidesOnLeft = sidesOnLeft,
                    iconPack = iconPack,
                    iconMask = iconMask,
                    iconSize = iconSize,
                    refreshKey = refreshKey,
                    onOpenSettings = { startActivity(Intent(this, SettingsActivity::class.java)) },
                )
                // 逐项检查三个前提。检查要跨进程查询系统（默认桌面角色、全局设置、Shizuku），
                // 放到后台线程执行，不占用界面线程；每次回到桌面（refreshKey 变化）后重新检查。
                LaunchedEffect(refreshKey) {
                    prerequisites = withContext(Dispatchers.IO) { checkPrerequisites() }
                    showOnboarding = !settings.onboardingDone
                }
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
        // 让本窗口请求高刷新率。界面内容在窗口挂到界面之后才创建，所以稍后再逐个设置。
        window.decorView.post { window.decorView.requestHighFrameRate() }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        // 底部手势条上滑（或 HOME 键）会送达 HOME意图：与返回键一致，
        // 把主窗口应用最小化（保留页面状态）回到桌面，而不是把它带回前台盖住桌面。
        if (intent.hasCategory(Intent.CATEGORY_HOME)) {
            returnedByHome = true
            LauncherWindows.close(SlotPosition.Main)
        }
    }

    override fun onResume() {
        super.onResume()
        // 从设置页或系统页面回来后，按最新状态刷新。
        readSettings()
        refreshKey++
        LauncherWindows.refresh()
        if (returnedByHome) {
            // HOME 回来时主窗口应用已在 onNewIntent 里最小化，不能再把它带回前台。
            returnedByHome = false
        } else {
            // 从设置页等页面回来时，系统会把主窗口里的应用盖住，这里把它带回前台继续显示。
            LauncherWindows.bringMainToFront()
        }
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
        iconMask = settings.iconShape
        iconSize = settings.iconSize
        // 系统桌面的图标方式可能已变化（更换了图标包、主题或图标形状），在后台线程重新读取。
        lifecycleScope.launch(Dispatchers.IO) { AppIcons.refreshSystemIconPack(applicationContext) }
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

/**
 * 让窗口里实际绘制的各个 View 都声明“高帧率”偏好。
 * 具体帧率由系统按设备能力决定（例如 90、120、144），这里只表达“用高帧率类别”；
 * 它只是本窗口的请求，不改动用户或系统的刷新率设置，是否切换显示模式由系统决定。
 *
 * 这个接口（API 35 起）有两个特点，决定了必须这样逐个设置：
 * 一是偏好只对被设置的那个 View 自身生效，不会从容器传到子 View；
 * 二是只在 View 重绘期间起作用，所以滚动、动画和画面更新时才会体现出来。
 */
internal fun View.requestHighFrameRate() {
    setRequestedFrameRate(View.REQUESTED_FRAME_RATE_CATEGORY_HIGH)
    if (this is ViewGroup) {
        for (index in 0 until childCount) {
            getChildAt(index).requestHighFrameRate()
        }
    }
}