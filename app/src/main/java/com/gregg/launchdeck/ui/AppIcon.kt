package com.gregg.launchdeck.ui

import android.content.ComponentName
import android.content.Context
import android.graphics.drawable.Drawable
import androidx.compose.foundation.Image
import androidx.compose.runtime.Composable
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
import com.gregg.launchdeck.iconpack.IconPackInfo
import com.gregg.launchdeck.iconpack.IconPackManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 图标相关的入口，整个应用共用一个图标包管理器。 */
object AppIcons {

    private var manager: IconPackManager? = null

    private fun obtain(context: Context): IconPackManager =
        manager ?: IconPackManager(context.applicationContext).also { manager = it }

    /** 列出已安装的图标包，在后台线程执行。 */
    suspend fun listIconPacks(context: Context): List<IconPackInfo> =
        withContext(Dispatchers.IO) { obtain(context).listIconPacks() }

    /** 取某个组件应显示的图标：有图标包且能对应上时用图标包的图标，否则用原图标。 */
    @Composable
    fun rememberIcon(component: ComponentName, iconPack: String): State<Drawable?> {
        val context = LocalContext.current
        return produceState<Drawable?>(initialValue = null, component, iconPack) {
            value = withContext(Dispatchers.IO) {
                runCatching {
                    val original = context.packageManager.getActivityIcon(component)
                    obtain(context).loadIcon(original, component.packageName, component.className, iconPack.ifEmpty { null })
                }.getOrNull()
            }
        }
    }
}

/** 图标加载完成之前使用的透明占位：只占住尺寸，不绘制内容。 */
private val IconPlaceholder = ColorPainter(Color.Transparent)

/** 显示一个应用的图标。 */
@Composable
fun AppIcon(component: ComponentName, iconPack: String, modifier: Modifier = Modifier) {
    val icon by AppIcons.rememberIcon(component, iconPack)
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