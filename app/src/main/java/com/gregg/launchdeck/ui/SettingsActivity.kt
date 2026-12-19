package com.gregg.launchdeck.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.gregg.launchdeck.iconpack.IconMask
import com.gregg.launchdeck.iconpack.IconPackInfo
import com.gregg.launchdeck.settings.AppSettings

/** 设置页背景色，与主界面的深色面板保持一致。 */
private val SettingsBackground = Color(0xFF1B1B22)

/** 分组列表的背景色，比页面背景略亮。 */
private val GroupBackground = Color(0xFF26262E)

/** 当前值和分组名称的文字颜色。 */
private val SummaryColor = Color(0xFF9E9EA8)

/** 分组列表里各行之间的分隔线。 */
private val DividerColor = Color(0x33FFFFFF)

/** 表示“没有单独设置，与系统桌面相同”的文字。 */
private const val FOLLOW_SYSTEM = "跟随系统桌面"

/** 图标大小滑块的范围（dp）。桌面固定四列，最大到一列的宽度。 */
private val ICON_SIZE_RANGE = 40f..60f

/** 图标大小滑块中间的档位数：加上两端共 6 档，每档相差 4dp。 */
private const val ICON_SIZE_STEPS = 4

/** 设置首页上可以进入的二级页面。 */
private enum class SettingsPage { IconPack, IconShape, SidePosition }

/**
 * 设置页。
 * 首页按类别分组，每行只显示名称和当前值；点进去才是具体选项，按返回键回到首页。
 */
class SettingsActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 设置页是深色背景，状态栏和导航栏图标要改用浅色。
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        val settings = AppSettings(this)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                SettingsScreen(settings)
            }
        }
        // 设置页的滚动同样请求高刷新率；界面内容在窗口挂到界面之后才创建，所以稍后再逐个设置。
        window.decorView.post { window.decorView.requestHighFrameRate() }
    }
}

@Composable
private fun SettingsScreen(settings: AppSettings) {
    val context = LocalContext.current
    var page by remember { mutableStateOf<SettingsPage?>(null) }
    var sidesOnLeft by remember { mutableStateOf(settings.sidesOnLeft) }
    var iconPack by remember { mutableStateOf(settings.iconPack) }
    var iconMask by remember { mutableStateOf(settings.iconShape) }
    var iconSize by remember { mutableFloatStateOf(settings.iconSize) }
    var packs by remember { mutableStateOf<List<IconPackInfo>>(emptyList()) }
    LaunchedEffect(Unit) { packs = AppIcons.listIconPacks(context) }
    // 在二级页面里按返回键，回到设置首页。
    BackHandler(enabled = page != null) { page = null }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(SettingsBackground)
            .systemBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(bottom = 24.dp),
    ) {
        when (page) {
            null -> {
                PageTitle("设置")
                Group("桌面") {
                    IconSizeRow(
                        size = iconSize,
                        onChange = { iconSize = it },
                        // 松手后再保存，拖动过程中不重复写入。
                        onSettled = { settings.iconSize = iconSize },
                    )
                    GroupDivider()
                    SettingRow(
                        title = "图标包",
                        summary = packs.firstOrNull { it.packageName == iconPack }?.label?.toString() ?: FOLLOW_SYSTEM,
                        onClick = { page = SettingsPage.IconPack },
                    )
                    GroupDivider()
                    SettingRow(
                        title = "图标形状",
                        summary = iconMask?.label ?: FOLLOW_SYSTEM,
                        onClick = { page = SettingsPage.IconShape },
                    )
                }
                Group("窗口") {
                    SettingRow(
                        title = "侧窗位置",
                        summary = if (sidesOnLeft) "侧窗在左" else "侧窗在右",
                        onClick = { page = SettingsPage.SidePosition },
                    )
                }
            }

            SettingsPage.IconPack -> {
                SubPageTitle("图标包") { page = null }
                Choice("与系统桌面一致", iconPack.isEmpty(), onClick = {
                    iconPack = ""
                    settings.iconPack = ""
                })
                packs.forEach { pack ->
                    Choice(pack.label.toString(), iconPack == pack.packageName, onClick = {
                        iconPack = pack.packageName
                        settings.iconPack = pack.packageName
                    }, leading = { AppIconIcon(pack.icon) })
                }
            }

            SettingsPage.IconShape -> {
                SubPageTitle("图标形状") { page = null }
                Choice(FOLLOW_SYSTEM, iconMask == null, onClick = {
                    iconMask = null
                    settings.iconShape = null
                })
                // 每种形状旁边画出它的小样。
                IconMask.entries.forEach { mask ->
                    Choice(mask.label, iconMask == mask, onClick = {
                        iconMask = mask
                        settings.iconShape = mask
                    }, leading = { ShapePreview(mask) })
                }
            }

            SettingsPage.SidePosition -> {
                SubPageTitle("侧窗位置") { page = null }
                Choice("侧窗在左，主窗口在右", sidesOnLeft, onClick = {
                    sidesOnLeft = true
                    settings.sidesOnLeft = true
                })
                Choice("侧窗在右，主窗口在左", !sidesOnLeft, onClick = {
                    sidesOnLeft = false
                    settings.sidesOnLeft = false
                })
            }
        }
    }
}

/** 设置首页顶部的大标题。 */
@Composable
private fun PageTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.headlineMedium,
        color = Color.White,
        modifier = Modifier.padding(start = 24.dp, top = 24.dp, bottom = 4.dp),
    )
}

/** 二级页面顶部的标题栏，左侧是返回按钮。 */
@Composable
private fun SubPageTitle(text: String, onBack: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .height(56.dp),
    ) {
        IconButton(onClick = onBack) {
            // 项目没有引入图标库，箭头直接画出来。
            Arrow(color = Color.White, width = 11.dp, height = 20.dp, pointingLeft = true, modifier = Modifier.padding(4.dp))
        }
        Text(text = text, style = MaterialTheme.typography.titleLarge, color = Color.White)
    }
}

/** 一组设置：上面是组名，下面是圆角的列表。 */
@Composable
private fun Group(title: String, content: @Composable ColumnScope.() -> Unit) {
    Text(
        text = title,
        style = MaterialTheme.typography.bodySmall,
        color = SummaryColor,
        modifier = Modifier.padding(start = 28.dp, top = 20.dp, bottom = 8.dp),
    )
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(GroupBackground),
        content = content,
    )
}

/** 设置首页里的一行：左边是名称，右边是当前值。 */
@Composable
private fun SettingRow(title: String, summary: String, onClick: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(start = 20.dp, end = 12.dp)
            .height(56.dp),
    ) {
        Text(text = title, style = MaterialTheme.typography.bodyLarge, color = Color.White)
        Spacer(Modifier.weight(1f))
        Text(text = summary, style = MaterialTheme.typography.bodyMedium, color = SummaryColor, maxLines = 1)
        Arrow(color = SummaryColor, width = 8.dp, height = 14.dp, pointingLeft = false, modifier = Modifier.padding(start = 8.dp))
    }
}

/** 分组列表里两行之间的分隔线，左侧缩进到文字的位置。 */
@Composable
private fun GroupDivider() {
    HorizontalDivider(color = DividerColor, modifier = Modifier.padding(start = 20.dp))
}

/** 图标大小：名称和当前值在上，滑块在下。 */
@Composable
private fun IconSizeRow(size: Float, onChange: (Float) -> Unit, onSettled: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 20.dp, end = 20.dp, top = 12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(text = "图标大小", style = MaterialTheme.typography.bodyLarge, color = Color.White)
            Spacer(Modifier.weight(1f))
            Text(text = size.toInt().toString(), style = MaterialTheme.typography.bodyMedium, color = SummaryColor)
        }
        Slider(
            value = size,
            onValueChange = onChange,
            onValueChangeFinished = onSettled,
            valueRange = ICON_SIZE_RANGE,
            steps = ICON_SIZE_STEPS,
        )
    }
}

/** 二级页面里的一个选项，左侧可以带图标或小样。 */
@Composable
private fun Choice(label: String, selected: Boolean, onClick: () -> Unit, leading: (@Composable () -> Unit)? = null) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(start = 12.dp, end = 20.dp)
            .height(52.dp),
    ) {
        RadioButton(selected = selected, onClick = null)
        leading?.invoke()
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            color = Color.White,
            modifier = Modifier.padding(start = 12.dp),
        )
    }
}

/** 用两段线画出的尖括号形箭头：向右表示可以进入，向左表示返回。 */
@Composable
private fun Arrow(color: Color, width: androidx.compose.ui.unit.Dp, height: androidx.compose.ui.unit.Dp, pointingLeft: Boolean, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.size(width = width, height = height)) {
        val half = 1.dp.toPx()
        // 线条有线宽，起止点向内收半个线宽，两端才不会被截平。
        val tip = Offset(if (pointingLeft) half else size.width - half, size.height / 2)
        val top = Offset(if (pointingLeft) size.width - half else half, half)
        val bottom = Offset(if (pointingLeft) size.width - half else half, size.height - half)
        drawLine(color, top, tip, strokeWidth = 2.dp.toPx(), cap = StrokeCap.Round)
        drawLine(color, tip, bottom, strokeWidth = 2.dp.toPx(), cap = StrokeCap.Round)
    }
}

/** 画出一种形状的小样。 */
@Composable
private fun ShapePreview(mask: IconMask) {
    val path = remember(mask) { mask.path().asComposePath() }
    Canvas(modifier = Modifier.padding(start = 12.dp).size(28.dp)) {
        // 形状按 150×150 绘制，这里缩小到小样的大小。
        val factor = size.minDimension / 150f
        scale(factor, factor, pivot = Offset.Zero) {
            drawPath(path = path, color = Color.White)
        }
    }
}

/** 显示图标包自己的图标。 */
@Composable
private fun AppIconIcon(icon: android.graphics.drawable.Drawable) {
    val painter = remember(icon) { DrawablePainter(icon) }
    Icon(painter = painter, contentDescription = null, tint = Color.Unspecified, modifier = Modifier.padding(start = 12.dp).size(32.dp))
}
