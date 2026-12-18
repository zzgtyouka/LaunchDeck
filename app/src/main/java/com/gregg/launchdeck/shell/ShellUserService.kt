package com.gregg.launchdeck.shell

import android.app.ActivityOptions
import android.graphics.Rect
import android.content.Context
import android.content.Intent
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.InputDevice
import android.view.InputEvent
import android.view.MotionEvent
import android.view.Surface
import java.util.concurrent.CountDownLatch

/**
 * 运行在系统 shell 身份进程中的服务。
 * 负责创建虚拟屏幕、把应用启动到虚拟屏幕、向虚拟屏幕注入触摸。
 */
class ShellUserService : IShellService.Stub() {

    companion object {
        private const val TAG = "LaunchDeckShell"

        // 仅显示自己的内容，不镜像主屏。
        private const val FLAG_OWN_CONTENT_ONLY = 1 shl 3
        // 支持触摸：不是公开常量。
        private const val FLAG_SUPPORTS_TOUCH = 1 shl 6
        // 随内容旋转、显示系统界面元素（状态栏、输入法等）、拥有自己的输入焦点。
        private const val FLAG_ROTATES_WITH_CONTENT = 1 shl 8
        private const val FLAG_SHOULD_SHOW_SYSTEM_DECORATIONS = 1 shl 10
        private const val FLAG_OWN_FOCUS = 1 shl 12
    }

    /** 专用线程：获取系统上下文和执行相关操作都放在这里。 */
    private val thread = HandlerThread("launchdeck-shell").apply { start() }
    private val handler = Handler(thread.looper)
    private var context: Context? = null
    private var virtualDisplay: VirtualDisplay? = null

    override fun createDisplay(surface: Surface, width: Int, height: Int, densityDpi: Int): Int {
        return onThread {
            releaseOnThread()
            val flags = FLAG_OWN_CONTENT_ONLY or FLAG_SUPPORTS_TOUCH or FLAG_ROTATES_WITH_CONTENT or
                FLAG_SHOULD_SHOW_SYSTEM_DECORATIONS or FLAG_OWN_FOCUS
            val manager = obtainContext().getSystemService(DisplayManager::class.java)
                ?: throw IllegalStateException("无法获取显示管理服务")
            val display = manager.createVirtualDisplay(
                "LaunchDeckProbe", width, height, densityDpi, surface, flags,
            ) ?: throw IllegalStateException("创建虚拟屏幕返回空结果")
            virtualDisplay = display
            Log.i(TAG, "虚拟屏幕已创建，编号 ${display.display.displayId}，尺寸 ${width}x${height}")
            display.display.displayId
        }
    }

    override fun startActivity(intent: Intent, displayId: Int) {
        onThread {
            val options = ActivityOptions.makeBasic()
            options.setLaunchDisplayId(displayId)
            launch(intent, options)
            Log.i(TAG, "已请求在虚拟屏幕 $displayId 上启动 ${intent.component ?: intent.action}")
        }
    }

    override fun startActivityInBounds(intent: Intent, left: Int, top: Int, right: Int, bottom: Int) {
        onThread {
            val options = ActivityOptions.makeBasic()
            // 自由窗口模式的编号 5 不是公开常量，通过反射设置。
            ActivityOptions::class.java
                .getMethod("setLaunchWindowingMode", Int::class.javaPrimitiveType)
                .invoke(options, 5)
            options.setLaunchBounds(Rect(left, top, right, bottom))
            launch(intent, options)
            Log.i(TAG, "已请求以固定窗口启动 ${intent.component ?: intent.action}，范围 ($left,$top)-($right,$bottom)")
        }
    }
    override fun injectPointer(displayId: Int, action: Int, pointerX: Float, pointerY: Float) {
        onThread {
            val now = SystemClock.uptimeMillis()
            // 手指编号必须显式设置为 0，默认值 -1 会被系统判定为无效事件。
            val properties = MotionEvent.PointerProperties().apply {
                id = 0
                toolType = MotionEvent.TOOL_TYPE_FINGER
            }
            val coords = MotionEvent.PointerCoords().apply {
                x = pointerX
                y = pointerY
            }
            val event = MotionEvent.obtain(
                now, now, action, 1, arrayOf(properties), arrayOf(coords),
                0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0,
            )
            // 指定目标屏幕的方法不是公开接口，通过反射调用。
            InputEvent::class.java.getDeclaredMethod("setDisplayId", Int::class.javaPrimitiveType)
                .apply { isAccessible = true }
                .invoke(event, displayId)
            val inputManager = obtainContext().getSystemService(Context.INPUT_SERVICE)
                ?: throw IllegalStateException("无法获取输入管理服务")
            // 注入输入事件的方法不是公开接口，通过反射调用。
            // 模式 0 表示发出后立即返回：不能等待对方处理，否则对方与本应用同进程时会互相等待而死锁。
            val accepted = inputManager.javaClass
                .getMethod("injectInputEvent", InputEvent::class.java, Int::class.javaPrimitiveType)
                .invoke(inputManager, event, 0) as Boolean
            event.recycle()
            Log.i(TAG, "注入触摸 action=$action 坐标=($pointerX,$pointerY) display=$displayId accepted=$accepted")
        }
    }

    override fun releaseDisplay() {
        onThread { releaseOnThread() }
    }

    override fun destroy() {
        onThread { releaseOnThread() }
        thread.quitSafely()
        Log.i(TAG, "服务进程退出")
        Runtime.getRuntime().exit(0)
    }

    /** 通过任务管理服务启动应用，并明确声明调用方是调试 shell。 */
    private fun launch(intent: Intent, options: ActivityOptions) {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        // 通过上下文启动应用时，系统会把调用方识别为 android 包并拒绝，所以直接调用任务管理服务。
        val manager = Class.forName("android.app.ActivityTaskManager")
            .getMethod("getService").invoke(null)
        val method = manager.javaClass.methods
            .filter { it.name == "startActivityAsUser" && it.parameterTypes.contains(Intent::class.java) }
            .maxByOrNull { it.parameterCount }
            ?: throw IllegalStateException("找不到启动应用的方法")
        var stringIndex = 0
        val arguments = method.parameterTypes.map { type ->
            when {
                type == Intent::class.java -> intent
                type == android.os.Bundle::class.java -> options.toBundle()
                type == String::class.java -> if (stringIndex++ == 0) "com.android.shell" else null
                // 请求码、启动标志和用户编号：均取 0，即主用户。
                type == Int::class.javaPrimitiveType -> 0
                else -> null
            }
        }.toTypedArray()
        method.invoke(manager, *arguments)
    }
    private fun releaseOnThread() {
        virtualDisplay?.release()
        virtualDisplay = null
    }

    /** 取系统上下文：当前进程不是普通应用进程，需要通过系统内部类获取。 */
    private fun obtainContext(): Context {
        context?.let { return it }
        val threadClass = Class.forName("android.app.ActivityThread")
        val activityThread = threadClass.getMethod("systemMain").invoke(null)
        val systemContext = threadClass.getMethod("getSystemContext").invoke(activityThread) as Context
        // 系统上下文报告的包名是 android，与本进程的实际身份不一致，会被系统拒绝。
        // 调试 shell 身份对应的包名是 com.android.shell，用它创建对应的上下文。
        val result = systemContext.createPackageContext(
            "com.android.shell", Context.CONTEXT_IGNORE_SECURITY,
        )
        context = result
        return result
    }

    /** 把操作放到专用线程执行，并把异常原样抛回调用方。 */
    private fun <T> onThread(block: () -> T): T {
        if (Looper.myLooper() == thread.looper) {
            return block()
        }
        val latch = CountDownLatch(1)
        var result: Result<T>? = null
        handler.post {
            result = runCatching(block)
            latch.countDown()
        }
        latch.await()
        return result!!.getOrThrow()
    }

}