package com.gregg.launchdeck.iconpack

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.graphics.drawable.Drawable
import kotlin.math.hypot

/**
 * 用户可以在设置里选择的图标遮罩形状。
 * 选择后，桌面上取到的图标（图标包、图标主题、系统图标库或应用原图标）统一裁成这个形状；
 * 没有选择时跟随系统桌面，由各取图途径按系统桌面的做法处理。
 */
enum class IconMask(val key: String, val label: String) {

    Square("square", "方形"),
    Rounded("rounded", "圆角矩形"),
    Oval("oval", "椭圆形（One UI 风格）"),
    Circle("circle", "圆形");

    companion object {
        /** 形状按 150×150 绘制，再拉伸到图标的实际大小；与系统桌面的图标遮罩使用同一坐标系。 */
        private const val SIZE = 150f

        /** 圆角矩形的圆角半径占边长的比例，与系统默认的圆角参数（30/150）相同。 */
        private const val ROUNDED_RADIUS = 30f / SIZE

        /** 按保存时的键取回形状；键为空或不认识时返回 null，表示跟随系统桌面。 */
        fun fromKey(key: String?): IconMask? = entries.firstOrNull { it.key == key }

        /** 像素的不透明程度达到这个值就当作不透明。 */
        private const val OPAQUE = 250
    }

    /** 所选形状的轮廓，按 150×150 的坐标系绘制。 */
    fun path(): Path = when (this) {
            Square -> Path().apply { addRect(0f, 0f, SIZE, SIZE, Path.Direction.CW) }
            Rounded -> Path().apply {
                val radius = SIZE * ROUNDED_RADIUS
                addRoundRect(RectF(0f, 0f, SIZE, SIZE), radius, radius, Path.Direction.CW)
            }
            // 四边略向外鼓、圆角平滑过渡的超椭圆，即三星 One UI 图标的那种形状。
            // 各点坐标取自系统桌面内置的同一种遮罩。
            Oval -> Path().apply {
                moveTo(16.99f, 17.26f)
                cubicTo(31.45f, 2.80f, 51.24f, 0.26f, 75f, 0.26f)
                cubicTo(99.93f, 0.26f, 119.10f, 3.40f, 133.01f, 17.26f)
                cubicTo(146.89f, 31.10f, 150f, 50.66f, 150f, 75.26f)
                cubicTo(150f, 99.86f, 146.69f, 119.60f, 133.01f, 133.28f)
                cubicTo(119.33f, 146.96f, 98.43f, 150.26f, 75f, 150.26f)
                cubicTo(51.57f, 150.26f, 31.84f, 148.13f, 16.99f, 133.28f)
                cubicTo(2.14f, 118.43f, 0f, 97.85f, 0f, 75.26f)
                cubicTo(0f, 52.67f, 2.53f, 31.72f, 16.99f, 17.26f)
                close()
            }
            Circle -> Path().apply { addOval(RectF(0f, 0f, SIZE, SIZE), Path.Direction.CW) }
        }

    /** 把图标裁成所选形状，返回边长为 [size] 像素的位图。 */
    fun clip(drawable: Drawable, size: Int): Bitmap {
        val path = path()
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        drawable.setBounds(0, 0, size, size)
        drawable.draw(Canvas(bitmap))
        fillCorners(bitmap)
        val mask = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(mask)
        canvas.scale(size / SIZE, size / SIZE)
        canvas.drawPath(path, Paint().apply { color = Color.WHITE; isAntiAlias = true })
        Canvas(bitmap).drawBitmap(mask, 0f, 0f, Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN) })
        return bitmap
    }

    /**
     * 用边缘的颜色补齐图标透明的四角。
     * 很多图标的四角是透明的（例如圆形的图标包图标和应用原图标），而遮罩只能裁掉、不能补上，
     * 直接裁成方形或圆角矩形时四角仍然是透明的。这里把每个透明像素换成“从图标中心指向它”的
     * 方向上最先遇到的不透明像素的颜色，相当于把图标边缘的颜色沿半径方向延伸出去。
     */
    private fun fillCorners(bitmap: Bitmap) {
        val width = bitmap.width
        val height = bitmap.height
        val pixels = IntArray(width * height)
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
        val centerX = (width - 1) / 2f
        val centerY = (height - 1) / 2f
        for (y in 0 until height) {
            for (x in 0 until width) {
                val index = y * width + x
                if (pixels[index] ushr 24 >= OPAQUE) continue
                // 从这个透明像素向图标中心逐像素查找，取最先遇到的不透明像素的颜色。
                val deltaX = centerX - x
                val deltaY = centerY - y
                val steps = maxOf(1, hypot(deltaX.toDouble(), deltaY.toDouble()).toInt())
                for (step in 0..steps) {
                    val sampleX = (x + deltaX * step / steps).toInt()
                    val sampleY = (y + deltaY * step / steps).toInt()
                    val color = pixels[sampleY * width + sampleX]
                    if (color ushr 24 >= OPAQUE) {
                        pixels[index] = color
                        break
                    }
                }
            }
        }
        bitmap.setPixels(pixels, 0, width, 0, 0, width, height)
    }
}
