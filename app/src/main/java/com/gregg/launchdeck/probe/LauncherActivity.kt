package com.gregg.launchdeck.probe

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.util.Log
import android.view.Gravity
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.gregg.launchdeck.shell.ShellConnection

/**
 * 用于验证的最小启动器：顶部是最近任务栏，左侧是主窗口区，右侧是三个侧窗区。
 * 目前只验证"作为桌面运行"和"主窗口以固定尺寸打开应用"这两件事。
 */
class LauncherActivity : Activity() {

    companion object {
        private const val TAG = "LaunchDeckLauncher"
    }

    private lateinit var title: TextView
    private lateinit var mainArea: FrameLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ShellConnection.start()
        val width = resources.displayMetrics.widthPixels
        val height = resources.displayMetrics.heightPixels
        val topHeight = (height * 0.08f).toInt()
        val sideWidth = (width * 0.24f).toInt()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0xFF101014.toInt())
        }
        title = TextView(this).apply {
            text = "最近任务图标"
            gravity = Gravity.CENTER
            setTextColor(0xFFFFFFFF.toInt())
            setBackgroundColor(0xFF26262E.toInt())
        }
        root.addView(title, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, topHeight))

        val body = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        mainArea = FrameLayout(this).apply {
            setBackgroundColor(0xFF202028.toInt())
            addView(label("主APP窗口\n\n点击这里打开设置"))
            setOnClickListener { openMain() }
        }
        body.addView(mainArea, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))

        val side = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        for (index in 1..3) {
            val slot = FrameLayout(this).apply {
                setBackgroundColor(0xFF2A2A34.toInt())
                addView(label("次APP$index"))
                // 侧窗区域可点击，用来验证点击启动器后应用窗口是否仍在前面的。
                setOnClickListener { show("已点击次APP$index 区域") }
            }
            side.addView(slot, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        }
        body.addView(side, LinearLayout.LayoutParams(sideWidth, ViewGroup.LayoutParams.MATCH_PARENT))

        root.addView(body, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)
    }

    private fun label(text: String): TextView {
        return TextView(this).apply {
            this.text = text
            gravity = Gravity.CENTER
            setTextColor(0xFFB0B0C0.toInt())
            textSize = 16f
        }
    }

    /** 在主窗口区域内以固定尺寸打开应用。 */
    private fun openMain() {
        val location = IntArray(2)
        mainArea.getLocationOnScreen(location)
        val left = location[0]
        val top = location[1]
        val right = left + mainArea.width
        val bottom = top + mainArea.height
        val intent = Intent(Settings.ACTION_SETTINGS)
        ShellConnection.obtain { result ->
            result.fold(
                onSuccess = { shell ->
                    try {
                        shell.startActivityInBounds(intent, left, top, right, bottom)
                        show("已请求在主窗口区域打开设置：($left,$top)-($right,$bottom)")
                    } catch (e: Exception) {
                        show("打开应用失败", e)
                    }
                },
                onFailure = { show("无法连接 shell 服务", it) },
            )
        }
    }

    private fun show(message: String, error: Throwable? = null) {
        val text = if (error == null) message else "$message：$error"
        Log.i(TAG, text, error)
        title.text = text
    }
}