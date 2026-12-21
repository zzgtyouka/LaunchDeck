package com.gregg.launchdeck.ui

import android.content.Intent
import android.content.pm.LauncherApps
import android.graphics.PixelFormat
import android.graphics.Rect
import android.net.Uri
import android.os.Process
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.graphics.SurfaceTexture
import android.view.TextureView
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.lifecycle.findViewTreeLifecycleOwner
import androidx.lifecycle.findViewTreeViewModelStoreOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.findViewTreeSavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.gregg.launchdeck.apps.AppCatalog
import com.gregg.launchdeck.apps.AppEntry
import com.gregg.launchdeck.iconpack.IconMask
import com.gregg.launchdeck.settings.AppSettings
import com.gregg.launchdeck.window.LauncherWindows
import com.gregg.launchdeck.window.RunningApp
import com.gregg.launchdeck.window.SlotPosition
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** 顶部任务栏高度占可用高度的比例。 */
private const val TASK_BAR_RATIO = 0.08f

/** 窗口标题栏的高度。 */
private val TITLE_HEIGHT = 36.dp

private val BarColor = Color(0xCC202028)
private val SideColor = Color(0xCC26262E)
/** 空侧窗的遮盖色：不透明，避免上一次画面的残影透出来。 */
private val EmptySideColor = Color(0xFF26262E)
private val TitleColor = Color(0xE6303038)
private val NoticeColor = Color(0xCC4E342E)
/** 拖拽悬停时侧窗的高亮边框色。 */
private val DropHighlight = Color(0xFF80CBC4)

/** 启动器主界面：顶部任务栏，下方是主窗口区和三个侧窗。 */
@Composable
fun LauncherScreen(
    sidesOnLeft: Boolean,
    iconPack: String,
    iconMask: IconMask?,
    iconSize: Float,
    refreshKey: Int,
    onOpenSettings: () -> Unit,
) {
    val context = LocalContext.current
    val settings = remember { AppSettings(context) }
    val scope = rememberCoroutineScope()
    // 这里只读影响整体布局的少数状态；窗口内容由各子组件自己读取，
    // 窗口操作因此不会带动整个界面（包括桌面网格）重组。
    val shellReady by remember { LauncherWindows.state.map { it.shellReady } }
        .collectAsState(initial = LauncherWindows.state.value.shellReady)
    val hasMain by remember { LauncherWindows.state.map { it.main != null } }
        .collectAsState(initial = LauncherWindows.state.value.main != null)
    val notice by remember { LauncherWindows.state.map { it.notice } }
        .collectAsState(initial = LauncherWindows.state.value.notice)

    // 打开应用：系统服务可用时按窗口规则打开，否则降级为普通的全屏打开。
    val openApp: (AppEntry) -> Unit = { app ->
        if (shellReady) {
            LauncherWindows.openApp(app)
        } else {
            val launcherApps = context.getSystemService(android.content.Context.LAUNCHER_APPS_SERVICE) as LauncherApps
            runCatching {
                launcherApps.startMainActivity(app.component, Process.myUserHandle(), null, null)
            }.onFailure { android.widget.Toast.makeText(context, "打开 ${app.label} 失败", android.widget.Toast.LENGTH_SHORT).show() }
        }
    }
    var availableHeight by remember { mutableIntStateOf(0) }
    var availableWidth by remember { mutableIntStateOf(0) }
    var apps by remember { mutableStateOf<List<AppEntry>>(emptyList()) }

    // 每次回到桌面重新读取应用列表；安装、卸载、更新应用时由系统回调触发刷新。
    LaunchedEffect(refreshKey) { apps = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { AppCatalog.load(context) } }
    DisposableEffect(Unit) {
        val launcherApps = context.getSystemService(android.content.Context.LAUNCHER_APPS_SERVICE) as LauncherApps
        var job: Job? = null
        fun reload() {
            job?.cancel()
            // 更新应用会连发多个事件，稍作合并再刷新。
            job = scope.launch {
                delay(300)
                apps = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { AppCatalog.load(context) }
            }
        }
        val callback = object : LauncherApps.Callback() {
            override fun onPackageRemoved(packageName: String, user: android.os.UserHandle) = reload()
            override fun onPackageAdded(packageName: String, user: android.os.UserHandle) = reload()
            override fun onPackageChanged(packageName: String, user: android.os.UserHandle) = reload()
            override fun onPackagesAvailable(packageNames: Array<out String>, user: android.os.UserHandle, replacing: Boolean) = reload()
            override fun onPackagesUnavailable(packageNames: Array<out String>, user: android.os.UserHandle, replacing: Boolean) = reload()
        }
        launcherApps.registerCallback(callback)
        onDispose {
            launcherApps.unregisterCallback(callback)
            job?.cancel()
        }
    }

    // 进程重启后恢复现场：先记下上次的组合（自动保存随后会覆盖记录），窗口全空时询问是否恢复。
    val pendingRestore = remember {
        settings.lastWorkspace?.takeIf { slots -> slots.any { it != null } }
            ?.takeIf { LauncherWindows.state.value.let { s -> s.main == null && s.sides.all { it == null } } }
    }
    var showRestore by remember { mutableStateOf(pendingRestore != null) }
    // 自动保存当前组合。在协程里收集，不在组合阶段读窗口状态，避免带动重组。
    LaunchedEffect(Unit) {
        LauncherWindows.state
            .map { s -> listOf(s.main?.component?.flattenToString()) + s.sides.map { it?.component?.flattenToString() } }
            .distinctUntilChanged()
            .collect { settings.lastWorkspace = it }
    }

    // 主窗口有应用时，返回键用来关闭它并回到桌面。
    // 桌面上也始终接管返回，只是不做任何事：否则系统会把桌面当作普通页面关闭再重新打开，界面会闪一下。
    BackHandler { if (hasMain) LauncherWindows.close(SlotPosition.Main) }

    // 按比例算出的是像素数，要换算成密度无关像素再交给布局。
    val density = LocalDensity.current
    val taskBarHeight = with(density) { (availableHeight * TASK_BAR_RATIO).toInt().toDp() }
    var sideRatio by remember { mutableFloatStateOf(settings.sideRatio) }
    var sidesCollapsed by remember { mutableStateOf(settings.sidesCollapsed) }
    val sideWidth = with(density) {
        (if (sidesCollapsed) 0 else (availableWidth * sideRatio).toInt()).toDp()
    }

    // 拖拽状态：位置用窗口坐标；侧窗和主窗口的放置范围由各区域布局时登记。
    var drag by remember { mutableStateOf<DragInfo?>(null) }
    val sideBounds = remember { arrayOfNulls<Rect>(SlotPosition.SIDE_COUNT) }
    val mainDropBounds = remember { Rect() }
    var rootOrigin by remember { mutableStateOf(Offset.Zero) }
    val onDragStart: (DragInfo) -> Unit = { drag = it }
    val onDragMove: (Offset) -> Unit = { pos -> drag = drag?.copy(position = pos) }
    val onDrop: (DragInfo) -> Unit = { d ->
        val x = d.position.x.toInt()
        val y = d.position.y.toInt()
        val sideTarget = sideBounds.indexOfFirst { it != null && it.contains(x, y) }
        val state = LauncherWindows.state.value
        when {
            d.fromSide != null -> when {
                sideTarget >= 0 && sideTarget != d.fromSide -> LauncherWindows.swapSides(d.fromSide, sideTarget)
                mainDropBounds.contains(x, y) -> LauncherWindows.tapSide(d.fromSide)
            }
            d.app != null -> when {
                sideTarget >= 0 ->
                    if (state.sides[sideTarget] == null) LauncherWindows.openAppInSide(d.app, sideTarget)
                    else openApp(d.app)
                mainDropBounds.contains(x, y) -> openApp(d.app)
            }
        }
        drag = null
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .onGloballyPositioned { rootOrigin = it.positionInWindow() },
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                // 避开状态栏和底部手势区域。
                .systemBarsPadding()
                .onSizeChanged {
                    availableWidth = it.width
                    availableHeight = it.height
                },
        ) {
            TaskBar(apps, iconPack, iconMask, Modifier.fillMaxWidth().height(taskBarHeight), openApp, onOpenSettings, settings, refreshKey)
            // 系统服务不可用时降级为普通桌面：顶部说明窗口功能不可用。
            if (!shellReady) {
                Text(
                    text = "窗口功能不可用：请启动 Shizuku。在此之前，应用将以全屏方式打开。",
                    color = Color(0xFFFFCC80),
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(NoticeColor)
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                )
            }
            Row(Modifier.fillMaxWidth().weight(1f)) {
                val divider: @Composable () -> Unit = {
                    SideDivider(
                        collapsed = sidesCollapsed,
                        sidesOnLeft = sidesOnLeft,
                        onToggle = {
                            sidesCollapsed = !sidesCollapsed
                            settings.sidesCollapsed = sidesCollapsed
                        },
                        onRatioDelta = { delta ->
                            if (availableWidth > 0) {
                                val change = if (sidesOnLeft) delta else -delta
                                sideRatio = (sideRatio + change / availableWidth).coerceIn(AppSettings.SIDE_RATIO_RANGE)
                            }
                        },
                        onRatioSettled = { settings.sideRatio = sideRatio },
                    )
                }
                if (sidesOnLeft) {
                    SideColumn(sideWidth, sideBounds, drag, onDragStart, onDragMove, { drag?.let(onDrop) }, Modifier.fillMaxHeight())
                    divider()
                    MainArea(apps, iconPack, iconMask, iconSize, indexOnLeft = false, openApp, mainDropBounds, onDragStart, onDragMove, { drag?.let(onDrop) }, Modifier.weight(1f).fillMaxHeight())
                } else {
                    MainArea(apps, iconPack, iconMask, iconSize, indexOnLeft = true, openApp, mainDropBounds, onDragStart, onDragMove, { drag?.let(onDrop) }, Modifier.weight(1f).fillMaxHeight())
                    divider()
                    SideColumn(sideWidth, sideBounds, drag, onDragStart, onDragMove, { drag?.let(onDrop) }, Modifier.fillMaxHeight())
                }
            }
        }
        // 拖拽中的图标跟随手指，半透明显示；不拦截触摸，事件仍由发起拖拽的手势处理。
        drag?.let { d ->
            val iconPx = with(density) { iconSize.dp.toPx() }
            AppIcon(
                component = d.component,
                iconPack = iconPack,
                iconMask = iconMask,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .offset {
                        IntOffset(
                            (d.position.x - rootOrigin.x - iconPx / 2).roundToInt(),
                            (d.position.y - rootOrigin.y - iconPx / 2).roundToInt(),
                        )
                    }
                    .size(iconSize.dp)
                    .alpha(0.85f),
            )
        }
    }

    // 操作失败的提示，显示一次后清除。
    notice?.let { message ->
        LaunchedEffect(message) {
            android.widget.Toast.makeText(context, message, android.widget.Toast.LENGTH_SHORT).show()
            LauncherWindows.clearNotice()
        }
    }

    if (showRestore && pendingRestore != null) {
        AlertDialog(
            onDismissRequest = { showRestore = false },
            title = { Text("恢复上次的窗口组合") },
            text = { Text("上次退出时打开的应用还在记录里，要重新打开它们吗？") },
            confirmButton = {
                TextButton(
                    enabled = apps.isNotEmpty(),
                    onClick = {
                        showRestore = false
                        val byComponent = apps.associateBy { it.component.flattenToString() }
                        LauncherWindows.applyWorkspace(pendingRestore.map { it?.let(byComponent::get) })
                    },
                ) { Text("恢复") }
            },
            dismissButton = { TextButton(onClick = { showRestore = false }) { Text("不了") } },
        )
    }
}

/** 顶部任务栏：固定的应用在前，最近使用的应用在后，可横向滚动；右侧是搜索按钮和更多菜单（组合、设置）。 */
@Composable
private fun TaskBar(
    apps: List<AppEntry>,
    iconPack: String,
    iconMask: IconMask?,
    modifier: Modifier,
    openApp: (AppEntry) -> Unit,
    onOpenSettings: () -> Unit,
    settings: AppSettings,
    refreshKey: Int,
) {
    val context = LocalContext.current
    // 系统桌面（含它的最近任务界面）不出现在任务栏里。
    val homePackage = remember {
        context.packageManager.resolveActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0)
            ?.activityInfo?.packageName
    }
    // 只列出有桌面启动入口的应用，并且始终通过启动入口打开它们。
    // 系统弹出的请求页、权限页等不是应用，不应出现在任务栏里。
    val entries = remember(apps) { apps.associateBy { it.packageName } }
    val byComponent = remember(apps) { apps.associateBy { it.component.flattenToString() } }
    var pinned by remember { mutableStateOf(settings.pinnedApps) }
    var recents by remember { mutableStateOf<List<com.gregg.launchdeck.shell.TaskRecord>>(emptyList()) }
    var menuFor by remember { mutableStateOf<AppEntry?>(null) }
    var menuAnchor by remember { mutableStateOf(IntOffset.Zero) }
    var showSearch by remember { mutableStateOf(false) }
    var showWorkspaces by remember { mutableStateOf(false) }
    var showMore by remember { mutableStateOf(false) }
    var moreAnchor by remember { mutableStateOf(IntOffset.Zero) }

    // 每次回到桌面、每次窗口内容变化后，都重新读取最近任务。
    val taskIds by remember {
        LauncherWindows.state.map { s -> listOf(s.main?.taskId) + s.sides.map { it?.taskId } }
    }.collectAsState(initial = LauncherWindows.state.value.let { s -> listOf(s.main?.taskId) + s.sides.map { it?.taskId } })
    val recentsRevision by remember {
        LauncherWindows.state.map { it.recentsRevision }
    }.collectAsState(initial = LauncherWindows.state.value.recentsRevision)
    LaunchedEffect(refreshKey, taskIds, recentsRevision) { LauncherWindows.recentTasks { recents = it } }

    val pinnedEntries = pinned.mapNotNull { byComponent[it] }
    val pinnedPackages = pinnedEntries.map { it.packageName }.toSet()
    val recentEntries = recents
        .filter { it.packageName in entries && it.packageName != context.packageName && it.packageName != homePackage && it.packageName !in pinnedPackages }
        .distinctBy { it.packageName }
        .mapNotNull { entries[it.packageName] }
    val items = pinnedEntries + recentEntries

    Surface(modifier = modifier, color = BarColor) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                items.forEach { entry ->
                    // 图标的位置只在长按时读取，不用状态保存，避免滚动任务栏时逐帧触发重组。
                    val anchor = remember { IntArray(2) }
                    AppIcon(
                        component = entry.component,
                        iconPack = iconPack,
                        iconMask = iconMask,
                        modifier = Modifier
                            .padding(horizontal = 4.dp)
                            .size(40.dp)
                            .onGloballyPositioned {
                                val bounds = it.boundsInWindow()
                                anchor[0] = bounds.left.roundToInt()
                                anchor[1] = bounds.bottom.roundToInt()
                            }
                            // 无障碍描述用应用名，读屏软件和自动化测试都靠它识别图标。
                            .semantics { contentDescription = entry.packageName }
                            .combinedClickable(
                                onClick = { openApp(entry) },
                                onLongClick = {
                                    menuAnchor = IntOffset(anchor[0], anchor[1])
                                    menuFor = entry
                                },
                            ),
                    )
                }
            }
            TaskBarButton("搜") { showSearch = true }
            val moreButtonAnchor = remember { IntArray(2) }
            Text(
                text = "▾",
                color = Color.White,
                style = MaterialTheme.typography.titleMedium,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .width(28.dp)
                    .height(44.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .onGloballyPositioned {
                        val bounds = it.boundsInWindow()
                        moreButtonAnchor[0] = bounds.left.roundToInt()
                        moreButtonAnchor[1] = bounds.bottom.roundToInt()
                    }
                    .clickable {
                        moreAnchor = IntOffset(moreButtonAnchor[0], moreButtonAnchor[1])
                        showMore = true
                    }
                    .wrapContentHeight(Alignment.CenterVertically),
            )
        }
    }
    menuFor?.let { entry ->
        TaskBarPopup(menuAnchor, onDismiss = { menuFor = null }) {
            val componentKey = entry.component.flattenToString()
            TaskBarMenuItem(if (componentKey in pinned) "取消固定" else "固定到任务栏") {
                menuFor = null
                pinned = if (componentKey in pinned) pinned - componentKey else pinned + componentKey
                settings.pinnedApps = pinned
            }
            TaskBarMenuItem("关闭应用") {
                menuFor = null
                // 先把图标从列表里拿掉，不等后台移除任务完成，点击后立刻消失。
                recents = recents.filter { it.packageName != entry.packageName }
                LauncherWindows.closePackage(entry.packageName)
            }
            TaskBarMenuItem("应用信息") {
                menuFor = null
                openAppInfo(context, entry.packageName)
            }
        }
    }
    if (showMore) {
        TaskBarPopup(moreAnchor, onDismiss = { showMore = false }) {
            TaskBarMenuItem("组合") {
                showMore = false
                showWorkspaces = true
            }
            TaskBarMenuItem("设置") {
                showMore = false
                onOpenSettings()
            }
        }
    }
    if (showSearch) {
        SearchOverlay(apps, iconPack, iconMask, openApp) { showSearch = false }
    }
    if (showWorkspaces) {
        WorkspaceDialog(apps, settings) { showWorkspaces = false }
    }
}

/** 任务栏菜单的宽度。 */
private val MenuWidth = 180.dp
/** 菜单四周留给阴影的边距。 */
private val MenuMargin = 6.dp

/**
 * 任务栏弹出菜单，显示在锚点（图标左下角）下方。
 * 主窗应用是盖在桌面窗口之上的独立任务，桌面的子窗口（普通下拉菜单）会被它挡住，
 * 所以菜单用系统悬浮窗显示，层级高于应用窗口；悬浮窗权限由 shell 服务授予。
 * 权限未就绪（Shizuku 未连接）时退回普通对话框：此时应用全屏打开，不存在遮挡。
 */
@Composable
private fun TaskBarPopup(anchor: IntOffset, onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val context = LocalContext.current
    if (!Settings.canDrawOverlays(context)) {
        Dialog(
            onDismissRequest = onDismiss,
            properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
        ) {
            (LocalView.current.parent as DialogWindowProvider).window.setDimAmount(0f)
            Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { onDismiss() } }) {
                MenuSurface(Modifier.offset { anchor }.width(MenuWidth + MenuMargin * 2), content)
            }
        }
        return
    }
    val view = LocalView.current
    val density = LocalDensity.current
    val currentContent by rememberUpdatedState(content)
    val currentDismiss by rememberUpdatedState(onDismiss)
    DisposableEffect(anchor) {
        val composeView = ComposeView(context).apply {
            setContent {
                MaterialTheme(colorScheme = darkColorScheme()) {
                    MenuSurface(Modifier, currentContent)
                }
            }
        }
        // 点击菜单以外的区域时系统发来 ACTION_OUTSIDE，据此收起菜单。
        // 长按弹出菜单的那次手势，抬起时也会产生 ACTION_OUTSIDE：
        // 按下时间早于菜单显示时间的外部事件一律忽略，否则菜单刚弹出就被收起。
        val shownAt = android.os.SystemClock.uptimeMillis()
        val container = object : FrameLayout(context) {
            override fun dispatchTouchEvent(event: MotionEvent): Boolean {
                if (event.actionMasked == MotionEvent.ACTION_OUTSIDE) {
                    if (event.downTime >= shownAt) currentDismiss()
                    return true
                }
                return super.dispatchTouchEvent(event)
            }
        }
        // 悬浮窗是独立的视图树，Compose 需要的生命周期等所有者必须挂在它的根视图上。
        container.setViewTreeLifecycleOwner(view.findViewTreeLifecycleOwner())
        container.setViewTreeViewModelStoreOwner(view.findViewTreeViewModelStoreOwner())
        container.setViewTreeSavedStateRegistryOwner(view.findViewTreeSavedStateRegistryOwner())
        val margin = with(density) { MenuMargin.roundToPx() }
        val width = with(density) { MenuWidth.roundToPx() } + margin * 2
        container.addView(composeView, FrameLayout.LayoutParams(width, ViewGroup.LayoutParams.WRAP_CONTENT))
        val params = WindowManager.LayoutParams(
            width, ViewGroup.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = (anchor.x - margin).coerceIn(0, maxOf(0, view.rootView.width - width))
            y = anchor.y - margin
        }
        val manager = context.getSystemService(WindowManager::class.java)
        manager.addView(container, params)
        onDispose { manager.removeView(container) }
    }
}

/** 菜单的外观：深色圆角卡片。空白处也吞掉点击，避免误触收起。 */
@Composable
private fun MenuSurface(modifier: Modifier, content: @Composable ColumnScope.() -> Unit) {
    Surface(
        color = Color(0xFF2A2A32),
        shape = RoundedCornerShape(8.dp),
        shadowElevation = MenuMargin,
        modifier = modifier
            .padding(MenuMargin)
            .fillMaxWidth()
            .clickable(interactionSource = null, indication = null, onClick = {}),
    ) {
        Column(Modifier.padding(vertical = 8.dp), content = content)
    }
}

@Composable
private fun TaskBarMenuItem(text: String, onClick: () -> Unit) {
    Text(
        text = text,
        color = Color.White,
        style = MaterialTheme.typography.bodyMedium,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
    )
}

/** 任务栏右侧的文字按钮。 */
@Composable
private fun TaskBarButton(text: String, onClick: () -> Unit) {
    Text(
        text = text,
        color = Color.White,
        style = MaterialTheme.typography.titleMedium,
        textAlign = TextAlign.Center,
        modifier = Modifier
            .size(44.dp)
            .clip(CircleShape)
            .clickable(onClick = onClick)
            .wrapContentHeight(Alignment.CenterVertically),
    )
}

/** 打开系统的应用详情页。 */
private fun openAppInfo(context: android.content.Context, packageName: String) {
    runCatching {
        context.startActivity(
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }
}

/** 桌面图标长按菜单：应用的快捷方式（微信扫一扫等）、应用信息、卸载。 */
@Composable
private fun AppContextMenu(app: AppEntry, expanded: Boolean, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val launcherApps = remember {
        context.getSystemService(android.content.Context.LAUNCHER_APPS_SERVICE) as LauncherApps
    }
    var shortcuts by remember { mutableStateOf<List<android.content.pm.ShortcutInfo>>(emptyList()) }
    LaunchedEffect(expanded) {
        if (expanded) {
            shortcuts = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                runCatching {
                    val query = android.content.pm.LauncherApps.ShortcutQuery()
                        .setActivity(app.component)
                        .setQueryFlags(
                            android.content.pm.LauncherApps.ShortcutQuery.FLAG_MATCH_MANIFEST or
                                android.content.pm.LauncherApps.ShortcutQuery.FLAG_MATCH_DYNAMIC,
                        )
                    launcherApps.getShortcuts(query, Process.myUserHandle()) ?: emptyList()
                }.getOrDefault(emptyList())
            }
        }
    }
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss, containerColor = Color(0xFF2A2A32)) {
        shortcuts.forEach { shortcut ->
            DropdownMenuItem(
                text = { Text(shortcut.shortLabel?.toString() ?: shortcut.longLabel?.toString() ?: "", color = Color.White) },
                onClick = {
                    onDismiss()
                    runCatching { launcherApps.startShortcut(shortcut, null, null) }
                        .onFailure { android.widget.Toast.makeText(context, "打开快捷方式失败", android.widget.Toast.LENGTH_SHORT).show() }
                },
            )
        }
        DropdownMenuItem(
            text = { Text("应用信息", color = Color.White) },
            onClick = {
                onDismiss()
                openAppInfo(context, app.packageName)
            },
        )
        DropdownMenuItem(
            text = { Text("卸载", color = Color(0xFFEF9A9A)) },
            onClick = {
                onDismiss()
                runCatching {
                    context.startActivity(
                        Intent(Intent.ACTION_DELETE, Uri.parse("package:${app.packageName}"))
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    )
                }
            },
        )
    }
}

/** 侧窗栏：三个上下排列的侧窗。自己读取侧窗状态，窗口操作不带动其他区域重组。 */
@Composable
private fun SideColumn(
    width: androidx.compose.ui.unit.Dp,
    sideBounds: Array<Rect?>,
    drag: DragInfo?,
    onDragStart: (DragInfo) -> Unit,
    onDragMove: (Offset) -> Unit,
    onDragEnd: () -> Unit,
    modifier: Modifier,
) {
    // 取快照副本：窗口记录里的对象会被原地修改，副本才能按值比较、跳过没变化的侧窗。
    val sides by remember { LauncherWindows.state.map { it.sides.map { s -> s?.copy() } } }
        .collectAsState(initial = LauncherWindows.state.value.sides.map { it?.copy() })
    Column(modifier.width(width)) {
        for (index in 0 until SlotPosition.SIDE_COUNT) {
            SideWindow(sides[index], index, sideBounds, drag, onDragStart, onDragMove, onDragEnd, Modifier.fillMaxWidth().weight(1f))
        }
    }
}

/** 一个侧窗：上方是标题栏，下方是应用画面；画面失效时整块区域提示重新打开。 */
@Composable
private fun SideWindow(
    app: RunningApp?,
    index: Int,
    sideBounds: Array<Rect?>,
    drag: DragInfo?,
    onDragStart: (DragInfo) -> Unit,
    onDragMove: (Offset) -> Unit,
    onDragEnd: () -> Unit,
    modifier: Modifier,
) {
    var areaWidth by remember { mutableIntStateOf(0) }
    var areaHeight by remember { mutableIntStateOf(0) }
    var titleOrigin by remember { mutableStateOf(Offset.Zero) }
    val targeted = drag != null && sideBounds[index]?.contains(drag.position.x.toInt(), drag.position.y.toInt()) == true
    Box(
        modifier = modifier
            .padding(2.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(SideColor)
            .then(if (targeted) Modifier.border(2.dp, DropHighlight, RoundedCornerShape(6.dp)) else Modifier)
            .onGloballyPositioned {
                val b = it.boundsInWindow()
                sideBounds[index] = Rect(b.left.toInt(), b.top.toInt(), b.right.toInt(), b.bottom.toInt())
            },
    ) {
        Column(Modifier.fillMaxSize()) {
            // 标题栏始终占住这一行的高度，应用画面从它下面开始，不会被它遮住。
            // 点按与主窗口互换；长按拖动可与其他侧窗互换或移回主窗口。
            WindowTitle(
                app = app,
                reserveHeight = true,
                onClose = { LauncherWindows.close(SlotPosition.Side(index)) },
                modifier = Modifier
                    .fillMaxWidth()
                    .onGloballyPositioned { titleOrigin = it.positionInWindow() }
                    .pointerInput(app) {
                        iconGestures(
                            onTap = { LauncherWindows.tapSide(index) },
                            onMenu = {},
                            onDragStart = { local ->
                                app?.let { onDragStart(DragInfo(it.component, null, index, titleOrigin + local)) }
                            },
                            onDrag = { local -> onDragMove(titleOrigin + local) },
                            onDragEnd = onDragEnd,
                        )
                    },
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .onSizeChanged {
                        areaWidth = it.width
                        areaHeight = it.height
                    },
            ) {
                // 画面接收端始终存在，这样虚拟屏幕在打开应用之前就已经准备好。
                // 这台手机上，虚拟屏幕的画面按接收端的像素尺寸原样显示，不会自动缩小到显示区域，
                // 所以接收端必须与虚拟屏幕的分辨率一样大，再整体缩小显示在侧窗里。
                val spec = LauncherWindows.displaySpec
                if (areaWidth > 0 && areaHeight > 0 && spec != null) {
                    SideSurface(
                        index, areaWidth, areaHeight, spec.width, spec.height,
                        Modifier.graphicsLayer {
                            scaleX = areaWidth.toFloat() / spec.width
                            scaleY = areaHeight.toFloat() / spec.height
                            transformOrigin = TransformOrigin(0f, 0f)
                        },
                    )
                }
                when {
                    // 没有应用时用不透明的遮罩盖住还没有画面的接收端，中间显示加号：点击把主窗口里的应用移进来。
                    app == null -> Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(EmptySideColor)
                            .clickable { LauncherWindows.moveMainToSide(index) },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "＋",
                            color = Color(0xFF9A9AA6),
                            style = MaterialTheme.typography.displaySmall,
                        )
                    }

                    // 画面失效时提示重新打开。
                    app.stale -> Text(
                        text = "画面已失效\n点击重新打开",
                        color = Color.White,
                        style = MaterialTheme.typography.bodySmall,
                        textAlign = TextAlign.Center,
                        modifier = Modifier
                            .fillMaxSize()
                            .background(EmptySideColor)
                            .clickable { LauncherWindows.tapSide(index) }
                            .wrapContentHeight(Alignment.CenterVertically),
                    )
                }
            }
        }
    }
}

/**
 * 侧窗里的画面接收端。
 * 它随窗口一起合成，位置跟着布局走；本身不设置背景，也不固定尺寸，由虚拟屏幕直接向它输出画面。
 */
@Composable
private fun SideSurface(
    index: Int,
    areaWidth: Int,
    areaHeight: Int,
    surfaceWidth: Int,
    surfaceHeight: Int,
    modifier: Modifier,
) {
    // 布局尺寸就是虚拟屏幕的分辨率，画面整体铺满这个尺寸。
    // 组件本身仍然占满显示区域，把它固定在左上角，由外层的缩放把它缩回显示区域的大小。
    val scaledWidth = surfaceWidth
    val scaledHeight = surfaceHeight
    AndroidView(
        modifier = modifier.layout { measurable, constraints ->
            val placeable = measurable.measure(Constraints.fixed(scaledWidth, scaledHeight))
            layout(constraints.maxWidth, constraints.maxHeight) {
                placeable.placeRelative(0, 0)
            }
        },
        factory = { context ->
            TextureView(context).apply {
                // 画面里可能有透明区域，不能按不透明处理。
                isOpaque = false
                // 侧窗画面每更新一帧都会重绘这个 View，让它声明高帧率偏好，
                // 使侧窗里的滚动和动画在支持高刷新率的设备上按高刷新率合成。
                setRequestedFrameRate(View.REQUESTED_FRAME_RATE_CATEGORY_HIGH)
                var wrapper: android.view.Surface? = null
                surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                    override fun onSurfaceTextureAvailable(surface: SurfaceTexture, width: Int, height: Int) {
                        // 用一个画面对象包住这块画面，交给虚拟屏幕输出。
                        wrapper = android.view.Surface(surface)
                        LauncherWindows.sideSurfaceReady(index, wrapper!!)
                    }

                    override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) {
                        LauncherWindows.sideSurfaceReady(index, wrapper ?: return)
                    }

                    override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean {
                        LauncherWindows.sideSurfaceDestroyed(index)
                        wrapper?.release()
                        wrapper = null
                        // 画面本身由虚拟屏幕使用，这里不主动释放，交给系统回收。
                        return false
                    }

                    override fun onSurfaceTextureUpdated(surface: SurfaceTexture) = Unit
                }
                // 画面区域的触摸转发给侧窗里的应用，让应用可以直接操作。
                setOnTouchListener { view, event ->
                    if (event.actionMasked in TOUCH_ACTIONS) {
                        LauncherWindows.injectTouch(index, event.actionMasked, event.x, event.y, areaWidth, areaHeight)
                    }
                    true
                }
            }
        },
    )
}
private val TOUCH_ACTIONS = setOf(
    MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE, MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL,
)

/** 窗口标题栏：显示应用名，右侧是关闭按钮；没有应用时不显示内容。点按手势由调用方附加。 */
@Composable
private fun WindowTitle(
    app: RunningApp?,
    reserveHeight: Boolean,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // 没有应用时不显示标题栏的内容：主窗口区不留空，侧窗仍然留出同样的高度，保证画面区域的大小不变。
    if (app == null) {
        if (reserveHeight) Spacer(modifier.height(TITLE_HEIGHT))
        return
    }
    Row(
        modifier = modifier
            .height(TITLE_HEIGHT)
            .background(TitleColor)
            .padding(start = 8.dp, end = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = app.label,
            color = Color.White,
            style = MaterialTheme.typography.bodySmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = "✕",
            color = Color.White,
            style = MaterialTheme.typography.bodyLarge,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .size(32.dp)
                .clip(CircleShape)
                .clickable(onClick = onClose)
                .wrapContentHeight(Alignment.CenterVertically),
        )
    }
}

/**
 * 主窗口区：没有应用时显示桌面；有应用时这里留空，
 * 由系统把应用窗口显示在这块区域里标题栏下方的位置。
 */
@Composable
private fun MainArea(
    apps: List<AppEntry>,
    iconPack: String,
    iconMask: IconMask?,
    iconSize: Float,
    indexOnLeft: Boolean,
    openApp: (AppEntry) -> Unit,
    dropBounds: Rect,
    onDragStart: (DragInfo) -> Unit,
    onDragMove: (Offset) -> Unit,
    onDragEnd: () -> Unit,
    modifier: Modifier,
) {
    val app by remember { LauncherWindows.state.map { it.main?.copy() } }
        .collectAsState(initial = LauncherWindows.state.value.main?.copy())
    var area by remember { mutableStateOf(Rect()) }
    val titleHeight = with(LocalDensity.current) { TITLE_HEIGHT.roundToPx() }
    Box(
        modifier = modifier.onGloballyPositioned { coordinates ->
            val bounds = coordinates.boundsInWindow()
            val new = Rect(bounds.left.toInt(), bounds.top.toInt(), bounds.right.toInt(), bounds.bottom.toInt())
            dropBounds.set(new)
            if (new != area) area = new
        },
    ) {
        // 把标题栏下方的范围告知窗口管理，应用窗口就显示在这个范围里。要在打开应用之前就确定下来。
        LaunchedEffect(area) {
            if (area.bottom > area.top + titleHeight) {
                LauncherWindows.setMainBounds(area.left, area.top + titleHeight, area.right, area.bottom)
            }
        }
        if (app == null) {
            Desktop(apps, iconPack, iconMask, iconSize, indexOnLeft, openApp, onDragStart, onDragMove, onDragEnd, Modifier.fillMaxSize())
        }
        WindowTitle(
            app = app,
            reserveHeight = false,
            onClose = { LauncherWindows.close(SlotPosition.Main) },
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth(),
        )
    }
}

/** 桌面：四列应用图标，背景透出系统壁纸；靠屏幕边缘一侧是字母索引条，便于单手操作。图标支持点按、长按菜单和长按拖拽。 */
@Composable
private fun Desktop(
    apps: List<AppEntry>,
    iconPack: String,
    iconMask: IconMask?,
    iconSize: Float,
    indexOnLeft: Boolean,
    openApp: (AppEntry) -> Unit,
    onDragStart: (DragInfo) -> Unit,
    onDragMove: (Offset) -> Unit,
    onDragEnd: () -> Unit,
    modifier: Modifier,
) {
    val gridState = rememberLazyGridState()
    // 字母条只列出当前应用列表中实际出现的首字母，顺序与列表一致。
    val sections = remember(apps) { AlphabetIndex.starts(apps.map { it.section }) }
    var activeLetter by remember { mutableStateOf<String?>(null) }
    // 要定位到的应用索引。手指离开字母条时只清除字母提示，不清除它，
    // 这样最后一次定位（尤其是快速点一下字母时）不会因为提示消失而被打断。
    var targetIndex by remember { mutableIntStateOf(-1) }
    // 定位请求的序号：每次新的按压都加一。连续两次点同一个字母时索引没有变化，
    // 但两次之间可能已经手动滚动到别处，所以仍然要重新定位。
    var targetTick by remember { mutableIntStateOf(0) }
    // 目标变化时立即把对应字母的第一个应用滚到顶部；不用动画，保证跟手。
    LaunchedEffect(targetIndex, targetTick) {
        if (targetIndex >= 0) gridState.scrollToItem(targetIndex)
    }
    Box(modifier) {
        LazyVerticalGrid(
            columns = GridCells.Fixed(4),
            state = gridState,
            modifier = Modifier.fillMaxSize(),
            // 字母条一侧留出它的宽度，避免遮住应用图标。
            contentPadding = PaddingValues(
                start = if (indexOnLeft) 36.dp else 12.dp,
                end = if (indexOnLeft) 12.dp else 36.dp,
                top = 12.dp,
                bottom = 12.dp,
            ),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            items(apps, key = { it.component.flattenToString() }) { app ->
                var menuOpen by remember { mutableStateOf(false) }
                var origin by remember { mutableStateOf(Offset.Zero) }
                Box {
                    // 整列都是点击区域；左右不留内边距，图标最大可以到一列的宽度。
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .fillMaxWidth()
                            .onGloballyPositioned { origin = it.positionInWindow() }
                            .clip(RoundedCornerShape(12.dp))
                            .pointerInput(app) {
                                iconGestures(
                                    onTap = { openApp(app) },
                                    onMenu = { menuOpen = true },
                                    onDragStart = { local -> onDragStart(DragInfo(app.component, app, null, origin + local)) },
                                    onDrag = { local -> onDragMove(origin + local) },
                                    onDragEnd = onDragEnd,
                                )
                            }
                            .padding(vertical = 6.dp),
                    ) {
                        AppIcon(component = app.component, iconPack = iconPack, iconMask = iconMask, modifier = Modifier.size(iconSize.dp))
                        Text(
                            text = app.label,
                            color = Color.White,
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center,
                        )
                    }
                    AppContextMenu(app = app, expanded = menuOpen, onDismiss = { menuOpen = false })
                }
            }
        }
        if (sections.isNotEmpty()) {
            AlphabetBar(
                sections = sections,
                active = activeLetter,
                onLetter = { letter ->
                    // 提示字母为空说明这是一次新的按压，即使目标索引没变也要重新定位。
                    val newPress = letter != null && activeLetter == null
                    activeLetter = letter
                    if (letter != null) {
                        sections.firstOrNull { it.first == letter }?.second?.let { index ->
                            if (newPress || index != targetIndex) {
                                targetIndex = index
                                targetTick++
                            }
                        }
                    }
                },
                modifier = Modifier
                    .align(if (indexOnLeft) Alignment.CenterStart else Alignment.CenterEnd)
                    .padding(vertical = 12.dp)
                    .width(26.dp)
                    .fillMaxHeight(),
            )
            // 当前字母的提示气泡，手指离开后消失。
            activeLetter?.let { letter ->
                Text(
                    text = letter,
                    color = Color.White,
                    style = MaterialTheme.typography.headlineMedium,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .align(if (indexOnLeft) Alignment.CenterStart else Alignment.CenterEnd)
                        .padding(start = if (indexOnLeft) 36.dp else 0.dp, end = if (indexOnLeft) 0.dp else 36.dp)
                        .size(56.dp)
                        .background(Color(0xCC3C3C48), RoundedCornerShape(14.dp))
                        .wrapContentHeight(Alignment.CenterVertically),
                )
            }
        }
    }
}

/** 字母索引条：按下或上下滑动时定位桌面，当前字母高亮显示。 */
@Composable
private fun AlphabetBar(
    sections: List<Pair<String, Int>>,
    active: String?,
    onLetter: (String?) -> Unit,
    modifier: Modifier = Modifier,
) {
    var heightPx by remember { mutableIntStateOf(0) }
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(13.dp))
            .background(Color(0x66000000))
            .onSizeChanged { heightPx = it.height }
            .pointerInput(sections) {
                awaitEachGesture {
                    try {
                        // 按下时立即定位，之后随手指上下移动连续定位。
                        val down = awaitFirstDown()
                        down.consume()
                        onLetter(AlphabetIndex.letterAt(sections, heightPx, down.position.y))
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull() ?: continue
                            if (!change.pressed) break
                            onLetter(AlphabetIndex.letterAt(sections, heightPx, change.position.y))
                            change.consume()
                        }
                    } finally {
                        onLetter(null)
                    }
                }
            },
        verticalArrangement = Arrangement.Center,
    ) {
        sections.forEach { (letter, _) ->
            Text(
                text = letter,
                color = if (letter == active) Color.White else Color(0xB3FFFFFF),
                style = if (letter == active) MaterialTheme.typography.labelMedium else MaterialTheme.typography.labelSmall,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .wrapContentHeight(Alignment.CenterVertically),
            )
        }
    }
}

/** 主窗口与侧窗栏之间的分隔条：点按箭头收起/展开侧窗栏，左右拖动调整侧窗栏宽度。 */
@Composable
private fun SideDivider(
    collapsed: Boolean,
    sidesOnLeft: Boolean,
    onToggle: () -> Unit,
    onRatioDelta: (Float) -> Unit,
    onRatioSettled: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxHeight()
            .width(14.dp)
            .background(if (collapsed) Color(0x44FFFFFF) else Color(0x22FFFFFF))
            .pointerInput(collapsed) {
                if (!collapsed) {
                    detectHorizontalDragGestures(onDragEnd = { onRatioSettled() }) { change, dragAmount ->
                        change.consume()
                        onRatioDelta(dragAmount)
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        // 按钮宽度不超过分隔条，避免溢出压到桌面图标；靠加高来获得足够大的点击区。
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(64.dp)
                .clip(RoundedCornerShape(7.dp))
                .background(Color(0x66FFFFFF))
                .clickable(onClick = onToggle),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = if (sidesOnLeft != collapsed) "‹" else "›",
                color = Color.White,
                style = MaterialTheme.typography.titleMedium,
                textAlign = TextAlign.Center,
            )
        }
    }
}