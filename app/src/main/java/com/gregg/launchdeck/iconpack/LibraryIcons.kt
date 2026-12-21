package com.gregg.launchdeck.iconpack

import android.content.Context
import android.content.ComponentName
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import java.io.File

/**
 * 系统图标库（realme/OPPO）。
 *
 * 主题没有收录的应用，系统桌面使用图标库为它准备的图标，保存在 /data/oplus/uxicons/<包名>/ 下：
 * 用 recbg.png（背景）和 recfg.png（前景）叠加，再裁成系统统一的形状。
 * 用户在启动器里另选了遮罩时不在这里裁剪，由调用方统一裁成所选形状。
 * 电话应用包里的“拨号”是单独的入口，图标库为它准备的文件以 dialer_ 开头。
 * 图标库没有收录时返回 null，由调用方使用应用原图标。
 *
 * 所有方法都会读取图片，必须在后台线程调用。
 */
class LibraryIcons(private val context: Context) {

    /** 结果缓存，键是“包名/入口类名”加是否裁剪；值为 null 表示图标库没有收录。 */
    private val icons = HashMap<String, Drawable?>()

    /**
     * 返回图标库给应用入口准备的图标；没有收录或读取失败时返回 null。
     * [clip] 为 true 时裁成系统桌面当前的形状，为 false 时保留完整方形。
     */
    @Synchronized
    fun loadIcon(component: ComponentName, clip: Boolean): Drawable? {
        val key = "${component.packageName}/${component.className}${if (clip) "" else "|未裁剪"}"
        icons[key]?.let { return it }
        if (icons.containsKey(key)) return null
        val icon = runCatching { createIcon(component, clip) }.getOrNull()
        icons[key] = icon
        return icon
    }

    private fun createIcon(component: ComponentName, clip: Boolean): Drawable? {
        val directory = File(DIRECTORY, component.packageName)
        val prefix = if (component.className.contains("Dialtacts")) "dialer_" else ""

        val background = File(directory, "${prefix}recbg.png")
        val foreground = File(directory, "${prefix}recfg.png")
        if (!background.isFile || !foreground.isFile) return null
        // 背景只解码一次：它的边长就是合成尺寸，前景按它缩放。
        val back = decode(background, null) ?: return null
        val size = back.width.takeIf { it > 0 } ?: return null
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawBitmap(back, 0f, 0f, null)
        canvas.drawBitmap(decode(foreground, size) ?: return null, 0f, 0f, null)
        // 系统桌面把图标裁成统一的形状，这里用同一个形状裁剪。
        val paint = Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN) }
        if (clip) SystemIconShape.mask(context, size)?.let { canvas.drawBitmap(it, 0f, 0f, paint) }
        // 不传入资源对象，避免位图按屏幕密度再次放大。
        return BitmapDrawable(null, bitmap)
    }

    /** 读取图片并缩放到指定边长；size 为 null 时保持原尺寸。 */
    private fun decode(file: File, size: Int?): Bitmap? {
        val bitmap = BitmapFactory.decodeFile(file.path) ?: return null
        if (size == null || bitmap.width == size) return bitmap
        val scaled = Bitmap.createScaledBitmap(bitmap, size, size, true)
        bitmap.recycle()
        return scaled
    }

    companion object {
        /** 系统保存图标库的目录。 */
        private const val DIRECTORY = "/data/oplus/uxicons"
    }
}
