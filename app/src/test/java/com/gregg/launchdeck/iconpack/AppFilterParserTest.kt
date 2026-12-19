package com.gregg.launchdeck.iconpack

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppFilterParserTest {

    private val full = """
        <?xml version="1.0" encoding="utf-8"?>
        <resources>
            <!-- 注释里的条目不应被解析
            <item component="ComponentInfo{comment/pkg.Activity}" drawable="icon_comment"/> -->
            <item component="ComponentInfo{com.android.settings/com.android.settings.Settings}" drawable="icon_settings"/>
            <item component="ComponentInfo{com.example/com.example.MainActivity}" drawable="icon_example"/>
            <iconback img1="iconback1" img2="iconback2"/>
            <iconmask img="iconmask"/>
            <iconupon img="iconupon"/>
            <scale factor="0.7"/>
        </resources>
    """.trimIndent()

    @Test
    fun 正常条目与全部可选字段都能解析() {
        val filter = AppFilterParser.parse(full)

        assertFalse(filter.parseFailed)
        assertEquals(
            mapOf(
                "com.android.settings/com.android.settings.Settings" to "icon_settings",
                "com.example/com.example.MainActivity" to "icon_example",
            ),
            filter.drawables,
        )
        assertEquals(listOf("iconback1", "iconback2"), filter.iconBacks)
        assertEquals("iconmask", filter.iconMask)
        assertEquals("iconupon", filter.iconUpon)
        assertEquals(0.7f, filter.scale, 0.0001f)
    }

    @Test
    fun 缺少全部可选字段时使用默认值() {
        val filter = AppFilterParser.parse(
            """<resources><item component="ComponentInfo{com.a/com.a.Main}" drawable="icon_a"/></resources>"""
        )

        assertFalse(filter.parseFailed)
        assertEquals(mapOf("com.a/com.a.Main" to "icon_a"), filter.drawables)
        assertTrue(filter.iconBacks.isEmpty())
        assertNull(filter.iconMask)
        assertNull(filter.iconUpon)
        assertEquals(1f, filter.scale, 0f)
    }

    @Test
    fun 不是合法XML时报告解析失败并返回空结果() {
        val filter = AppFilterParser.parse("<resources><item component=\"broken")

        assertTrue(filter.parseFailed)
        assertTrue(filter.drawables.isEmpty())
        assertTrue(filter.iconBacks.isEmpty())
        assertNull(filter.iconMask)
        assertEquals(1f, filter.scale, 0f)
    }

    @Test
    fun 空文件报告解析失败() {
        assertTrue(AppFilterParser.parse("   ").parseFailed)
    }

    @Test
    fun 坏条目被跳过且不影响好条目() {
        val filter = AppFilterParser.parse(
            """
            <resources>
                <item component="不是组件格式" drawable="icon_bad"/>
                <item component="ComponentInfo{com.only.pkg}" drawable="icon_no_class"/>
                <item component="ComponentInfo{com.no.drawable/com.no.drawable.Main}"/>
                <item component="ComponentInfo{com.good/com.good.Main}" drawable="icon_good"/>
                <item/>
            </resources>
            """.trimIndent()
        )

        assertFalse(filter.parseFailed)
        assertEquals(mapOf("com.good/com.good.Main" to "icon_good"), filter.drawables)
    }

    @Test
    fun 标签大小写与多余空白不影响解析() {
        val filter = AppFilterParser.parse(
            """
            <resources>
              <ITEM
                  COMPONENT="  ComponentInfo { com.settings / com.settings.Settings } "
                  DRAWABLE=" icon_settings " />
              <ICONBACK IMG1=" iconback1 " />
              <IconMask Img="iconmask"/>
              <ICONUPON img="iconupon"/>
              <SCALE FACTOR=" 0.8 "/>
            </resources>
            """.trimIndent()
        )

        assertFalse(filter.parseFailed)
        assertEquals(mapOf("com.settings/com.settings.Settings" to "icon_settings"), filter.drawables)
        assertEquals(listOf("iconback1"), filter.iconBacks)
        assertEquals("iconmask", filter.iconMask)
        assertEquals("iconupon", filter.iconUpon)
        assertEquals(0.8f, filter.scale, 0.0001f)
    }

    @Test
    fun 缩放比例不是数字时保持默认值() {
        val filter = AppFilterParser.parse("""<resources><scale factor="abc"/></resources>""")

        assertFalse(filter.parseFailed)
        assertEquals(1f, filter.scale, 0f)
    }

    @Test
    fun 组件匹配优先按包名和启动页面精确对应() {
        val filter = AppFilterParser.parse(full)

        assertEquals("icon_settings", filter.drawableFor("com.android.settings", "com.android.settings.Settings"))
        // 类和包对不上其他组件时不会串用别的包的图标。
        assertNull(filter.drawableFor("com.other", "com.android.settings.Settings"))
        assertNull(filter.drawableFor("not.installed", "not.installed.Main"))
    }

    @Test
    fun 同包只有一个图标时启动页面类名变化也能匹配() {
        val filter = AppFilterParser.parse(full)

        // 图标包里的条目是旧版启动页面，应用升级后类名变了，仍应显示这个包的图标。
        assertEquals("icon_settings", filter.drawableFor("com.android.settings", "com.android.settings.Other"))
    }

    @Test
    fun 同包有多个图标时按类名简单名回退() {
        val filter = AppFilterParser.parse(
            """
            <resources>
                <item component="ComponentInfo{com.a/com.a.old.MainActivity}" drawable="icon_a_main"/>
                <item component="ComponentInfo{com.a/com.a.old.SettingsActivity}" drawable="icon_a_settings"/>
            </resources>
            """.trimIndent()
        )

        // 子包从 old 换成 new，类名 MainActivity 仍对得上。
        assertEquals("icon_a_main", filter.drawableFor("com.a", "com.a.new.MainActivity"))
        // 简单名对不上，同包又有多个不同图标，不猜测。
        assertNull(filter.drawableFor("com.a", "com.a.new.OtherActivity"))
    }

    @Test
    fun 同包多个条目指向同一个图标时也能回退() {
        val filter = AppFilterParser.parse(
            """
            <resources>
                <item component="ComponentInfo{com.l/com.l.activity.SplashActivity}" drawable="icon_l"/>
                <item component="ComponentInfo{com.l/com.l.activity.SecretaryActivity}" drawable="icon_l"/>
            </resources>
            """.trimIndent()
        )

        assertEquals("icon_l", filter.drawableFor("com.l", "com.l.HomeActivity"))
    }

    @Test
    fun 短类名条目补全为完整类名() {
        val filter = AppFilterParser.parse(
            """<resources><item component="ComponentInfo{com.soft.blued/.icon0}" drawable="icon_blued"/></resources>"""
        )

        assertEquals(mapOf("com.soft.blued/com.soft.blued.icon0" to "icon_blued"), filter.drawables)
        assertEquals("icon_blued", filter.drawableFor("com.soft.blued", "com.soft.blued.icon0"))
    }

    @Test
    fun 非标准img1遮罩不被当作裁切蒙版() {
        val filter = AppFilterParser.parse(
            """<resources><iconmask img1="iconmask1"/><iconupon img1="iconupon1"/></resources>"""
        )

        // CraftEcho 的 iconmask1 是“四角不透明、中心透明”的反向挖空图；
        // 当作裁切蒙版会把原图标挖空，所以只认标准 img 属性。
        assertNull(filter.iconMask)
        assertNull(filter.iconUpon)
    }

    @Test
    fun 解析失败的结果不会匹配任何组件() {
        assertNull(AppFilter.FAILED.drawableFor("com.android.settings", "com.android.settings.Settings"))
        assertTrue(AppFilter.FAILED.parseFailed)
    }

    @Test
    fun 严格匹配先按组件再按应用回退() {
        val filter = AppFilterParser.parse(full)

        assertEquals("icon_settings", filter.drawableFor("com.android.settings", "com.android.settings.Settings", strict = true))
        // 启动页面类名与图标包里的条目不同：改用图标包里这个应用的第一个条目，与系统桌面的做法一致。
        assertEquals("icon_settings", filter.drawableFor("com.android.settings", "com.android.settings.Other", strict = true))
        // 图标包里没有这个应用时不回退。
        assertNull(filter.drawableFor("not.installed", "not.installed.Main", strict = true))
    }

    @Test
    fun 严格匹配回退时使用应用的第一条条目() {
        val filter = AppFilterParser.parse(
            """
            <resources>
                <item component="ComponentInfo{com.a/com.a.old.MainActivity}" drawable="icon_a_main"/>
                <item component="ComponentInfo{com.a/com.a.old.SettingsActivity}" drawable="icon_a_settings"/>
            </resources>
            """.trimIndent()
        )

        assertEquals("icon_a_main", filter.drawableFor("com.a", "com.a.new.OtherActivity", strict = true))
        assertEquals(mapOf("com.a" to "icon_a_main"), filter.packageDrawables)
    }
}