package com.gregg.launchdeck.shell
import android.app.ActivityOptions
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Rect
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.hardware.input.InputManager
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import android.view.InputDevice
import android.view.InputEvent
import android.view.MotionEvent
import android.view.Surface
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
/**
 * 运行在系统 shell 身份进程中的服务。
 * 负责创建虚拟屏幕、启动和移动应用、注入触摸、管理任务。
 */
// 本服务以系统 shell 身份运行，不受非 SDK 接口限制，故刻意反射调用隐藏 API。
@android.annotation.SuppressLint("BlockedPrivateApi")
class ShellUserService : IShellService.Stub() {
    companion object {
        private const val TAG = "LaunchDeckShell"
        private const val DEFAULT_DISPLAY = 0
        // 仅显示自己的内容，不镜像主屏。
        private const val FLAG_OWN_CONTENT_ONLY = 1 shl 3
        // 支持触摸：不是公开常量。
        private const val FLAG_SUPPORTS_TOUCH = 1 shl 6
        // 随内容旋转、显示系统界面元素（状态栏、输入法等）、拥有自己的输入焦点。
        private const val FLAG_ROTATES_WITH_CONTENT = 1 shl 8
        private const val FLAG_SHOULD_SHOW_SYSTEM_DECORATIONS = 1 shl 10
        private const val FLAG_OWN_FOCUS = 1 shl 12
        // 自由窗口模式的编号：不是公开常量。
        private const val WINDOWING_MODE_FREEFORM = 5
        private const val WINDOWING_MODE_FULLSCREEN = 1
        // 系统中用来表示不限屏幕的编号。
        private const val ANY_DISPLAY = -1
        /** 指定触摸事件目标屏幕的方法（不是公开接口）。触摸事件数量多，只查找一次。 */
        private val setDisplayIdMethod: java.lang.reflect.Method by lazy {
            InputEvent::class.java.getDeclaredMethod("setDisplayId", Int::class.javaPrimitiveType)
                .apply { isAccessible = true }
        }
        /** 向系统注入输入事件的方法（不是公开接口）。触摸事件数量多，只查找一次。 */
        private val injectInputEventMethod: java.lang.reflect.Method by lazy {
            InputManager::class.java.getMethod("injectInputEvent", InputEvent::class.java, Int::class.javaPrimitiveType)
        }
    }
    /** 专用线程：获取系统上下文和执行相关操作都放在这里。 */
    private val thread = HandlerThread("launchdeck-shell").apply { start() }
    private val handler = Handler(thread.looper)
    private var context: Context? = null
    /** 所有虚拟屏幕，按屏幕编号管理。 */
    private val displays = mutableMapOf<Int, VirtualDisplay>()
    override fun createDisplay(name: String, surface: Surface, width: Int, height: Int, densityDpi: Int): Int {
        return onThread {
            val flags = FLAG_OWN_CONTENT_ONLY or FLAG_SUPPORTS_TOUCH or FLAG_ROTATES_WITH_CONTENT or
                FLAG_SHOULD_SHOW_SYSTEM_DECORATIONS or FLAG_OWN_FOCUS
            val manager = obtainContext().getSystemService(DisplayManager::class.java)
                ?: throw IllegalStateException("无法获取显示管理服务")
            val display = manager.createVirtualDisplay(
                name, width, height, densityDpi, surface, flags,
            ) ?: throw IllegalStateException("创建虚拟屏幕返回空结果")
            val id = display.display.displayId
            displays[id] = display
            Log.i(TAG, "虚拟屏幕 $name 已创建，编号 $id，尺寸 ${width}x$height，密度 $densityDpi")
            id
        }
    }
    override fun setDisplaySurface(displayId: Int, surface: Surface) {
        onThread {
            val display = displays[displayId] ?: throw IllegalStateException("虚拟屏幕 $displayId 不存在")
            display.setSurface(surface)
            Log.i(TAG, "虚拟屏幕 $displayId 已切换画面接收端")
        }
    }
    override fun releaseDisplay(displayId: Int) {
        onThread {
            displays.remove(displayId)?.release()
            Log.i(TAG, "虚拟屏幕 $displayId 已释放")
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
            setWindowingModeMethod.invoke(options, WINDOWING_MODE_FREEFORM)
            options.setLaunchBounds(Rect(left, top, right, bottom))
            launch(intent, options)
            Log.i(TAG, "已请求以固定窗口启动 ${intent.component ?: intent.action}，范围 ($left,$top)-($right,$bottom)")
        }
    }
    override fun moveTask(taskId: Int, displayId: Int, left: Int, top: Int, right: Int, bottom: Int) {
        onThread {
            if (displayId == DEFAULT_DISPLAY) {
                // 先回到主屏幕，再改成自由窗口并调整到指定范围。
                // 任务已经在目标屏幕上时不能再 moveRootTask：系统会抛“已在当前屏幕”异常，
                // 且该异常跨进程不回传，会静默中断后续的范围调整（最小化后重开就靠这一步移回屏幕内）。
                if (currentDisplayOf(taskId) != displayId) moveRootTask(taskId, displayId)
                val token = tokenOf(taskId) ?: throw IllegalStateException("找不到任务 $taskId 的窗口令牌")
                // 先只切换窗口模式，再单独调整范围：两步放在同一个事务里时，最终位置会偏离请求值。
                val transaction = newTransaction()
                call(transaction, "setWindowingMode", token, WINDOWING_MODE_FREEFORM)
                applyTransaction(transaction)
                resizeTaskOnThread(taskId, left, top, right, bottom)
                // 位置摆好后再解除隐藏，避免最小化前的旧画面在屏幕上一闪而过。
                setHidden(token, false)
                Log.i(TAG, "任务 $taskId 已移到主屏幕并设为自由窗口 ($left,$top)-($right,$bottom)")
            } else {
                if (currentDisplayOf(taskId) != displayId) moveRootTask(taskId, displayId)
                // 虚拟屏幕上的应用占满整块屏幕。
                // 做法是把它设成范围恰好等于整块屏幕的自由窗口：这样系统一定会按新范围重新布局窗口。
                // 如果只是切换成全屏，有的应用会继续沿用移过来之前的窗口范围，画面停在中间。
                val display = obtainContext().getSystemService(DisplayManager::class.java).getDisplay(displayId)
                    ?: throw IllegalStateException("找不到虚拟屏幕 $displayId")
                val bounds = Rect()
                display.getRectSize(bounds)
                val token = tokenOf(taskId) ?: throw IllegalStateException("找不到任务 $taskId 的窗口令牌")
                val transaction = newTransaction()
                call(transaction, "setWindowingMode", token, WINDOWING_MODE_FREEFORM)
                call(transaction, "setBounds", token, bounds)
                applyTransaction(transaction)
                // 页面不会因换屏而重建的应用，内容可能还停在原来的位置：连续调整两次范围并带到前台，促使它按新窗口重新排布。
                resizeTaskOnThread(taskId, bounds.left, bounds.top, bounds.right, bounds.bottom - 1)
                resizeTaskOnThread(taskId, bounds.left, bounds.top, bounds.right, bounds.bottom)
                setHidden(token, false)
                moveTaskToFront(taskId)
                Log.i(TAG, "任务 $taskId 已移到虚拟屏幕 $displayId，范围 $bounds")
            }
        }
    }
    override fun moveTaskToFront(taskId: Int) {
        onThread {
            runCatching {
                // 这个系统里只有一种签名：(调用方线程, 调用包名, 任务编号, 标志, 选项)。
                moveTaskToFrontMethod.invoke(taskManager, null, "com.android.shell", taskId, 0, null)
                Log.i(TAG, "已把任务 $taskId 带到前台")
            }.onFailure {
                Log.w(TAG, "把任务 $taskId 带到前台失败", it)
            }
        }
    }

    override fun moveTaskToBack(taskId: Int) {
        onThread {
            runCatching {
                // 本平台没有 moveTaskToBack 接口。不能靠把窗口移到屏幕外来隐藏：
                // 系统会把自由窗口夹回屏内至少 48dp，残留的一条边会盖住侧窗。
                // 用窗口容器事务直接隐藏任务，任务与页面状态保留，重新打开时再显示。
                val token = tokenOf(taskId) ?: throw IllegalStateException("找不到任务 $taskId 的窗口令牌")
                setHidden(token, true)
                Log.i(TAG, "已隐藏任务 $taskId（保留页面状态）")
            }.onFailure {
                Log.w(TAG, "把任务 $taskId 移到后台失败", it)
            }
        }
    }

    override fun resizeTask(taskId: Int, left: Int, top: Int, right: Int, bottom: Int) {
        onThread { resizeTaskOnThread(taskId, left, top, right, bottom) }
    }
    private fun resizeTaskOnThread(taskId: Int, left: Int, top: Int, right: Int, bottom: Int) {
        resizeTaskMethod.invoke(taskManager, taskId, Rect(left, top, right, bottom), 0)
        Log.i(TAG, "已调整任务 $taskId 的范围 ($left,$top)-($right,$bottom)")
    }
    override fun getTasks(max: Int): List<TaskRecord> {
        // 有的系统返回的任务列表不是最近使用在前，这里统一按活跃时间从新到旧排序。
        return onThread { rawTasks(max).mapNotNull { recordOf(it) }.sortedByDescending { it.lastActiveTime } }
    }
    /**
     * 调用系统的任务列表接口，返回原始的任务信息。
     * 接口签名随系统版本变化，这里按参数类型适配：第 1 个整数是返回条数上限，第 3 个整数是屏幕编号。
     */
    private fun rawTasks(max: Int): List<*> {
        val method = getTasksMethod
        val intCount = method.parameterTypes.count { it == Int::class.javaPrimitiveType }
        var intIndex = 0
        val arguments = method.parameterTypes.map { type ->
            when (type) {
                Int::class.javaPrimitiveType -> {
                    val index = intIndex++
                    when (index) {
                        0 -> max
                        // 屏幕编号：传“不限屏幕”，这样虚拟屏幕上的任务也能读到。
                        // 最后一个整数是屏幕编号。
                        intCount - 1 -> ANY_DISPLAY
                        else -> 0
                    }
                }
                // 布尔参数：不过滤、不排除任何类型。
                Boolean::class.javaPrimitiveType -> false
                Long::class.javaPrimitiveType -> 0L as Any?
                else -> null
            }
        }.toTypedArray()
        return method.invoke(taskManager, *arguments) as? List<*> ?: emptyList<Any>()
    }
    override fun removeTask(taskId: Int) {
        onThread {
            val method = removeTaskMethod
            val arguments: List<Any?> = method.parameterTypes.map { type: Class<*> ->
                when (type) {
                    Int::class.javaPrimitiveType -> if (type == method.parameterTypes[0]) taskId else 0
                    Boolean::class.javaPrimitiveType -> true
                    else -> null
                }
            }.toList()
            method.invoke(taskManager, *arguments.toTypedArray())
            Log.i(TAG, "已结束任务 $taskId")
        }
    }
    /** 当前这组触摸手势的按下时间；抬起或取消后清零。 */
    private var pointerDownTime = 0L
    override fun injectPointer(displayId: Int, action: Int, pointerX: Float, pointerY: Float) {
        onThread {
            val now = SystemClock.uptimeMillis()
            // 同一组手势的按下时间必须一致，否则系统会把抬起事件当成另一组手势丢弃。
            if (action == MotionEvent.ACTION_DOWN || pointerDownTime == 0L) pointerDownTime = now
            val downTime = pointerDownTime
            // 手指编号必须显式设置为 0，默认值 -1 会被系统判定为无效事件。
            val properties = MotionEvent.PointerProperties().apply {
                id = 0
                toolType = MotionEvent.TOOL_TYPE_FINGER
            }
            val coords = MotionEvent.PointerCoords().apply {
                x = pointerX
                y = pointerY
                // 触摸点的压力和大小不能为 0，否则系统会把它当作无效触摸丢弃。
                pressure = 1f
                size = 1f
            }
            val event = MotionEvent.obtain(
                downTime, now, action, 1, arrayOf(properties), arrayOf(coords),
                0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0,
            )
            // 指定目标屏幕的方法不是公开接口，通过反射调用（方法只查找一次）。
            setDisplayIdMethod.invoke(event, displayId)
            // 注入输入事件的方法不是公开接口，通过反射调用。
            // 模式 0 表示发出后立即返回：不能等待对方处理，否则对方与本应用同进程时会互相等待而死锁。
            val accepted = injectInputEventMethod.invoke(inputManager, event, 0) as Boolean
            event.recycle()
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) pointerDownTime = 0L
            // 滑动时每帧有多个移动事件，逐条写日志会拖慢注入；只在按下、抬起、取消时记录。
            if (action != MotionEvent.ACTION_MOVE) {
                Log.i(TAG, "注入触摸 display=$displayId action=$action x=$pointerX y=$pointerY 结果=$accepted")
            }
            if (!accepted) Log.w(TAG, "触摸事件未被系统接受：display=$displayId action=$action")
        }
    }
    override fun putGlobalSetting(name: String, value: Int) {
        onThread {
            Settings.Global.putInt(obtainContext().contentResolver, name, value)
            Log.i(TAG, "已写入全局设置 $name=$value")
        }
    }
    override fun grantOverlayPermission(packageName: String) {
        onThread {
            val process = ProcessBuilder("cmd", "appops", "set", packageName, "SYSTEM_ALERT_WINDOW", "allow")
                .redirectErrorStream(true).start()
            val output = process.inputStream.bufferedReader().readText()
            check(process.waitFor(5, TimeUnit.SECONDS) && process.exitValue() == 0) {
                "授予悬浮窗权限失败：$output"
            }
            Log.i(TAG, "已授予 $packageName 悬浮窗权限")
        }
    }
    /** 启动器进程的存活标志。 */
    private var client: IBinder? = null

    /** 是否已经开始退出，避免退出流程重复执行。 */
    @Volatile
    private var shuttingDown = false

    /** 启动器进程退出时后台服务一并退出，它创建的虚拟屏幕随之释放。 */
    private val clientDeath = IBinder.DeathRecipient {
        Log.i(TAG, "启动器进程已退出，服务进程随之退出")
        shutdown()
    }

    override fun watchClient(client: IBinder?) {
        this.client?.unlinkToDeath(clientDeath, 0)
        this.client = client
        client?.linkToDeath(clientDeath, 0)
    }

    override fun destroy() {
        shutdown()
    }

    /** 释放全部虚拟屏幕并结束本进程。 */
    private fun shutdown() {
        if (shuttingDown) return
        shuttingDown = true
        onThread {
            displays.values.forEach { it.release() }
            displays.clear()
        }
        thread.quitSafely()
        Log.i(TAG, "服务进程退出")
        Runtime.getRuntime().exit(0)
    }
    /** 把任务的根任务移到指定屏幕。 */
    private fun moveRootTask(taskId: Int, displayId: Int) {
        moveRootTaskMethod.invoke(taskManager, taskId, displayId)
    }
    /** 任务当前所在的屏幕编号，找不到时返回 -1。 */
    private fun currentDisplayOf(taskId: Int): Int {
        val info = rawTasks(100).firstOrNull { recordOf(it)?.taskId == taskId } ?: return -1
        return recordOf(info)?.displayId ?: -1
    }
    /** 查找任务对应的窗口令牌，用于调整窗口模式和大小。 */
    private fun tokenOf(taskId: Int): Any? {
        val info = rawTasks(100).firstOrNull { recordOf(it)?.taskId == taskId } ?: return null
        return runCatching { info.javaClass.getField("token").get(info) }.getOrNull()
    }
    // 调整窗口模式和大小需要用到窗口容器事务，这些类不是公开接口，只能通过反射调用。
    private fun newTransaction(): Any = transactionConstructor.newInstance()
    private fun call(target: Any, name: String, vararg arguments: Any) {
        val key = name + "/" + arguments.joinToString(",") { it.javaClass.name }
        val method = callMethods.getOrPut(key) {
            target.javaClass.methods
                .filter { it.name == name && it.parameterCount == arguments.size }
                // 基本类型参数不能用实例判断，按“整数对整数”的方式比较。
                .firstOrNull { method ->
                    method.parameterTypes.zip(arguments).all { (type, value) ->
                        if (type.isPrimitive) {
                            type == Int::class.javaPrimitiveType && value is Int ||
                                type == Boolean::class.javaPrimitiveType && value is Boolean
                        } else {
                            type.isInstance(value)
                        }
                    }
                }
                ?: throw IllegalStateException("找不到方法 $name，可用：" + target.javaClass.methods.map { it.name }.toSortedSet().joinToString(","))
        }
        method.invoke(target, *arguments)
    }
    private fun applyTransaction(transaction: Any) {
        call(windowOrganizer, "applyTransaction", transaction)
    }
    private fun setHidden(token: Any, hidden: Boolean) {
        val transaction = newTransaction()
        call(transaction, "setHidden", token, hidden)
        applyTransaction(transaction)
    }
    /** 任务管理服务的代理对象：系统单例，只取一次。 */
    private val taskManager: Any by lazy {
        Class.forName("android.app.ActivityTaskManager").getMethod("getService").invoke(null)
    }

    /**
     * 反射方法的查找结果缓存。这些方法每次窗口操作、每次读取任务列表都要调用，
     * 而遍历系统类的全部方法开销不小，查找一次后一直复用。
     */
    private val moveTaskToFrontMethod: java.lang.reflect.Method by lazy {
        val methods = taskManager.javaClass.methods.filter { it.name == "moveTaskToFront" }
        methods.firstOrNull {
            it.parameterCount == 5 &&
                it.parameterTypes[2] == Int::class.javaPrimitiveType &&
                it.parameterTypes[3] == Int::class.javaPrimitiveType
        } ?: throw IllegalStateException(
            "找不到 moveTaskToFront 方法，候选：" +
                methods.joinToString("; ") { m -> m.parameterTypes.joinToString(",") { it.simpleName } },
        )
    }
    private val resizeTaskMethod: java.lang.reflect.Method by lazy {
        taskManager.javaClass.methods.first { it.name == "resizeTask" && it.parameterCount == 3 }
    }
    private val getTasksMethod: java.lang.reflect.Method by lazy {
        taskManager.javaClass.methods
            .filter { it.name == "getTasks" && it.returnType == List::class.java }
            .maxByOrNull { it.parameterCount }
            ?: throw IllegalStateException("找不到读取任务列表的方法")
    }
    private val removeTaskMethod: java.lang.reflect.Method by lazy {
        taskManager.javaClass.methods
            .filter { it.name == "removeTask" && it.parameterTypes.firstOrNull() == Int::class.javaPrimitiveType }
            .minByOrNull { it.parameterCount }
            ?: throw IllegalStateException("找不到结束任务的方法")
    }
    private val moveRootTaskMethod: java.lang.reflect.Method by lazy {
        taskManager.javaClass.methods
            .filter { it.name == "moveRootTaskToDisplay" && it.parameterCount == 2 }
            .firstOrNull()
            ?: throw IllegalStateException(
                "找不到移动任务到屏幕的方法，可用方法：" +
                    taskManager.javaClass.methods.map { it.name }.toSortedSet().joinToString(","),
            )
    }
    private val startActivityMethod: java.lang.reflect.Method by lazy {
        taskManager.javaClass.methods
            .filter { it.name == "startActivityAsUser" && it.parameterTypes.contains(Intent::class.java) }
            .maxByOrNull { it.parameterCount }
            ?: throw IllegalStateException("找不到启动应用的方法")
    }
    private val setWindowingModeMethod: java.lang.reflect.Method by lazy {
        ActivityOptions::class.java.getMethod("setLaunchWindowingMode", Int::class.javaPrimitiveType)
    }
    private val transactionConstructor: java.lang.reflect.Constructor<*> by lazy {
        Class.forName("android.window.WindowContainerTransaction").getConstructor()
    }
    private val windowOrganizer: Any by lazy {
        Class.forName("android.window.WindowOrganizer").getConstructor().newInstance()
    }
    /** 窗口事务方法的查找缓存，键是方法名加参数类型。 */
    private val callMethods = HashMap<String, java.lang.reflect.Method>()
    /** 输入管理服务：注入触摸每个事件都要用，只取一次。 */
    private val inputManager: Any by lazy {
        obtainContext().getSystemService(Context.INPUT_SERVICE)
            ?: throw IllegalStateException("无法获取输入管理服务")
    }

    /** 任务信息字段的读取缓存：字段对象按任务信息的类缓存一次。 */
    private class TaskFields(type: Class<*>) {
        val taskId = type.getField("taskId")
        val topActivity = type.getField("topActivity")
        val displayId = type.getField("displayId")
        val numActivities = type.getField("numActivities")
        val realActivity = runCatching { type.getField("realActivity") }.getOrNull()
        val baseIntent = runCatching { type.getField("baseIntent") }.getOrNull()
        val lastActiveTime = runCatching { type.getField("lastActiveTime") }.getOrNull()
    }
    private var taskFields: Pair<Class<*>, TaskFields>? = null
    /** 从系统的任务信息中取出需要的字段。 */
    private fun recordOf(info: Any?): TaskRecord? {
        // 列表元素类型未知，可能为空。
        info ?: return null
        val type = info.javaClass
        val fields = runCatching {
            taskFields?.takeIf { it.first == type }?.second ?: TaskFields(type).also { taskFields = type to it }
        }.getOrNull() ?: return null
        val taskId = runCatching { fields.taskId.get(info) }.getOrNull() as? Int ?: return null
        val top = runCatching { fields.topActivity.get(info) }.getOrNull() as? ComponentName ?: return null
        // 没有页面的空任务（应用已退出但任务记录还在）不返回：否则最近任务里会出现重复图标，重开也无状态可保留。
        val count = runCatching { fields.numActivities.get(info) }.getOrNull() as? Int ?: 1
        if (count <= 0) return null
        // 任务归属以根页面为准：任务里可能叠着其他应用的页面（如从酷安打开哔哩哔哩），
        // 按顶层页面认任务会把图标和重开目标错认成别的应用。
        val root = runCatching { fields.realActivity?.get(info) as? ComponentName }.getOrNull()
            ?: runCatching { (fields.baseIntent?.get(info) as? Intent)?.component }.getOrNull()
            ?: top
        if (root.packageName != top.packageName) {
            Log.i(TAG, "任务 $taskId 根页面 $root 与顶层页面 $top 归属不同，按根页面识别")
        }
        return TaskRecord().apply {
            this.taskId = taskId
            this.packageName = root.packageName
            this.displayId = runCatching { fields.displayId.get(info) }.getOrNull() as? Int ?: 0
            this.topActivity = top.flattenToString()
            this.lastActiveTime = runCatching { fields.lastActiveTime?.getLong(info) }.getOrNull() ?: 0L
        }
    }
    /** 通过任务管理服务启动应用，并明确声明调用方是调试 shell。 */
    private fun launch(intent: Intent, options: ActivityOptions) {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        // 通过上下文启动应用时，系统会把调用方识别为 android 包并拒绝，所以直接调用任务管理服务。
        val method = startActivityMethod
        var stringIndex = 0
        val arguments = method.parameterTypes.map { type: Class<*> ->
            when {
                type == Intent::class.java -> intent
                type == android.os.Bundle::class.java -> options.toBundle()
                type == String::class.java -> if (stringIndex++ == 0) "com.android.shell" else null
                // 请求码、启动标志和用户编号：均取 0，即主用户。
                type == Int::class.javaPrimitiveType -> 0
                else -> null
            }
        }.toTypedArray()
        method.invoke(taskManager, *arguments)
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
        // 专用线程一旦卡死，不能让调用方无限等待。
        if (!latch.await(10, TimeUnit.SECONDS)) throw IllegalStateException("系统操作超时")
        return result!!.getOrThrow()
    }
}