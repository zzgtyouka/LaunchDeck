package com.gregg.launchdeck.probe

import android.app.Activity
import android.os.Bundle
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView

/** 带输入框的测试页，用于验证虚拟屏幕内的键盘能否弹出和输入。 */
class InputTestActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 160, 48, 48)
            setBackgroundColor(0xFFFFFFFF.toInt())
        }
        root.addView(
            TextView(this).apply {
                text = "输入测试：点击下面的输入框，看键盘是否弹出，并尝试输入中文"
                textSize = 18f
            },
        )
        root.addView(
            EditText(this).apply {
                id = com.gregg.launchdeck.R.id.input_test_edit
                hint = "在这里输入"
                textSize = 20f
            },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = 48
            },
        )
        setContentView(root)
    }
}