package com.gregg.launchdeck.shell

import android.content.ComponentName
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import com.gregg.launchdeck.BuildConfig
import rikka.shizuku.Shizuku

/**
 * 应用进程这一侧，负责连接由 Shizuku 以系统 shell 身份启动的服务。
 * 首次使用时 Shizuku 会弹出授权窗口。
 */
object ShellConnection {

    private const val REQUEST_CODE = 1001
    private val mainHandler = Handler(Looper.getMainLooper())
    private val waiting = mutableListOf<(Result<IShellService>) -> Unit>()

    private val args = Shizuku.UserServiceArgs(
        ComponentName(BuildConfig.APPLICATION_ID, ShellUserService::class.java.name),
    )
        .daemon(false)
        .processNameSuffix("shell")
        .debuggable(BuildConfig.DEBUG)
        .version(1)

    @Volatile
    var service: IShellService? = null
        private set

    private val permissionListener = Shizuku.OnRequestPermissionResultListener { requestCode, grantResult ->
        if (requestCode != REQUEST_CODE) return@OnRequestPermissionResultListener
        if (grantResult == PackageManager.PERMISSION_GRANTED) {
            bind()
        } else {
            finishWaiting(IllegalStateException("未获得 Shizuku 授权"))
        }
    }

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, binder: IBinder) {
            service = IShellService.Stub.asInterface(binder)
            finishWaiting(null)
        }

        override fun onServiceDisconnected(name: ComponentName) {
            service = null
        }
    }

    /** 取得 shell 服务。Shizuku 未运行或未授权时会以失败结果返回。 */
    fun obtain(callback: (Result<IShellService>) -> Unit) {
        service?.let {
            callback(Result.success(it))
            return
        }
        waiting.add(callback)
        when {
            Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED -> bind()
            Shizuku.shouldShowRequestPermissionRationale() -> finishWaiting(IllegalStateException("授权已被拒绝，请在 Shizuku 中手动允许"))
            else -> Shizuku.requestPermission(REQUEST_CODE)
        }
    }

    private fun bind() {
        Shizuku.bindUserService(args, connection)
    }

    private fun finishWaiting(error: Throwable?) {
        val callbacks = waiting.toList()
        waiting.clear()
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
    }
}