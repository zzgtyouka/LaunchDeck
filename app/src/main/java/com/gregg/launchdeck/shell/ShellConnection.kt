package com.gregg.launchdeck.shell

import android.content.ComponentName
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.Binder
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import com.gregg.launchdeck.BuildConfig
import rikka.shizuku.Shizuku

/**
 * 应用进程这一侧，负责连接由 Shizuku 以系统 shell 身份启动的服务。
 * 首次使用时 Shizuku 会弹出授权窗口。
 * Shizuku 停止或服务断开后会通知监听者，下次获取时自动重新连接。
 */
object ShellConnection {

    private const val REQUEST_CODE = 1001
    private val mainHandler = Handler(Looper.getMainLooper())
    // 等待队列和监听者会被界面线程、后台线程和 Binder 线程同时访问，必须加锁或用并发容器。
    private val waiting = mutableListOf<(Result<IShellService>) -> Unit>()
    private val listeners = java.util.concurrent.CopyOnWriteArraySet<(Boolean) -> Unit>()

    private val args = Shizuku.UserServiceArgs(
        ComponentName(BuildConfig.APPLICATION_ID, ShellUserService::class.java.name),
    )
        .daemon(false)
        .processNameSuffix("shell")
        .debuggable(BuildConfig.DEBUG)
        .version(3)

    /** 启动器进程的存活标志，交给后台服务登记；本进程退出时后台服务随之退出。 */
    private val clientToken = Binder()

    @Volatile
    var service: IShellService? = null
        private set

    /** Shizuku 服务当前是否可用。 */
    val isAvailable: Boolean get() = service != null

    /** 登记状态变化监听：参数为 true 表示服务已连接，false 表示已断开。 */
    fun addStateListener(listener: (Boolean) -> Unit) {
        listeners.add(listener)
    }

    fun removeStateListener(listener: (Boolean) -> Unit) {
        listeners.remove(listener)
    }

    private val permissionListener = Shizuku.OnRequestPermissionResultListener { requestCode, grantResult ->
        if (requestCode != REQUEST_CODE) return@OnRequestPermissionResultListener
        if (grantResult == PackageManager.PERMISSION_GRANTED) {
            bind()
        } else {
            finishWaiting(IllegalStateException("未获得 Shizuku 授权"))
        }
    }

    private val binderListener = IBinder.DeathRecipient { onDisconnected() }

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, binder: IBinder) {
            service = IShellService.Stub.asInterface(binder)
            binder.linkToDeath(binderListener, 0)
            // 旧的后台服务不会自行退出，它创建的虚拟屏幕会一直占用；本进程退出时让服务一并退出。
            runCatching { service?.watchClient(clientToken) }
            finishWaiting(null)
            // 首次连接和断开后的重新连接都通知监听者。
            mainHandler.post { listeners.toList().forEach { it(true) } }
        }

        override fun onServiceDisconnected(name: ComponentName) {
            onDisconnected()
        }
    }

    /** 取得 shell 服务。Shizuku 未运行或未授权时以失败结果返回。 */
    fun obtain(callback: (Result<IShellService>) -> Unit) {
        service?.let {
            callback(Result.success(it))
            return
        }
        synchronized(waiting) { waiting.add(callback) }
        when {
            // Shizuku 未运行时无法连接，直接告知调用方。
            !Shizuku.pingBinder() -> finishWaiting(IllegalStateException("Shizuku 未运行"))
            Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED -> bind()
            Shizuku.shouldShowRequestPermissionRationale() -> finishWaiting(IllegalStateException("授权已被拒绝，请在 Shizuku 中手动允许"))
            else -> Shizuku.requestPermission(REQUEST_CODE)
        }
    }

    /** 主动发起连接，用于启动时和 Shizuku 恢复运行之后。 */
    fun connect() {
        if (service != null) return
        obtain { }
    }

    private fun bind() {
        try {
            Shizuku.bindUserService(args, connection)
        } catch (e: Exception) {
            // 未授权或 Shizuku 中途停止时会抛出异常，把它交给正在等待的调用方。
            finishWaiting(IllegalStateException("连接 Shizuku 服务失败", e))
        }
    }

    private fun onDisconnected() {
        service = null
        mainHandler.post { listeners.toList().forEach { it(false) } }
    }

    private fun finishWaiting(error: Throwable?) {
        val callbacks = synchronized(waiting) {
            val copy = waiting.toList()
            waiting.clear()
            copy
        }
        mainHandler.post {
            callbacks.forEach { callback ->
                val current = service
                callback(
                    when {
                        error != null -> Result.failure(error)
                        current != null -> Result.success(current)
                        else -> Result.failure(IllegalStateException("服务连接失败"))
                    },
                )
            }
        }
    }

    fun start() {
        Shizuku.addRequestPermissionResultListener(permissionListener)
        // Shizuku 恢复运行后重新连接。
        Shizuku.addBinderReceivedListenerSticky { connect() }
        Shizuku.addBinderDeadListener { onDisconnected() }
        connect()
    }
}
