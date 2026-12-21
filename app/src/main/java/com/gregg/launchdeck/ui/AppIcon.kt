package com.gregg.launchdeck.ui

import android.content.ComponentName
import android.content.Context
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.State
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.painter.ColorPainter
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.LayoutDirection
import com.gregg.launchdeck.iconpack.IconMask
import com.gregg.launchdeck.iconpack.IconPackInfo
import com.gregg.launchdeck.iconpack.IconPackManager
import com.gregg.launchdeck.iconpack.LibraryIcons
import com.gregg.launchdeck.iconpack.SystemIconShape
import com.gregg.launchdeck.iconpack.SystemIconMode
import com.gregg.launchdeck.iconpack.ThemeIcons
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 图标相关的入口，整个应用共用一个图标包管理器和一份系统图标缓存。 */
object AppIcons {

    private var manager: IconPackManager? = null

    private fun obtain(context: Context): IconPackManager =
        manager ?: IconPackManager(context.applicationContext).also { manager = it }

    /** 列出已安装的图标包，在后台线程执行。 */
    suspend fun listIconPacks(context: Context): List<IconPackInfo> =
        withContext(Dispatchers.IO) { obtain(context).listIconPacks() }

    private val themeIcons = ThemeIcons()
    private var libraryIcons: LibraryIcons? = null

    private fun libraryIcons(context: Context): LibraryIcons =
        libraryIcons ?: LibraryIcons(context.applicationContext).also { libraryIcons = it }

    /** 图标位图的边长（像素）：桌面图标显示为 56dp，在 560dpi 的屏幕上约 196 像素，留出余量。 */
    private const val ICON_SIZE = 240

    /**
     * 最终显示图标的缓存。桌面滚动时图标离开屏幕再回来，直接命中这里，
     * 不再重新跨进程取图标、重新裁剪遮罩。键包含图标包、遮罩和系统图标版本号，
     * 任何一项变化都自然换键，旧结果由容量上限自动挤出。
     */
    private val finalIcons = LruCache<String, Drawable>(160)

    private val lock = Any()
    private val mainHandler = Handler(Looper.getMainLooper())

    /** 系统桌面当前使用的 APK 图标包；每次回到桌面前重新读取。 */
    private var systemIconPack: String? = null
    private var systemIconPackRead = false

    /** 上次回到桌面时系统桌面的图标方式。 */
    private var systemIconKey: String? = null

    /** 系统桌面的图标方式每变化一次就加一，让桌面上已经显示的图标重新加载。 */
    private val systemIconVersion = mutableIntStateOf(0)

    /**
     * 回到桌面时调用（在后台线程）：重新读取系统桌面的图标方式；
     * 与上次不同（更换了图标包、图标主题或图标形状）时，让桌面上的图标重新加载。
     */
    fun refreshSystemIconPack(context: Context) {
        SystemIconShape.reset()
        libraryIcons = null
        val key = runCatching { SystemIconMode.describe(context.applicationContext) }.getOrDefault("")
        val changed = synchronized(lock) {
            systemIconPackRead = false
            val previous = systemIconKey
            systemIconKey = key
            previous != null && previous != key
        }
        if (changed) mainHandler.post { systemIconVersion.intValue++ }
    }

    private fun systemIconPack(): String? = synchronized(lock) {
        if (!systemIconPackRead) {
            systemIconPack = SystemIconMode.iconPackInUse()
            systemIconPackRead = true
        }
        systemIconPack
    }

    /**
     * 取某个组件应显示的图标。选择了图标包时用图标包的图标。
     * 没有选择时与系统桌面保持一致：系统桌面在使用 APK 图标包时，用图标包里对应的图标，
     * 并像系统桌面那样把图标裁成系统当前设置的形状；
     * 其余情况依次使用图标主题、系统图标库里的图标，都没有时用应用原图标。
     * 用户在设置里选择了遮罩形状（[iconMask] 不为 null）时，取到的图标统一裁成该形状。
     */
    @Composable
    fun rememberIcon(component: ComponentName, iconPack: String, iconMask: IconMask?): State<Drawable?> {
        val context = LocalContext.current
        val version = systemIconVersion.intValue
        val key = "${component.flattenToString()}|$iconPack|${iconMask?.key}|$version"
        return produceState<Drawable?>(initialValue = finalIcons.get(key), component, iconPack, iconMask, version) {
            // 键变化（如任务栏排序变化换了组件）时 produceState 会保留旧图标，
            // 必须先按新键重取缓存，否则图标永远停留在上一个组件。
            value = finalIcons.get(key)
            if (value != null) return@produceState
            value = withContext(Dispatchers.IO) {
                runCatching {
                    val original = context.packageManager.getActivityIcon(component)
                    val icon = if (iconPack.isNotEmpty()) {
                        obtain(context).loadIcon(original, component.packageName, component.className, iconPack)
                    } else {
                        systemIcon(context, component, original, iconMask)
                    }
                    val result = if (iconMask == null) icon else BitmapDrawable(null, iconMask.clip(icon, ICON_SIZE))
                    finalIcons.put(key, result)
                    result
                }.getOrNull()
            }
        }
    }

    /** 没有选择图标包时的图标，与系统桌面的做法相同。 */
    private fun systemIcon(context: Context, component: ComponentName, original: Drawable, iconMask: IconMask?): Drawable {
        val systemPack = systemIconPack()
            // 主题没有收录的应用用系统图标库里的图标；另选了遮罩时保留完整方形，之后统一裁剪。
            ?: return themeIcons.loadIcon(component)
                ?: libraryIcons(context).loadIcon(component, clip = iconMask == null)
                ?: original
        val icon = obtain(context).loadIcon(original, component.packageName, component.className, systemPack, strict = true)
        // 系统桌面会把图标统一裁成系统当前设置的形状；另选了遮罩时改用所选形状。
        return if (iconMask == null) BitmapDrawable(null, SystemIconShape.clip(context, icon, ICON_SIZE)) else icon
    }
}

/** 图标加载完成之前使用的透明占位：只占住尺寸，不绘制内容。 */
private val IconPlaceholder = ColorPainter(Color.Transparent)

/** 显示一个应用的图标。 */
@Composable
fun AppIcon(component: ComponentName, iconPack: String, iconMask: IconMask?, modifier: Modifier = Modifier) {
    val icon by AppIcons.rememberIcon(component, iconPack, iconMask)
    val painter = remember(icon) { icon?.let { DrawablePainter(it) } }
    // 图标在后台线程加载。加载完成之前也要占住同样的尺寸：否则应用刚出现时只有文字那么高，
    // 图标到达后高度变化，桌面的位置会跟着跳动，按字母定位也会因此偏掉几行。
    Image(painter = painter ?: IconPlaceholder, contentDescription = null, modifier = modifier)
}

/** 直接绘制系统给出的图标对象，图标可能是多层组成的，不能当作单张图片处理。 */
class DrawablePainter(private val drawable: Drawable) : Painter() {

    override val intrinsicSize: Size
        get() = Size(
            drawable.intrinsicWidth.takeIf { it > 0 }?.toFloat() ?: 192f,
            drawable.intrinsicHeight.takeIf { it > 0 }?.toFloat() ?: 192f,
        )

    override fun DrawScope.onDraw() {
        drawable.setBounds(0, 0, size.width.toInt(), size.height.toInt())
        drawable.draw(drawContext.canvas.nativeCanvas)
    }
}