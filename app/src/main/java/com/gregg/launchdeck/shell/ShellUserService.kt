package com.gregg.launchdeck.shell

import android.app.ActivityOptions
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
        // 以下两项不是公开常量：支持触摸、拥有自己的输入焦点。
        private const val FLAG_SUPPORTS_TOUCH = 1 shl 6
        private const val FLAG_OWN_FOCUS = 1 shl 14
    }

    /** 专用线程：获取系统上下文和执行相关操作都放在这里。 */
    private val thread = HandlerThread("launchdeck-shell").apply { start() }
    private val handler = Handler(thread.looper)
    private var context: Context? = null
    private var virtualDisplay: VirtualDisplay? = null

    override fun createDisplay(surface: Surface, width: Int, height: Int, densityDpi: Int): Int {
        return onThread {
            releaseOnThread()
            val flags = FLAG_OWN_CONTENT_ONLY or FLAG_SUPPORTS_TOUCH or FLAG_OWN_FOCUS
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
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            val options = ActivityOptions.makeBasic()
            options.setLaunchDisplayId(displayId)
            obtainContext().startActivity(intent, options.toBundle())
            Log.i(TAG, "已请求在虚拟屏幕 $displayId 上启动 ${intent.component}")
        }
    }

    override fun injectPointer(displayId: Int, action: Int, pointerX: Float, pointerY: Float) {
        onThread {
            val now = SystemClock.uptimeMillis()
            val properties = MotionEvent.PointerProperties().apply { toolType = MotionEvent.TOOL_TYPE_FINGER }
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
            // 注入输入事件的方法不是公开接口，通过反射调用；模式 2 表示不等待处理结果。
            inputManager.javaClass
                .getMethod("injectInputEvent", InputEvent::class.java, Int::class.javaPrimitiveType)
                .invoke(inputManager, event, 2)
            event.recycle()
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

    private fun releaseOnThread() {
        virtualDisplay?.release()
        virtualDisplay = null
    }

    /** 取系统上下文：当前进程不是普通应用进程，需要通过系统内部类获取。 */
    private fun obtainContext(): Context {
        context?.let { return it }
        val threadClass = Class.forName("android.app.ActivityThread")
        val activityThread = threadClass.getMethod("systemMain").invoke(null)
        val result = threadClass.getMethod("getSystemContext").invoke(activityThread) as Context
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