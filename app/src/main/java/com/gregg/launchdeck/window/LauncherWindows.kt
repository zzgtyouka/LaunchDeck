package com.gregg.launchdeck.window
import android.content.Intent
import android.util.Log
import android.view.MotionEvent
import android.view.Surface
import com.gregg.launchdeck.apps.AppEntry
import com.gregg.launchdeck.shell.IShellService
import com.gregg.launchdeck.shell.ShellConnection
import com.gregg.launchdeck.shell.TaskRecord
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
/** 界面需要的窗口状态。 */
data class WindowState(
    val main: RunningApp? = null,
    val sides: List<RunningApp?> = List(SlotPosition.SIDE_COUNT) { null },
    /** 系统服务是否已连接。 */
    val shellReady: Boolean = false,
    /** 最近一次操作失败时要给用户看的提示。 */
    val notice: String? = null,
)
/**
 * 窗口管理：记录每个位置上运行的应用，按规则处理打开、分配、互换和关闭。
 * 所有与系统服务的通信都放在一个后台线程上，界面只读取 state。
 */
object LauncherWindows {
    private const val TAG = "LaunchDeckWindows"
    private const val MAIN_DISPLAY = 0

    /**
     * 虚拟屏幕分辨率相对侧窗显示区域的比例。
     * 画面接收端按这个比例放大后再在界面上缩小，保证画面完整并且清晰。
     */
    const val DISPLAY_SCALE = 2
    private const val SIDE_COUNT = SlotPosition.SIDE_COUNT
    private val executor = Executors.newSingleThreadExecutor()
    private val slots = WindowSlots<RunningApp>()
    private val _state = MutableStateFlow(WindowState())
    val state: StateFlow<WindowState> = _state
    /** 每个侧窗对应的虚拟屏幕编号，-1 表示还没有。 */
    private val sideDisplays = IntArray(SIDE_COUNT) { -1 }
    /** 每个侧窗当前的画面接收端，连接恢复后要用它重建虚拟屏幕。 */
    private val sideSurfaces = arrayOfNulls<Surface>(SIDE_COUNT)
    private val sideSizes = Array(SIDE_COUNT) { IntArray(2) }
    /** 主窗口里应用的显示范围，由界面在布局完成后设置。 */
    @Volatile
    private var mainBounds: IntArray = IntArray(4)
    private var started = false
    /** 启动后开始连接系统服务，并在断开或恢复时更新状态。 */
    fun start() {
        if (started) return
        started = true
        ShellConnection.start()
        ShellConnection.addStateListener { ready ->
            executor.execute { if (ready) onShellConnected() else markSidesStale() }
        }
    }
    /** 界面布局变化后调用，告知主窗口应用的显示范围。 */
    fun setMainBounds(left: Int, top: Int, right: Int, bottom: Int) {
        val changed = !mainBounds.contentEquals(intArrayOf(left, top, right, bottom))
        mainBounds = intArrayOf(left, top, right, bottom)
        // 范围变化（例如调整了侧窗位置）时，主窗口里正在运行的应用要跟着移动。
        if (changed) {
            _state.value.main?.let { app ->
                if (app.taskId >= 0) {
                    executor.execute { runCatching { obtainShell()?.resizeTask(app.taskId, left, top, right, bottom) } }
                }
            }
        }
    }
    /** 侧窗的画面接收端就绪：创建虚拟屏幕，或者把已有屏幕的画面换到新的接收端上。 */
    fun sideSurfaceReady(index: Int, surface: Surface, width: Int, height: Int) {
        sideSurfaces[index] = surface
        sideSizes[index] = intArrayOf(width, height)
        executor.execute {
            runCatching {
                val shell = obtainShell() ?: return@execute
                val display = sideDisplays[index]
                if (display >= 0) {
                    shell.setDisplaySurface(display, surface)
                } else {
                    sideDisplays[index] = createSideDisplay(shell, index)
                }
            }.onFailure { Log.w(TAG, "侧窗 $index 的画面接收端处理失败", it) }
        }
    }
    /** 侧窗的画面接收端被销毁：虚拟屏幕保留，应用继续运行，等新的接收端就绪后再接上画面。 */
    fun sideSurfaceDestroyed(index: Int) {
        sideSurfaces[index] = null
    }
    /** 把侧窗上收到的触摸按比例换算后转发到对应的虚拟屏幕。 */
    fun injectTouch(index: Int, action: Int, x: Float, y: Float) {
        val display = sideDisplays[index]
        if (display < 0) return
        // 触摸侧窗会让启动器重新获得焦点，主窗口里的应用会被系统暂时盖住，这里顺手把它带回前台。
        if (action == MotionEvent.ACTION_DOWN) bringMainToFront()
        // 界面上的触摸坐标以显示区域为基准，虚拟屏幕的分辨率是显示区域的两倍，要换算后再转发。
        // 注入必须立即返回，不能等待对方处理；这里直接调用，不经过排队线程，保证触摸跟手。
        runCatching {
            val service = ShellConnection.service
            val scaledX = x * DISPLAY_SCALE
            val scaledY = y * DISPLAY_SCALE
            if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_UP) {
                Log.i(TAG, "侧窗 $index 触摸 action=$action x=$scaledX y=$scaledY display=$display service=${service != null}")
            }
            service?.injectPointer(display, action, scaledX, scaledY)
        }.onFailure { Log.w(TAG, "转发触摸失败", it) }
    }
    /**
     * 打开应用。系统服务不可用时不在这里处理，由界面改为全屏打开。
     * 应用已在某个窗口里时，把该窗口切到前面（在侧窗时与主窗口互换）。
     */
    fun openApp(app: AppEntry) {
        executor.execute {
            val shell = obtainShell()
            if (shell == null) {
                _state.value = _state.value.copy(notice = "窗口功能不可用，已改为全屏打开")
                return@execute
            }
            runCatching { openInWindow(shell, app) }
                .onFailure {
                    notice("打开 ${app.label} 失败", it)
                    syncFromSystem(shell)
                }
            publish()
        }
    }
    /** 系统服务当前是否可用，供界面决定是否降级为全屏打开。 */
    fun isShellReady(): Boolean = ShellConnection.isAvailable
    /**
     * 触摸启动器界面时，系统会把启动器带到前台，主窗口里的应用因此被暂时盖住。
     * 这里把主窗口里的应用重新带回前台，让它在原位置继续显示。
     */
    fun bringMainToFront() {
        val taskId = _state.value.main?.taskId ?: return
        if (taskId < 0) return
        executor.execute {
            runCatching { obtainShell()?.moveTaskToFront(taskId) }
                .onFailure { Log.w(TAG, "主窗口应用带回前台失败", it) }
        }
    }
    /** 点击空侧窗上的加号：把主窗口里的应用移到该侧窗，主窗口空出来显示桌面。 */
    fun moveMainToSide(index: Int) {
        executor.execute {
            val app = _state.value.main ?: return@execute
            if (_state.value.sides[index] != null) return@execute
            runCatching {
                val shell = obtainShell() ?: throw IllegalStateException("窗口功能不可用")
                val display = sideDisplays[index]
                check(display >= 0) { "侧窗还没有准备好" }
                // 先把任务移到虚拟屏幕，成功后再更新窗口记录，失败时状态不变。
                move(shell, app, display)
                slots.moveMainToSide(index)
            }.onFailure {
                notice("移动窗口失败", it)
                syncFromSystem(obtainShell())
            }
            publish()
        }
    }

    /** 点击侧窗的标题栏：与主窗口互换；画面失效的侧窗则在原位置重新打开。 */
    fun tapSide(index: Int) {
        executor.execute {
            val app = _state.value.sides[index] ?: return@execute
            runCatching {
                val shell = obtainShell() ?: throw IllegalStateException("窗口功能不可用")
                if (app.stale) {
                    launchOnSide(shell, app, index)
                    app.stale = false
                } else {
                    val result = slots.swapWithMain(index)
                    result.toMain?.let { move(shell, it, MAIN_DISPLAY) }
                    result.toSide?.let { move(shell, it, sideDisplays[index]) }
                }
            }.onFailure {
                notice("切换窗口失败", it)
                syncFromSystem(obtainShell())
            }
            publish()
        }
    }
    /** 关闭某个位置上的应用。 */
    fun close(position: SlotPosition) {
        executor.execute {
            runCatching {
                val shell = obtainShell()
                slots.clear(position)?.let { app ->
                    resolveTask(shell, app)
                    if (app.taskId >= 0) shell?.removeTask(app.taskId)
                }
            }.onFailure { notice("关闭 ${positionName(position)} 的应用失败", it) }
            publish()
        }
    }
    /** 读取最近的任务，结果交给回调（在后台线程）。 */
    fun recentTasks(callback: (List<TaskRecord>) -> Unit) {
        executor.execute {
            val tasks = runCatching { obtainShell()?.getTasks(30) }.getOrNull() ?: emptyList()
            callback(tasks)
        }
    }
    /** 界面回到前台时调用：应用可能已被用户在别处关闭，以系统为准更新记录。 */
    fun refresh() {
        executor.execute {
            runCatching { syncFromSystem(obtainShell()) }.onFailure { Log.w(TAG, "刷新窗口状态失败", it) }
            publish()
        }
    }
    /** 通过系统服务开启自由窗口功能。 */
    fun enableFreeform() {
        executor.execute {
            runCatching { obtainShell()?.putGlobalSetting("enable_freeform_support", 1) }
                .onFailure { notice("开启自由窗口功能失败", it) }
        }
    }

    /** 提示已被界面显示，清除它。 */
    fun clearNotice() {
        _state.value = _state.value.copy(notice = null)
    }
    private fun openInWindow(shell: IShellService, app: AppEntry) {
        // 已在某个窗口里运行：直接切换，不重复分配。
        for (index in 0 until SIDE_COUNT) {
            val side = _state.value.sides[index]
            if (side != null && side.packageName == app.packageName) {
                if (side.stale) {
                    launchOnSide(shell, side, index)
                    side.stale = false
                } else {
                    swapSide(shell, index)
                }
                return
            }
        }
        _state.value.main?.let { current ->
            if (current.packageName == app.packageName) {
                resolveTask(shell, current)
                if (current.taskId >= 0) shell.moveTaskToFront(current.taskId)
                return
            }
        }
        // 实测把已在全屏运行的应用直接放进主窗口会丢失页面状态，所以先结束旧任务再重新打开。
        shell.getTasks(50).filter { it.packageName == app.packageName }.forEach { shell.removeTask(it.taskId) }
        // 先确认分配规则要用到的侧窗已经准备好，再修改状态，避免中途失败造成状态不一致。
        _state.value.main?.let {
            val firstEmpty = (0 until SIDE_COUNT).firstOrNull { _state.value.sides[it] == null }
            // 侧窗全满时按规则直接替换主窗口，用不到侧窗；否则要用到的那个侧窗必须已经准备好。
            if (firstEmpty != null && sideDisplays[firstEmpty] < 0) {
                throw IllegalStateException("侧窗还没有准备好，请稍后再试")
            }
        }
        val running = RunningApp(app.packageName, app.component, app.label)
        val result = slots.placeNew(running)
        // 先把新应用启动到主窗口并确认它已经出现，再把原应用移到侧窗。
        // 如果反过来做，新应用的第一帧会被画进虚拟屏幕，在侧窗里留下错误的画面。
        if (result.newPosition == SlotPosition.Main) {
            launchInMain(shell, running)
        } else {
            launchOnSide(shell, running, (result.newPosition as SlotPosition.Side).index)
        }
        Log.i(TAG, "新应用 ${running.label} 已启动，任务编号 ${running.taskId}")
        result.closedOccupant?.let { closed ->
            resolveTask(shell, closed)
            if (closed.taskId >= 0) shell.removeTask(closed.taskId)
        }
        result.movedOccupant?.let { moved ->
            val display = sideDisplays[(result.movedTo as SlotPosition.Side).index]
            check(display >= 0) { "侧窗还没有准备好" }
            Log.i(TAG, "准备把 ${moved.label} 移到虚拟屏幕 $display")
            move(shell, moved, display)
            Log.i(TAG, "${moved.label} 已移到侧窗")
        }
    }
    private fun swapSide(shell: IShellService, index: Int) {
        val result = slots.swapWithMain(index)
        result.toMain?.let { move(shell, it, MAIN_DISPLAY) }
        result.toSide?.let { move(shell, it, sideDisplays[index]) }
    }
    private fun launchInMain(shell: IShellService, app: RunningApp) {
        shell.startActivityInBounds(launchIntent(app), mainBounds[0], mainBounds[1], mainBounds[2], mainBounds[3])
        app.taskId = waitForTask(shell, app.packageName, MAIN_DISPLAY)
    }
    private fun launchOnSide(shell: IShellService, app: RunningApp, index: Int) {
        val display = sideDisplays[index]
        check(display >= 0) { "侧窗还没有准备好" }
        shell.startActivity(launchIntent(app), display)
        app.taskId = waitForTask(shell, app.packageName, display)
    }
    private fun move(shell: IShellService, app: RunningApp, display: Int) {
        resolveTask(shell, app)
        if (app.taskId < 0) throw IllegalStateException("还没有识别到 ${app.label} 的任务")
        shell.moveTask(app.taskId, display, mainBounds[0], mainBounds[1], mainBounds[2], mainBounds[3])
    }
    /** 应用的任务编号还没有识别到时，再按包名找一次。 */
    private fun resolveTask(shell: IShellService?, app: RunningApp) {
        if (app.taskId >= 0 || shell == null) return
        app.taskId = shell.getTasks(50).firstOrNull { it.packageName == app.packageName }?.taskId ?: -1
    }
    /**
     * 以系统的任务列表为准纠正记录：应用已经不在了就清空它的位置，任务编号重新识别。
     * 应用的页面可能被用户在别处关闭，或者某个操作只完成了一半，都需要用它来保持记录与实际一致。
     */
    private fun syncFromSystem(shell: IShellService?) {
        if (shell == null) return
        val tasks = runCatching { shell.getTasks(50) }.getOrDefault(emptyList())
        val positions = listOf(SlotPosition.Main) + (0 until SIDE_COUNT).map { SlotPosition.Side(it) }
        for (position in positions) {
            val app = slots.occupantAt(position) ?: continue
            val task = tasks.firstOrNull { it.packageName == app.packageName }
            if (task == null) {
                slots.clear(position)
            } else {
                app.taskId = task.taskId
            }
        }
    }
    /** 启动需要一点时间，稍等后在对应屏幕上找到这个应用的任务编号。 */
    private fun waitForTask(shell: IShellService, packageName: String, display: Int): Int {
        // 有的应用启动较慢，最多等三秒。
        repeat(20) {
            Thread.sleep(150)
            val task = shell.getTasks(50).firstOrNull { it.packageName == packageName && it.displayId == display }
            if (task != null) return task.taskId
        }
        return -1
    }
    private fun createSideDisplay(shell: IShellService, index: Int): Int {
        val surface = sideSurfaces[index] ?: return -1
        // 画面接收端的尺寸已经是虚拟屏幕的分辨率。
        val spec = LayoutCalculator.virtualDisplayFor(sideSizes[index][0] / 2, sideSizes[index][1] / 2)
        return shell.createDisplay("LaunchDeckSide$index", surface, spec.width, spec.height, spec.densityDpi)
    }
    /** 服务断开后，原来的虚拟屏幕已经不存在，重新连接时必须全部重建。 */
    private var recreateOnConnect = false

    /** 系统服务连接成功：补建缺失的虚拟屏幕；如果是断开后重新连接，则全部重建。 */
    private fun onShellConnected() {
        runCatching {
            val shell = obtainShell() ?: return
            if (recreateOnConnect) {
                recreateOnConnect = false
                for (index in 0 until SIDE_COUNT) {
                    // 旧屏幕属于已经失效的服务，能释放就释放，避免残留。
                    if (sideDisplays[index] >= 0) runCatching { shell.releaseDisplay(sideDisplays[index]) }
                    sideDisplays[index] = -1
                }
            }
            for (index in 0 until SIDE_COUNT) {
                if (sideDisplays[index] < 0) sideDisplays[index] = createSideDisplay(shell, index)
            }
        }.onFailure { Log.w(TAG, "准备侧窗的虚拟屏幕失败", it) }
        publish()
    }
    private fun markSidesStale() {
        recreateOnConnect = true
        _state.value.sides.forEach { it?.stale = true }
        publish()
    }
    private fun publish() {
        _state.value = WindowState(
            main = slots.occupantAt(SlotPosition.Main),
            sides = (0 until SIDE_COUNT).map { slots.occupantAt(SlotPosition.Side(it)) },
            shellReady = ShellConnection.isAvailable,
            notice = _state.value.notice,
        )
    }
    private fun notice(message: String, error: Throwable?) {
        Log.w(TAG, message, error)
        _state.value = _state.value.copy(notice = "$message：${error?.message ?: error}")
    }
    /** 在后台线程上等待系统服务；界面线程不能调用它。 */
    private fun obtainShell(): IShellService? {
        ShellConnection.service?.let { return it }
        val latch = CountDownLatch(1)
        var result: IShellService? = null
        ShellConnection.obtain { outcome ->
            result = outcome.getOrNull()
            latch.countDown()
        }
        latch.await(5, TimeUnit.SECONDS)
        return result
    }
    private fun launchIntent(app: RunningApp): Intent {
        return Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setComponent(app.component)
    }
    private fun positionName(position: SlotPosition): String {
        return if (position == SlotPosition.Main) "主窗口" else "侧窗"
    }
}