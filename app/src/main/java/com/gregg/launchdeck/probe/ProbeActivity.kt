package com.gregg.launchdeck.probe

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.util.Log
import android.view.Gravity
import android.view.MotionEvent
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.ViewGroup
import android.widget.Button
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import com.gregg.launchdeck.shell.ShellConnection

/**
 * 真机验证页面：上半部分是虚拟屏幕的画面，下面是操作按钮。
 * 用于验证创建虚拟屏幕、启动应用、触摸注入、输入法和安全标记页面。
 */
class ProbeActivity : Activity() {

    companion object {
        private const val TAG = "LaunchDeckProbe"
    }

    private lateinit var surfaceView: SurfaceView
    private lateinit var statusView: TextView
    private var displayId = -1
    private var surfaceReady = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ShellConnection.start()
        val density = resources.displayMetrics.density
        val pad = (12 * density).toInt()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0xFF101014.toInt())
        }
        // 显示画面用的组件本身不设置背景，也不固定尺寸，
        // 与系统投屏功能的用法保持一致，由虚拟屏幕直接向它输出画面。
        surfaceView = SurfaceView(this)
        surfaceView.setOnTouchListener { _, event ->
            forwardTouch(event)
            true
        }
        surfaceView.holder.addCallback(object : SurfaceHolder.Callback {
            override fun surfaceCreated(holder: SurfaceHolder) {
                surfaceReady = true
                show("画面接收区域已就绪，可创建虚拟屏幕")
            }

            override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) = Unit

            override fun surfaceDestroyed(holder: SurfaceHolder) {
                surfaceReady = false
            }
        })
        root.addView(
            FrameLayout(this).apply {
                setBackgroundColor(0xFF202028.toInt())
                addView(
                    surfaceView,
                    FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT),
                )
            },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f),
        )

        statusView = TextView(this).apply {
            setTextColor(0xFFE0E0E0.toInt())
            setPadding(pad, pad, pad, pad)
            textSize = 14f
            text = "正在初始化"
        }
        root.addView(statusView)

        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(pad, 0, pad, pad)
        }
        row.addView(button("创建屏幕") { createDisplay() })
        row.addView(button("打开设置") { launchOnDisplay(Intent(Settings.ACTION_SETTINGS)) })
        row.addView(button("输入测试") { launchOnDisplay(Intent(this, InputTestActivity::class.java)) })
        row.addView(button("安全页") { launchOnDisplay(Intent(this, SecureActivity::class.java)) })
        row.addView(button("释放") { releaseDisplay() })
        root.addView(
            HorizontalScrollView(this).apply { addView(row) },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT),
        )
        setContentView(root)
    }

    private fun button(label: String, onClick: () -> Unit): Button {
        return Button(this).apply {
            text = label
            textSize = 13f
            isAllCaps = false
            setOnClickListener { onClick() }
        }
    }

    private fun createDisplay() {
        if (!surfaceReady) {
            show("画面接收区域尚未就绪")
            return
        }
        val surface = surfaceView.holder.surface
        val width = surfaceView.width
        val height = surfaceView.height
        ShellConnection.obtain { result ->
            result.fold(
                onSuccess = { shell ->
                    try {
                        displayId = shell.createDisplay(surface, width, height, resources.displayMetrics.densityDpi)
                        show("虚拟屏幕已创建，编号 $displayId，尺寸 ${width}x${height}。现在可以打开应用")
                    } catch (e: Exception) {
                        show("创建虚拟屏幕失败", e)
                    }
                },
                onFailure = { show("无法连接 shell 服务", it) },
            )
        }
    }

    private fun launchOnDisplay(intent: Intent) {
        if (displayId < 0) {
            show("请先创建虚拟屏幕")
            return
        }
        ShellConnection.obtain { result ->
            result.fold(
                onSuccess = { shell ->
                    try {
                        shell.startActivity(intent, displayId)
                        show("已请求在虚拟屏幕 $displayId 上启动 ${intent.component ?: intent.action}")
                    } catch (e: Exception) {
                        show("启动失败", e)
                    }
                },
                onFailure = { show("无法连接 shell 服务", it) },
            )
        }
    }

    private fun releaseDisplay() {
        if (displayId < 0) return
        ShellConnection.obtain { result ->
            result.fold(
                onSuccess = { shell ->
                    try {
                        shell.releaseDisplay()
                        show("虚拟屏幕已释放")
                    } catch (e: Exception) {
                        show("释放失败", e)
                    }
                },
                onFailure = { show("无法连接 shell 服务", it) },
            )
        }
        displayId = -1
    }

    /** 把本页面收到的触摸原样转发到虚拟屏幕。 */
    private fun forwardTouch(event: MotionEvent) {
        if (displayId < 0) return
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE, MotionEvent.ACTION_UP -> Unit
            else -> return
        }
        try {
            val service = ShellConnection.service
            Log.d(TAG, "forward action=${event.actionMasked} at=(${event.x},${event.y}) service=${service != null}")
            service?.injectPointer(displayId, event.actionMasked, event.x, event.y)
        } catch (e: Exception) {
            show("触摸转发失败", e)
        }
    }

    private fun show(message: String, error: Throwable? = null) {
        val text = if (error == null) message else "$message：$error"
        Log.i(TAG, text, error)
        statusView.text = text
    }
}