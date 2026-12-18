package com.gregg.launchdeck.ui

import android.content.ComponentName
import android.content.Intent
import android.graphics.Rect
import android.view.MotionEvent
import android.graphics.SurfaceTexture
import android.view.TextureView
import android.view.View
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.gregg.launchdeck.apps.AppCatalog
import com.gregg.launchdeck.apps.AppEntry
import com.gregg.launchdeck.shell.TaskRecord
import com.gregg.launchdeck.window.LauncherWindows
import com.gregg.launchdeck.window.RunningApp
import com.gregg.launchdeck.window.SlotPosition
import com.gregg.launchdeck.window.WindowState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 顶部任务栏高度占可用高度的比例。 */
private const val TASK_BAR_RATIO = 0.08f

/** 侧窗栏宽度占可用宽度的比例。 */
private const val SIDE_COLUMN_RATIO = 0.24f

/** 最近任务栏最多显示的应用数。 */
private const val MAX_RECENT = 8

/** 窗口标题栏的高度。 */
private val TITLE_HEIGHT = 36.dp

private val BarColor = Color(0xCC202028)
private val SideColor = Color(0xCC26262E)
/** 空侧窗的遮盖色：不透明，避免上一次画面的残影透出来。 */
private val EmptySideColor = Color(0xFF26262E)
private val TitleColor = Color(0xE6303038)
private val NoticeColor = Color(0xCC4E342E)

/** 启动器主界面：顶部任务栏，下方是主窗口区和三个侧窗。 */
@Composable
fun LauncherScreen(
    sidesOnLeft: Boolean,
    iconPack: String,
    refreshKey: Int,
    onOpenSettings: () -> Unit,
) {
    val state by LauncherWindows.state.collectAsState()
    val context = LocalContext.current
    // 打开应用：系统服务可用时按窗口规则打开，否则降级为普通的全屏打开。
    val openApp: (AppEntry) -> Unit = { app ->
        if (state.shellReady) {
            LauncherWindows.openApp(app)
        } else {
            val launcherApps = context.getSystemService(android.content.Context.LAUNCHER_APPS_SERVICE) as android.content.pm.LauncherApps
            runCatching {
                launcherApps.startMainActivity(app.component, android.os.Process.myUserHandle(), null, null)
            }.onFailure { android.widget.Toast.makeText(context, "打开 ${app.label} 失败", android.widget.Toast.LENGTH_SHORT).show() }
        }
    }
    var availableHeight by remember { mutableIntStateOf(0) }
    var availableWidth by remember { mutableIntStateOf(0) }
    var apps by remember { mutableStateOf<List<AppEntry>>(emptyList()) }
    var recents by remember { mutableStateOf<List<TaskRecord>>(emptyList()) }

    LaunchedEffect(Unit) { apps = withContext(Dispatchers.IO) { AppCatalog.load(context) } }
    // 每次回到桌面、每次窗口内容变化后，都重新读取最近任务。
    LaunchedEffect(refreshKey, state.main?.taskId, state.sides.map { it?.taskId }) {
        LauncherWindows.recentTasks { recents = it }
    }

    // 主窗口有应用时，返回键用来关闭它并回到桌面。
    BackHandler(enabled = state.main != null) { LauncherWindows.close(SlotPosition.Main) }

    // 按比例算出的是像素数，要换算成密度无关像素再交给布局。
    val density = LocalDensity.current
    val taskBarHeight = with(density) { (availableHeight * TASK_BAR_RATIO).toInt().toDp() }
    val sideWidth = with(density) { (availableWidth * SIDE_COLUMN_RATIO).toInt().toDp() }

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
        TaskBar(recents, apps, iconPack, Modifier.fillMaxWidth().height(taskBarHeight), openApp, onOpenSettings)
        // 系统服务不可用时降级为普通桌面：顶部说明窗口功能不可用。
        if (!state.shellReady) {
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
            val sideColumn: @Composable (Modifier) -> Unit = { SideColumn(state, sideWidth, it) }
            val mainArea: @Composable (Modifier) -> Unit = { MainArea(state, apps, iconPack, openApp, it) }
            if (sidesOnLeft) {
                sideColumn(Modifier.fillMaxHeight())
                mainArea(Modifier.weight(1f).fillMaxHeight())
            } else {
                mainArea(Modifier.weight(1f).fillMaxHeight())
                sideColumn(Modifier.fillMaxHeight())
            }
        }
    }

    // 操作失败的提示，显示一次后清除。
    state.notice?.let { notice ->
        LaunchedEffect(notice) {
            android.widget.Toast.makeText(context, notice, android.widget.Toast.LENGTH_SHORT).show()
            LauncherWindows.clearNotice()
        }
    }
}

/** 顶部任务栏：最近使用的应用图标，最右侧是设置按钮。 */
@Composable
private fun TaskBar(
    recents: List<TaskRecord>,
    apps: List<AppEntry>,
    iconPack: String,
    modifier: Modifier,
    openApp: (AppEntry) -> Unit,
    onOpenSettings: () -> Unit,
) {
    val context = LocalContext.current
    // 系统桌面（含它的最近任务界面）不出现在任务栏里。
    val homePackage = remember {
        context.packageManager.resolveActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0)
            ?.activityInfo?.packageName
    }
    // 只列出有桌面启动入口的应用，并且始终通过启动入口打开它们。
    // 系统弹出的请求页、权限页等不是应用，不应出现在任务栏里。
    val entries = apps.associateBy { it.packageName }
    val items = recents
        .filter { it.packageName in entries && it.packageName != context.packageName && it.packageName != homePackage }
        .distinctBy { it.packageName }
        .take(MAX_RECENT)
    Surface(modifier = modifier, color = BarColor) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            items.forEach { task ->
                val entry = entries[task.packageName] ?: return@forEach
                val component = entry.component
                AppIcon(
                    component = component,
                    iconPack = iconPack,
                    modifier = Modifier
                        .padding(horizontal = 4.dp)
                        .size(40.dp)
                        // 无障碍描述用应用名，读屏软件和自动化测试都靠它识别图标。
                        .semantics { contentDescription = task.packageName }
                        .clickable {
                            openApp(entry)
                        },
                )
            }
            Spacer(Modifier.weight(1f))
            Text(
                text = "⚙",
                color = Color.White,
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .clickable(onClick = onOpenSettings)
                    .wrapContentHeight(Alignment.CenterVertically),
            )
        }
    }
}

/** 侧窗栏：三个上下排列的侧窗。 */
@Composable
private fun SideColumn(state: WindowState, width: androidx.compose.ui.unit.Dp, modifier: Modifier) {
    Column(modifier = modifier.width(width)) {
        for (index in 0 until SlotPosition.SIDE_COUNT) {
            SideWindow(state, index, Modifier.fillMaxWidth().weight(1f))
        }
    }
}

/** 一个侧窗：上方是标题栏，下方是应用画面；画面失效时整块区域提示重新打开。 */
@Composable
private fun SideWindow(state: WindowState, index: Int, modifier: Modifier) {
    val app = state.sides[index]
    var areaWidth by remember { mutableIntStateOf(0) }
    var areaHeight by remember { mutableIntStateOf(0) }
    Box(
        modifier = modifier
            .padding(2.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(SideColor),
    ) {
        Column(Modifier.fillMaxSize()) {
            // 标题栏始终占住这一行的高度，应用画面从它下面开始，不会被它遮住。
            WindowTitle(
                app = app,
                reserveHeight = true,
                // 点击侧窗的标题栏：与主窗口互换。
                onClick = { LauncherWindows.tapSide(index) },
                onClose = { LauncherWindows.close(SlotPosition.Side(index)) },
                modifier = Modifier.fillMaxWidth(),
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
                // 它的实际尺寸是这块区域的两倍，再整体缩小显示：系统不会替我们把画面缩小，
                // 必须这样做才能既完整又清晰。
                if (areaWidth > 0 && areaHeight > 0) {
                    SideSurface(
                        index, areaWidth, areaHeight,
                        Modifier.graphicsLayer {
                            scaleX = 1f / LauncherWindows.DISPLAY_SCALE
                            scaleY = 1f / LauncherWindows.DISPLAY_SCALE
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
private fun SideSurface(index: Int, areaWidth: Int, areaHeight: Int, modifier: Modifier) {
    // 布局尺寸取显示区域的两倍，虚拟屏幕的画面会整体铺满这个尺寸。
    // 组件本身仍然占满显示区域，把它固定在左上角，由外层的缩放把它缩回显示区域的大小。
    val scaledWidth = areaWidth * LauncherWindows.DISPLAY_SCALE
    val scaledHeight = areaHeight * LauncherWindows.DISPLAY_SCALE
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
                        LauncherWindows.injectTouch(index, event.actionMasked, event.x, event.y, view.width, view.height)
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

/** 窗口标题栏：显示应用名，右侧是关闭按钮；没有应用时不显示内容。 */
@Composable
private fun WindowTitle(
    app: RunningApp?,
    reserveHeight: Boolean,
    onClick: () -> Unit,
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
            .clickable(onClick = onClick)
            .padding(start = 8.dp, end = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = app?.label.orEmpty(),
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
    state: WindowState,
    apps: List<AppEntry>,
    iconPack: String,
    openApp: (AppEntry) -> Unit,
    modifier: Modifier,
) {
    var area by remember { mutableStateOf(Rect()) }
    val titleHeight = with(LocalDensity.current) { TITLE_HEIGHT.roundToPx() }
    Box(
        modifier = modifier.onGloballyPositioned { coordinates ->
            val bounds = coordinates.boundsInWindow()
            area = Rect(bounds.left.toInt(), bounds.top.toInt(), bounds.right.toInt(), bounds.bottom.toInt())
        },
    ) {
        // 把标题栏下方的范围告知窗口管理，应用窗口就显示在这个范围里。要在打开应用之前就确定下来。
        LaunchedEffect(area) {
            if (area.bottom > area.top + titleHeight) {
                LauncherWindows.setMainBounds(area.left, area.top + titleHeight, area.right, area.bottom)
            }
        }
        if (state.main == null) {
            Desktop(apps, iconPack, openApp, Modifier.fillMaxSize())
        }
        WindowTitle(
            app = state.main,
            reserveHeight = false,
            onClick = {},
            onClose = { LauncherWindows.close(SlotPosition.Main) },
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth(),
        )
    }
}

/** 桌面：四列应用图标，背景透出系统壁纸。 */
@Composable
private fun Desktop(apps: List<AppEntry>, iconPack: String, openApp: (AppEntry) -> Unit, modifier: Modifier) {
    LazyVerticalGrid(
        columns = GridCells.Fixed(4),
        modifier = modifier,
        contentPadding = PaddingValues(12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        items(apps, key = { it.component.flattenToString() }) { app ->
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .clickable { openApp(app) }
                    .padding(6.dp),
            ) {
                AppIcon(component = app.component, iconPack = iconPack, modifier = Modifier.size(56.dp))
                Text(
                    text = app.label,
                    color = Color.White,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}