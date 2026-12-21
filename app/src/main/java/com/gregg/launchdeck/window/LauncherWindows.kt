package com.gregg.launchdeck.window
import android.content.Context
import android.content.Intent
import android.hardware.display.DisplayManager
import android.util.Log
import android.view.Display
import android.view.MotionEvent
import android.view.Surface
import com.gregg.launchdeck.apps.AppEntry
import com.gregg.launchdeck.shell.IShellService
import com.gregg.launchdeck.shell.ShellConnection
import com.gregg.launchdeck.shell.TaskRecord
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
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
    /** 最近任务列表的修订号，关闭应用后递增，通知任务栏重新读取。 */
    val recentsRevision: Int = 0,
)
/**
 * 窗口管理：记录每个位置上运行的应用，按规则处理打开、分配、互换和关闭。
 * 所有与系统服务的通信都放在一个后台线程上，界面只读取 state。
 */
object LauncherWindows {
    private const val TAG = "LaunchDeckWindows"
    private const val MAIN_DISPLAY = 0

    private const val SIDE_COUNT = SlotPosition.SIDE_COUNT
    private val executor = Executors.newSingleThreadExecutor()
    private val slots = WindowSlots<RunningApp>()
    private val _state = MutableStateFlow(WindowState())
    val state: StateFlow<WindowState> = _state
    private val watchScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var mainWatch: Job? = null
    /** 每个侧窗对应的虚拟屏幕编号，-1 表示还没有。 */
    private val sideDisplays = IntArray(SIDE_COUNT) { -1 }
    /** 每个侧窗当前的画面接收端，连接恢复后要用它重建虚拟屏幕。 */
    private val sideSurfaces = arrayOfNulls<Surface>(SIDE_COUNT)
    /** 侧窗虚拟屏幕沿用的主屏幕参数（像素尺寸和显示密度），由界面在启动时提供。 */
    @Volatile
    private var mainDisplay: VirtualDisplaySpec? = null
    /** 侧窗虚拟屏幕的参数，界面按它确定画面接收端的尺寸。 */
    val displaySpec: VirtualDisplaySpec?
        get() = mainDisplay
    /** 主窗口里应用的显示范围，由界面在布局完成后设置。 */
    @Volatile
    private var mainBounds: IntArray = IntArray(4)
    private var started = false
    private var appPackage = ""
    /** 启动后开始连接系统服务，并在断开或恢复时更新状态。 */
    fun start(context: Context) {
        if (started) return
        started = true
        appPackage = context.packageName
        mainDisplay = mainDisplayOf(context)
        ShellConnection.start()
        ShellConnection.addStateListener { ready ->
            executor.execute { if (ready) onShellConnected() else markSidesStale() }
        }
    }
    /** 读取主屏幕的像素尺寸和显示密度：侧窗的虚拟屏幕沿用这组参数。 */
    private fun mainDisplayOf(context: Context): VirtualDisplaySpec? {
        val display = context.getSystemService(DisplayManager::class.java)
            ?.getDisplay(Display.DEFAULT_DISPLAY) ?: return null
        val mode = display.mode
        return LayoutCalculator.virtualDisplayFor(
            mode.physicalWidth, mode.physicalHeight, context.resources.displayMetrics.densityDpi,
        )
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
    fun sideSurfaceReady(index: Int, surface: Surface) {
        sideSurfaces[index] = surface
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
    fun injectTouch(index: Int, action: Int, x: Float, y: Float, areaWidth: Int, areaHeight: Int) {
        val display = sideDisplays[index]
        val main = mainDisplay
        if (display < 0 || main == null || areaWidth <= 0 || areaHeight <= 0) return
        // 触摸侧窗会让启动器重新获得焦点，主窗口里的应用会被系统暂时盖住，这里顺手把它带回前台。
        if (action == MotionEvent.ACTION_DOWN) bringMainToFront()
        // 界面上的触摸坐标以侧窗的显示区域为基准；虚拟屏幕的整幅画面缩放显示在这块区域里，按同样的比例换算。
        val scaledX = x * main.width / areaWidth
        val scaledY = y * main.height / areaHeight
        // 注入是 oneway 调用：发出即返回，不占界面线程的绘制时间；
        // 同一连接上的 oneway 调用按发出顺序执行，事件顺序有保证。
        runCatching {
            ShellConnection.service?.injectPointer(display, action, scaledX, scaledY)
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
                    // 窗口记录已经互换，先让界面（两侧的标题栏）立即跟着交换，与系统移动窗口的过程同步；
                    // 后面两次移动各需要多次系统调用，不必等它们全部完成。
                    publish()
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
    /** 关闭某个位置上的应用：只是最小化，保留页面状态，不结束进程（结束由任务栏的“关闭应用”负责）。 */
    fun close(position: SlotPosition) {
        executor.execute {
            runCatching {
                val shell = obtainShell()
                slots.clear(position)?.let { app ->
                    // 位置已经清空，先让界面显示出来（主窗口变回桌面，或侧窗变空）。
                    publish()
                    resolveTask(shell, app)
                    // 主窗应用移到后台（最近任务里保留）；侧窗应用留在虚拟屏幕上继续运行，画面接收端断开但任务不结束。
                    if (position == SlotPosition.Main && app.taskId >= 0) shell?.moveTaskToBack(app.taskId)
                }
            }.onFailure { notice("关闭 ${positionName(position)} 的应用失败", it) }
            publish()
        }
    }
    /** 把应用直接打开到指定的空侧窗（拖拽放置用）。 */
    fun openAppInSide(app: AppEntry, index: Int) {
        executor.execute {
            val shell = obtainShell()
            if (shell == null) {
                _state.value = _state.value.copy(notice = "窗口功能不可用")
                return@execute
            }
            runCatching {
                check(_state.value.sides[index] == null) { "这个侧窗已经有应用了" }
                check(sideDisplays[index] >= 0) { "侧窗还没有准备好，请稍后再试" }
                clearPackageSlots(app.packageName)
                val running = RunningApp(app.packageName, app.component, app.label)
                check(slots.placeInSide(index, running)) { "这个侧窗已经有应用了" }
                // 复用已在运行的任务（最小化保留的），移到该侧窗即可保留页面状态；没有任务才新启动。
                val existing = shell.getTasks(50).firstOrNull { it.packageName == app.packageName }
                if (existing != null) {
                    running.taskId = existing.taskId
                    move(shell, running, sideDisplays[index])
                } else {
                    launchOnSide(shell, running, index)
                }
            }.onFailure {
                notice("打开 ${app.label} 失败", it)
                syncFromSystem(shell)
            }
            publish()
        }
    }

    /** 互换两个侧窗里的应用（拖拽互换用）。 */
    fun swapSides(from: Int, to: Int) {
        if (from == to) return
        executor.execute {
            runCatching {
                val shell = obtainShell() ?: throw IllegalStateException("窗口功能不可用")
                check(sideDisplays[from] >= 0 && sideDisplays[to] >= 0) { "侧窗还没有准备好" }
                slots.swapSides(from, to)
                publish()
                _state.value.sides[from]?.let { move(shell, it, sideDisplays[from]) }
                _state.value.sides[to]?.let { move(shell, it, sideDisplays[to]) }
            }.onFailure {
                notice("互换侧窗失败", it)
                syncFromSystem(obtainShell())
            }
            publish()
        }
    }

    /** 关闭某个应用的全部任务，并清空它占用的窗口位置（任务栏长按关闭用）。 */
    fun closePackage(packageName: String) {
        executor.execute {
            runCatching {
                val shell = obtainShell()
                clearPackageSlots(packageName)
                publish()
                shell?.getTasks(50)?.filter { it.packageName == packageName }?.forEach { shell.removeTask(it.taskId) }
            }.onFailure { notice("关闭应用失败", it) }
            // 被关应用可能不占任何窗口槽位，槽位状态不变，靠修订号通知任务栏重读最近任务。
            _state.value = _state.value.copy(recentsRevision = _state.value.recentsRevision + 1)
            publish()
        }
    }

    /**
     * 按保存的组合恢复窗口。apps 的顺序是 [主窗口, 侧窗0, 侧窗1, 侧窗2]，空位为 null。
     * 每个应用直接启动到目标位置，不经过逐个顶替的分配规则。
     */
    fun applyWorkspace(apps: List<AppEntry?>) {
        executor.execute {
            val shell = obtainShell()
            if (shell == null) {
                _state.value = _state.value.copy(notice = "窗口功能不可用，无法恢复组合")
                return@execute
            }
            runCatching {
                // 先最小化现有窗口里的应用，保留页面状态（不结束进程）。
                val positions = listOf(SlotPosition.Main) + (0 until SIDE_COUNT).map { SlotPosition.Side(it) }
                for (position in positions) {
                    slots.clear(position)?.let { app ->
                        resolveTask(shell, app)
                        // 主窗应用移到后台；侧窗应用留在虚拟屏幕上继续运行。
                        if (position == SlotPosition.Main && app.taskId >= 0) shell.moveTaskToBack(app.taskId)
                    }
                }
                publish()
                // 组合里的应用若已在运行则复用其任务，保留页面状态；否则新启动。
                val tasks = shell.getTasks(50)
                apps.getOrNull(0)?.let { entry ->
                    val running = RunningApp(entry.packageName, entry.component, entry.label)
                    slots.placeNew(running)
                    val existing = tasks.firstOrNull { it.packageName == entry.packageName }
                    if (existing != null) {
                        running.taskId = existing.taskId
                        move(shell, running, MAIN_DISPLAY)
                        shell.moveTaskToFront(running.taskId)
                    } else {
                        launchInMain(shell, running)
                    }
                    publish()
                }
                for (index in 0 until SIDE_COUNT) {
                    val entry = apps.getOrNull(index + 1) ?: continue
                    if (sideDisplays[index] < 0) continue
                    val running = RunningApp(entry.packageName, entry.component, entry.label)
                    if (slots.placeInSide(index, running)) {
                        val existing = tasks.firstOrNull { it.packageName == entry.packageName }
                        if (existing != null) {
                            running.taskId = existing.taskId
                            move(shell, running, sideDisplays[index])
                        } else {
                            launchOnSide(shell, running, index)
                        }
                        publish()
                    }
                }
            }.onFailure {
                notice("恢复组合失败", it)
                syncFromSystem(shell)
            }
            publish()
        }
    }

    /** 清空某个包占用的所有窗口位置。 */
    private fun clearPackageSlots(packageName: String) {
        val positions = listOf(SlotPosition.Main) + (0 until SIDE_COUNT).map { SlotPosition.Side(it) }
        for (position in positions) {
            if (slots.occupantAt(position)?.packageName == packageName) slots.clear(position)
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
                    // 画面已失效的侧窗应用从任务栏点开时应当进主窗口，而不是在侧窗原位重开：
                    // 清掉失效记录，走下面正常的打开流程（任务还在就复用，不在就新启动）。
                    slots.clear(SlotPosition.Side(index))
                    break
                }
                swapSide(shell, index)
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
        // 先确认分配规则要用到的侧窗已经准备好，再修改状态，避免中途失败造成状态不一致。
        _state.value.main?.let {
            val firstEmpty = (0 until SIDE_COUNT).firstOrNull { _state.value.sides[it] == null }
            // 侧窗全满时按规则直接替换主窗口，用不到侧窗；否则要用到的那个侧窗必须已经准备好。
            if (firstEmpty != null && sideDisplays[firstEmpty] < 0) {
                throw IllegalStateException("侧窗还没有准备好，请稍后再试")
            }
        }
        val running = RunningApp(app.packageName, app.component, app.label)
        // 复用已在运行的任务（例如最小化保留的），把窗口移回目标位置即可保留页面状态；没有任务才新启动。
        val existing = shell.getTasks(50).firstOrNull { it.packageName == app.packageName }
        val result = slots.placeNew(running)
        // 先把新应用放进主窗口并确认它已经出现，再把原应用移到侧窗。
        // 如果反过来做，新应用的第一帧会被画进虚拟屏幕，在侧窗里留下错误的画面。
        if (existing != null) {
            running.taskId = existing.taskId
            val target = if (result.newPosition == SlotPosition.Main) MAIN_DISPLAY
                else sideDisplays[(result.newPosition as SlotPosition.Side).index]
            move(shell, running, target)
            if (result.newPosition == SlotPosition.Main) shell.moveTaskToFront(running.taskId)
            Log.i(TAG, "复用 ${running.label} 的已有任务 ${running.taskId}，保留页面状态")
        } else if (result.newPosition == SlotPosition.Main) {
            launchInMain(shell, running)
            Log.i(TAG, "新应用 ${running.label} 已启动，任务编号 ${running.taskId}")
        } else {
            launchOnSide(shell, running, (result.newPosition as SlotPosition.Side).index)
            Log.i(TAG, "新应用 ${running.label} 已启动，任务编号 ${running.taskId}")
        }
        // 新应用已经出现，先把界面更新为“新应用在主窗口”，让标题栏和桌面的变化与系统显示新窗口同步。
        // 原应用移到侧窗需要多次系统调用，放在后面继续进行，不再拖住界面的更新。
        publish()
        result.closedOccupant?.let { closed ->
            resolveTask(shell, closed)
            // 被顶替的应用最小化保留，不结束进程。
            if (closed.taskId >= 0) shell.moveTaskToBack(closed.taskId)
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
        // 启动请求返回时任务通常已经登记，所以每次都先查一次，没查到再等待。
        // 原先每次先等 150 毫秒再查，会让打开应用后的界面更新白白滞后至少 150 毫秒。
        repeat(20) { attempt ->
            val task = shell.getTasks(50).firstOrNull { it.packageName == packageName && it.displayId == display }
            if (task != null) return task.taskId
            if (attempt < 19) Thread.sleep(150)
        }
        return -1
    }
    private fun createSideDisplay(shell: IShellService, index: Int): Int {
        val surface = sideSurfaces[index] ?: return -1
        // 虚拟屏幕沿用主屏幕的像素尺寸和显示密度，侧窗里的应用因此按主屏幕的尺寸排版。
        val spec = mainDisplay ?: run {
            Log.w(TAG, "主屏幕信息不可用，侧窗 $index 暂不创建虚拟屏幕")
            return -1
        }
        return shell.createDisplay("LaunchDeckSide$index", surface, spec.width, spec.height, spec.densityDpi)
    }
    /** 服务断开后，原来的虚拟屏幕已经不存在，重新连接时必须全部重建。 */
    private var recreateOnConnect = false

    /** 系统服务连接成功：补建缺失的虚拟屏幕；如果是断开后重新连接，则全部重建。 */
    private fun onShellConnected() {
        runCatching {
            val shell = obtainShell() ?: return
            // 任务栏菜单要用悬浮窗显示才能盖过主窗里的应用，连接成功后授予悬浮窗权限。
            runCatching { shell.grantOverlayPermission(appPackage) }
                .onFailure { Log.w(TAG, "授予悬浮窗权限失败", it) }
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
        val newMain = slots.occupantAt(SlotPosition.Main)
        val oldMain = _state.value.main
        _state.value = WindowState(
            main = newMain,
            sides = (0 until SIDE_COUNT).map { slots.occupantAt(SlotPosition.Side(it)) },
            shellReady = ShellConnection.isAvailable,
            notice = _state.value.notice,
            recentsRevision = _state.value.recentsRevision,
        )
        when {
            newMain == null -> { mainWatch?.cancel(); mainWatch = null }
            newMain !== oldMain -> startMainWatch()
        }
    }
    /**
     * 主窗口里的应用可能被用户用返回手势退到顶层后结束，任务随之消失。
     * 自由窗口下启动器一直处于 resumed，应用退出不会触发 onResume，界面也就没机会核对任务存活，
     * 会卡在只剩标题的黑屏上。这里在主窗口有应用时定期核对它的任务是否还在，没了就清空主窗口回到桌面。
     */
    private fun startMainWatch() {
        mainWatch?.cancel()
        mainWatch = watchScope.launch {
            while (isActive) {
                delay(500)
                val app = _state.value.main ?: break
                if (app.taskId < 0) continue
                val alive = runCatching {
                    obtainShell()?.getTasks(50)?.any { it.taskId == app.taskId } ?: true
                }.getOrDefault(true)
                if (!alive) {
                    executor.execute {
                        // 只清掉看门狗盯着的那个应用，避免误清这期间新放进主窗口的应用。
                        if (slots.occupantAt(SlotPosition.Main) === app) {
                            slots.clear(SlotPosition.Main)
                            publish()
                        }
                    }
                    break
                }
            }
        }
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