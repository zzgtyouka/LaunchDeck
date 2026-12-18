package com.gregg.launchdeck.probe

import android.app.Activity
import android.os.Bundle
import android.view.WindowManager
import android.widget.TextView

/** 带安全标记的测试页，用于验证虚拟屏幕能否显示不允许被截取的画面。 */
class SecureActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 安全标记：系统默认禁止此类窗口显示在不受信任的屏幕上。
        window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
        setContentView(
            TextView(this).apply {
                text = "安全标记页面\n\n如果能看到这段红色文字，说明虚拟屏幕可以显示此类页面。\n如果这里是黑色，说明不能。"
                textSize = 22f
                setTextColor(0xFFFFFFFF.toInt())
                setBackgroundColor(0xFFB00020.toInt())
                setPadding(64, 320, 64, 64)
            },
        )
    }
}