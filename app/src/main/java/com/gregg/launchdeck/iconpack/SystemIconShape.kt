package com.gregg.launchdeck.iconpack

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.provider.Settings
import android.util.Log
import org.json.JSONObject

/**
 * 系统桌面当前使用的图标形状（realme/OPPO）。
 *
 * 系统桌面会把所有图标统一裁成系统当前设置的形状。形状是用系统框架里的平滑圆角方法画出来的，
 * 圆角与平滑程度的参数记录在系统设置里。这里用同一个方法、同样的参数画出形状，再把图标裁成它。
 * 使用 APK 图标包时接近圆形，使用图标主题时是圆角方形，两种形状的参数都在同一份系统设置里。
 *
 * 所有方法都会访问系统设置，必须在后台线程调用。
 */
object SystemIconShape {

    private const val TAG = "LaunchDeckIconShape"
    private const val CONFIG_SETTING = "com.oplus.icons.icon_config"

    /** 系统桌面画形状时使用的大小；形状会被拉伸到图标的实际大小。 */
    private const val SHAPE_SIZE = 150f

    /** 形状参数：圆角半径和平滑程度。 */
    private data class Corner(val radius: Float, val weight: Float)

    /** 两种平滑圆角的画法：系统全局的平滑圆角开关打开时用后一种。 */
    private class Shape(val normal: Corner, val smooth: Corner, val fullSmooth: Boolean)

    private var shape: Pair<Path, RectF>? = null
    private var attempted = false

    /** 最近一次画出的遮罩：同一尺寸下所有图标共用，不必每个图标重画一遍。 */
    private var cachedMask: Pair<Int, Bitmap>? = null

    /** 系统的图标方式变化后调用：丢弃已取到的形状，下次重新计算。 */
    @Synchronized
    fun reset() {
        shape = null
        attempted = false
        cachedMask = null
    }

    /** 把图标裁成系统桌面当前使用的形状，返回边长为 [size] 像素的位图；取不到形状时保留原来的轮廓。 */
    @Synchronized
    fun clip(context: Context, drawable: Drawable, size: Int): Bitmap {
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        drawable.setBounds(0, 0, size, size)
        drawable.draw(Canvas(bitmap))
        val mask = mask(context, size) ?: return bitmap
        val paint = Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN) }
        Canvas(bitmap).drawBitmap(mask, 0f, 0f, paint)
        return bitmap
    }

    /** 系统桌面当前形状的遮罩：形状范围内不透明，其余透明；取不到形状时返回 null。 */
    @Synchronized
    fun mask(context: Context, size: Int): Bitmap? {
        cachedMask?.takeIf { it.first == size }?.let { return it.second }
        val (path, bounds) = currentShape(context) ?: return null
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.save()
        canvas.translate(-bounds.left, -bounds.top)
        canvas.scale(size / bounds.width(), size / bounds.height())
        canvas.drawPath(path, Paint().apply { color = Color.WHITE; isAntiAlias = true })
        canvas.restore()
        cachedMask = size to bitmap
        return bitmap
    }

    private fun currentShape(context: Context): Pair<Path, RectF>? {
        shape?.let { return it }
        if (attempted) return null
        attempted = true
        shape = runCatching {
            val config = JSONObject(Settings.Secure.getString(context.contentResolver, CONFIG_SETTING) ?: "{}")
            val shape = Shape(
                normal = Corner(config.number("smooth_corner", 30f), config.number("smooth_weight", 0.99f)),
                smooth = Corner(config.number("smooth_corner_g2", 53.57143f), config.number("smooth_weight_g2", 3f)),
                fullSmooth = isFullSmoothOn(),
            )
            // 系统桌面使用 APK 图标包时：全局平滑圆角打开用后一组参数（接近圆形），否则用前一组；
            // 使用图标主题时用前一组参数（圆角方形）。
            val round = SystemIconMode.iconPackInUse() != null && shape.fullSmooth
            val corner = if (round) shape.smooth else shape.normal
            val path = if (round) {
                smoothPath(adapter = true, corner) ?: smoothPath(adapter = false, corner)
            } else {
                smoothPath(adapter = false, corner) ?: smoothPath(adapter = true, corner)
            }
            path ?: throw IllegalStateException("系统框架没有提供平滑圆角的方法")
            val bounds = RectF()
            path.computeBounds(bounds, true)
            if (bounds.isEmpty) throw IllegalStateException("图标形状的范围为空")
            Log.i(TAG, "已取得系统桌面的图标形状：$corner，接近圆形=$round")
            path to bounds
        }.onFailure { Log.w(TAG, "无法取得系统桌面的图标形状", it) }.getOrNull()
        return shape
    }

    /** 系统全局的“平滑圆角”是否打开。 */
    private fun isFullSmoothOn(): Boolean = runCatching {
        Class.forName("com.oplus.view.OplusSmoothRoundedManager").getMethod("isFullSmoothOn").invoke(null) as Boolean
    }.getOrDefault(false)

    private fun JSONObject.number(name: String, default: Float): Float = optDouble(name, default.toDouble()).toFloat()

    /** 用系统框架的平滑圆角方法画一个与系统桌面相同大小的圆角形状。 */
    private fun smoothPath(adapter: Boolean, corner: Corner): Path? = runCatching {
        val path = Path()
        val type = Float::class.javaPrimitiveType!!
        val method = if (adapter) {
            val owner = Class.forName("com.oplus.graphics.OplusPathAdapter")
            val style = owner.getField("NEW_PATH_SMOOTH").getInt(null)
            val target = owner.getDeclaredConstructor(Path::class.java, Integer::class.javaPrimitiveType)
                .apply { isAccessible = true }.newInstance(path, style)
            owner.getDeclaredMethod(
                "addSmoothRoundRect",
                type, type, type, type, type, type, type, Path.Direction::class.java,
            ).apply { isAccessible = true } to target
        } else {
            val owner = Class.forName("com.oplus.graphics.OplusPath")
            val target = owner.getDeclaredConstructor(Path::class.java).apply { isAccessible = true }.newInstance(path)
            owner.getDeclaredMethod(
                "addSmoothRoundRect",
                type, type, type, type, type, type, type, Path.Direction::class.java,
            ).apply { isAccessible = true } to target
        }
        method.first.invoke(
            method.second, 0f, 0f, SHAPE_SIZE, SHAPE_SIZE, corner.radius, corner.radius, corner.weight, Path.Direction.CW,
        )
        path
    }.getOrNull()
}
