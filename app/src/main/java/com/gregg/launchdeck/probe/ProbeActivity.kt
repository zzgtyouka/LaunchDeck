package com.gregg.launchdeck.probe

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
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
import com.gregg.launchdeck.shell.IShellService
import com.gregg.launchdeck.shell.ShellConnection
import com.gregg.launchdeck.shell.TaskRecord

/**
 * 真机验证页面：上半部分是虚拟屏幕的画面，下面是操作按钮。
 * 用于验证创建虚拟屏幕、启动应用、触摸注入、输入法和安全标记页面，
 * 以及在主窗口和虚拟屏幕之间移动任务。
 * 指定 step 时按步骤自动执行，用于命令行验证。
 */
class ProbeActivity : Activity() {

    companion object {
        private const val TAG = "LaunchDeckProbe"
    }

    private lateinit var surfaceView: SurfaceView
    private lateinit var statusView: TextView
    private val mainHandler = Handler(Looper.getMainLooper())
    private var displayId = -1
    private var surfaceReady = false

    // 验证用的主窗口范围。
    private val mainBounds = intArrayOf(40, 260, 1040, 2900)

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
                // 指定了验证步骤时，画面区域就绪后自动执行。
                intent.getStringExtra("step")?.let { step -> mainHandler.post { runStep(step) } }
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

    /** 已在栈顶时再次启动会把新的意图交到这里，用于分步执行验证。 */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        intent.getStringExtra("step")?.let { step -> mainHandler.post { runStep(step) } }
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
                        displayId = shell.createDisplay("LaunchDeckProbe", surface, width, height, resources.displayMetrics.densityDpi)
                        show("虚拟屏幕已创建，编号 $displayId，尺寸 ${width}x$height。现在可以打开应用")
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
                        shell.releaseDisplay(displayId)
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

    /** 按步骤自动执行验证。包名通过 package、pkgA、pkgB 指定。 */
    private fun runStep(step: String) {
        val pkg = intent.getStringExtra("package") ?: "com.android.settings"
        val pkgA = intent.getStringExtra("pkgA") ?: "com.android.settings"
        val pkgB = intent.getStringExtra("pkgB") ?: packageName
        when (step) {
            "swap_prepare" -> withShell { shell ->
                if (displayId < 0) {
                    displayId = shell.createDisplay(
                        "LaunchDeckProbe", surfaceView.holder.surface,
                        surfaceView.width * 2, surfaceView.height * 2,
                        (surfaceView.width * 2 * 160 / 393).toInt().coerceAtLeast(120),
                    )
                }
                shell.startActivity(Intent(Settings.ACTION_SETTINGS), displayId)
                shell.startActivityInBounds(
                    Intent(this, InputTestActivity::class.java),
                    mainBounds[0], mainBounds[1], mainBounds[2], mainBounds[3],
                )
                show("准备完成：设置在虚拟屏 $displayId，输入页在主窗口")
            }

            "swap" -> withShell { shell ->
                // 互换两个应用：各自去对方现在所在的屏幕。
                val tasks = shell.getTasks(50)
                val first = tasks.first { it.packageName == pkgA }
                val second = tasks.first { it.packageName == pkgB }
                moveTaskOf(shell, first, second.displayId)
                moveTaskOf(shell, second, first.displayId)
                show("已互换：${first.packageName} 与 ${second.packageName}")
            }

            "to_main" -> withShell { shell ->
                val task = shell.getTasks(50).first { it.packageName == pkg }
                moveTaskOf(shell, task, 0)
                show("已把 $pkg 的任务 ${task.taskId} 移到主窗口")
            }

            "input_prepare" -> withShell { shell ->
                // 只把输入页放到主窗口，虚拟屏幕留空。
                if (displayId < 0) {
                    displayId = shell.createDisplay(
                        "LaunchDeckProbe", surfaceView.holder.surface,
                        surfaceView.width * 2, surfaceView.height * 2,
                        (surfaceView.width * 2 * 160 / 393).toInt().coerceAtLeast(120),
                    )
                }
                shell.startActivityInBounds(
                    Intent(this, InputTestActivity::class.java),
                    mainBounds[0], mainBounds[1], mainBounds[2], mainBounds[3],
                )
                show("准备完成：输入页在主窗口")
            }

            "input_to_side" -> withShell { shell ->
                val task = shell.getTasks(50).first { it.topActivity.contains("InputTestActivity") }
                moveTaskOf(shell, task, displayId)
                show("已把输入页移到虚拟屏幕 $displayId")
            }

            "to_main_front" -> withShell { shell ->
                // 先把任务原样带到前台，再切换窗口模式并调整范围。
                val task = shell.getTasks(50).first { it.packageName == pkg }
                shell.moveTaskToFront(task.taskId)
                moveTaskOf(shell, task, 0)
                show("已把 $pkg 的任务 ${task.taskId} 带到前台并移到主窗口")
            }

            "to_main_launch" -> withShell { shell ->
                // 用“以固定范围启动”的方式把已在运行的应用放进主窗口。
                val launch = packageManager.getLaunchIntentForPackage(pkg) ?: throw IllegalStateException("找不到 $pkg 的启动入口")
                shell.startActivityInBounds(launch, mainBounds[0], mainBounds[1], mainBounds[2], mainBounds[3])
                show("已请求以固定窗口打开 $pkg")
            }

            "list" -> withShell { shell ->
                val tasks = shell.getTasks(50)
                Log.i(TAG, tasks.joinToString(" | ") { "${it.taskId}:${it.topActivity}@${it.displayId}" })
                show("任务数 ${tasks.size}，详见日志")
            }

            "remove" -> withShell { shell ->
                val tasks = shell.getTasks(50).filter { it.packageName == pkg }
                tasks.forEach { shell.removeTask(it.taskId) }
                show("已结束 $pkg 的 ${tasks.size} 个任务")
            }

            "clean" -> withShell { shell ->
                shell.getTasks(50).filter { it.packageName == packageName }.forEach { shell.removeTask(it.taskId) }
                show("已结束本应用的全部任务")
            }
        }
    }

    /** 把任务移到指定屏幕：主屏幕用自由窗口，虚拟屏幕占满。 */
    private fun moveTaskOf(shell: IShellService, task: TaskRecord, display: Int) {
        shell.moveTask(task.taskId, display, mainBounds[0], mainBounds[1], mainBounds[2], mainBounds[3])
    }

    private fun withShell(block: (IShellService) -> Unit) {
        ShellConnection.obtain { result ->
            result.fold(
                onSuccess = { shell -> try { block(shell) } catch (e: Exception) { show("验证步骤失败", e) } },
                onFailure = { show("无法连接 shell 服务", it) },
            )
        }
    }

    /** 把本页面收到的触摸原样转发到虚拟屏幕。 */
    private fun forwardTouch(event: MotionEvent) {
        if (displayId < 0) return
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE, MotionEvent.ACTION_UP -> Unit
            else -> return
        }
        try {
            ShellConnection.service?.injectPointer(displayId, event.actionMasked, event.x, event.y)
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