package com.gregg.launchdeck.iconpack

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.util.LruCache
import java.util.zip.ZipFile
import kotlin.math.abs
import kotlin.math.roundToInt

/** 已安装的图标包。 */
class IconPackInfo(
    val packageName: String,
    val label: CharSequence,
    val icon: Drawable,
)

/**
 * 图标包的识别、匹配与图标缓存。
 *
 * 所有方法都会访问安装包或图片，必须在后台线程调用。
 * 识别依据是安装包内是否含有 assets/appfilter.xml。
 */
class IconPackManager(private val context: Context) {

    private val packageManager get() = context.packageManager

    /** 每个包最近一次扫描时的更新时间，以及扫描结果（null 表示不是图标包）。 */
    private val scans = HashMap<String, Pair<Long, IconPackInfo?>>()

    /** 扫描结论的持久记录：进程重启后不必再逐个打开安装包确认。 */
    private val scanPrefs = context.getSharedPreferences("iconpack_scans", Context.MODE_PRIVATE)

    /** 图标包解析结果缓存，键是图标包包名。 */
    private val filters = HashMap<String, Pair<Long, AppFilter?>>()

    /** 合成结果的缓存，键包含图标包包名；容量有限，旧图标包的结果会被自动挤出。 */
    private val icons = LruCache<String, Bitmap>(128)

    /**
     * 列出已安装的图标包，按应用名排序。
     * 结果带缓存：包自上次扫描后没有更新或重装时，不会再次打开安装包。
     */
    @Synchronized
    fun listIconPacks(): List<IconPackInfo> {
        val result = ArrayList<IconPackInfo>()
        val installed = HashSet<String>()
        val edits = scanPrefs.edit()
        var edited = false
        for (info in packageManager.getInstalledPackages(0)) {
            val appInfo = info.applicationInfo ?: continue
            installed += info.packageName
            val cached = scans[info.packageName]
            if (cached != null && cached.first == info.lastUpdateTime) {
                cached.second?.let(result::add)
                continue
            }
            // 优先用持久记录的结论；包的更新时间变了才重新打开安装包确认。
            val stored = scanPrefs.getString(info.packageName, null)?.split('|')
            val upToDate = stored != null && stored[0] == info.lastUpdateTime.toString()
            val isPack = if (upToDate) stored!![1] == "1" else hasAppFilter(appInfo)
            val pack = if (isPack) {
                IconPackInfo(info.packageName, appInfo.loadLabel(packageManager), appInfo.loadIcon(packageManager))
            } else {
                null
            }
            scans[info.packageName] = info.lastUpdateTime to pack
            if (!upToDate) {
                edits.putString(info.packageName, "${info.lastUpdateTime}|${if (isPack) 1 else 0}")
                edited = true
            }
            pack?.let(result::add)
        }
        // 已经卸载的包不再保留缓存。
        scans.keys.retainAll(installed)
        for (key in scanPrefs.all.keys) {
            if (key !in installed) {
                edits.remove(key)
                edited = true
            }
        }
        if (edited) edits.apply()
        return result.sortedBy { it.label.toString() }
    }

    /**
     * 返回组件应显示的图标，大小与 [original] 一致。
     *
     * [iconPack] 是当前选中的图标包包名，为空时直接返回 [original]。
     * 图标包不可用、解析失败或资源加载失败时同样返回 [original]，不抛异常。
     *
     * [strict] 为 true 时按系统桌面的做法使用图标包：只认完整组件名，图标包没有收录时返回 [original]，
     * 也不叠加背景和遮罩。
     */
    @Synchronized
    fun loadIcon(original: Drawable, packageName: String, className: String, iconPack: String?, strict: Boolean = false): Drawable {
        if (iconPack.isNullOrEmpty()) return original
        val width = original.intrinsicWidth
        val height = original.intrinsicHeight
        if (width <= 0 || height <= 0) return original

        val key = "$iconPack|$packageName/$className${if (strict) "|严格匹配" else ""}"
        icons.get(key)?.let { return BitmapDrawable(null, it) }
        val created = try {
            createIcon(original, packageName, className, width, height, iconPack, strict)
        } catch (e: Exception) {
            null
        }
        // 回退原图标的情形不缓存：那条路径只查一次已缓存的解析结果，开销很小。
        if (created != null) icons.put(key, created)
        // 不传入资源对象，避免位图按屏幕密度再次放大。
        return created?.let { BitmapDrawable(null, it) } ?: original
    }


    /** 只打开安装包的文件目录，不读入整个安装包。 */
    private fun hasAppFilter(appInfo: ApplicationInfo): Boolean {
        val sourceDir = appInfo.sourceDir ?: return false
        return try {
            ZipFile(sourceDir).use { it.getEntry("assets/appfilter.xml") != null }
        } catch (e: Exception) {
            false
        }
    }

    /** 读取并解析图标包的 appfilter.xml；图标包不可用或无法读取时返回 null。 */
    private fun loadFilter(iconPack: String): AppFilter? {
        val info = try {
            packageManager.getPackageInfo(iconPack, 0)
        } catch (e: PackageManager.NameNotFoundException) {
            // 图标包已被卸载。
            filters.remove(iconPack)
            return null
        }
        val cached = filters[iconPack]
        if (cached != null && cached.first == info.lastUpdateTime) return cached.second

        val filter = try {
            val resources = packageManager.getResourcesForApplication(iconPack)
            val text = resources.assets.open("appfilter.xml").bufferedReader().use { it.readText() }
            AppFilterParser.parse(text)
        } catch (e: Exception) {
            null
        }
        filters[iconPack] = info.lastUpdateTime to filter
        return filter
    }

    /** 绘制一个 drawable 到指定矩形，绘制后恢复它原来的范围。 */
    private fun draw(drawable: Drawable, canvas: Canvas, left: Int, top: Int, right: Int, bottom: Int) {
        val oldBounds = Rect(drawable.bounds)
        drawable.setBounds(left, top, right, bottom)
        drawable.draw(canvas)
        drawable.bounds = oldBounds
    }

    private fun loadDrawable(resources: Resources, iconPack: String, name: String): Drawable? {
        val id = resources.getIdentifier(name, "drawable", iconPack).takeIf { it != 0 }
            ?: resources.getIdentifier(name, "mipmap", iconPack)
        if (id == 0) return null
        return resources.getDrawable(id, context.theme)
    }

    /**
     * 生成组件在指定图标包下的图标；不需要处理时返回 null。
     * 有专属图标时直接使用专属图标；没有时先按比例缩小原图标并居中，叠加背景与上层图，最后按遮罩裁剪。
     */
    private fun createIcon(
        original: Drawable,
        packageName: String,
        className: String,
        width: Int,
        height: Int,
        iconPack: String,
        strict: Boolean = false,
    ): Bitmap? {
        val filter = loadFilter(iconPack) ?: return null
        val plain = filter.iconBacks.isEmpty() && filter.iconMask == null && filter.iconUpon == null && filter.scale == 1f
        val dedicated = filter.drawableFor(packageName, className, strict)
        if (dedicated == null && strict) return null
        if (dedicated == null && plain) return null

        val resources = packageManager.getResourcesForApplication(iconPack)
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)

        if (dedicated != null) {
            val drawable = loadDrawable(resources, iconPack, dedicated) ?: return null
            draw(drawable, canvas, 0, 0, width, height)
            return bitmap
        }

        // 背景图可能有多张，按包名稳定地选用其中一张。
        if (filter.iconBacks.isNotEmpty()) {
            val name = filter.iconBacks[abs(packageName.hashCode()) % filter.iconBacks.size]
            loadDrawable(resources, iconPack, name)?.let { draw(it, canvas, 0, 0, width, height) }
        }

        val scaledWidth = (width * filter.scale).roundToInt().coerceIn(1, width)
        val scaledHeight = (height * filter.scale).roundToInt().coerceIn(1, height)
        val left = (width - scaledWidth) / 2
        val top = (height - scaledHeight) / 2
        draw(original, canvas, left, top, left + scaledWidth, top + scaledHeight)

        filter.iconUpon?.let { name ->
            loadDrawable(resources, iconPack, name)?.let { draw(it, canvas, 0, 0, width, height) }
        }

        filter.iconMask?.let { name ->
            val mask = loadDrawable(resources, iconPack, name) ?: return@let
            val maskBitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            draw(mask, Canvas(maskBitmap), 0, 0, width, height)
            // 只保留遮罩不透明的部分。
            val paint = Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN) }
            canvas.drawBitmap(maskBitmap, 0f, 0f, paint)
        }
        return bitmap
    }
}