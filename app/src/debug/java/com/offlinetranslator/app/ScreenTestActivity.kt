package com.offlinetranslator.app

import android.app.Activity
import android.os.Bundle
import android.util.TypedValue
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.util.concurrent.atomic.AtomicInteger

/** 屏幕翻译整机测试用的页面：模拟点餐 App 的菜单，40 行英文菜名，每行右边一个“Add”按钮（数点了几次） */
class ScreenTestActivity : Activity() {
    companion object {
        @Volatile var current: ScreenTestActivity? = null
        val DISHES = listOf(
            "Grilled chicken with garlic rice", "Spicy beef noodle soup", "Fresh spring rolls with peanut sauce",
            "Mango sticky rice", "Stir-fried morning glory", "Pork belly with chili and basil", "Green papaya salad",
            "Fried fish with tamarind sauce", "Coconut milk soup with shrimp", "Iced lemon tea",
        )
    }

    lateinit var scroll: ScrollView
    val names = ArrayList<TextView>()
    val buttons = ArrayList<Button>()
    val clicks = AtomicInteger(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(24, 24, 24, 24) }
        for (i in 0 until 40) {
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, 18, 0, 18) }
            val tv = TextView(this).apply {
                text = "${DISHES[i % DISHES.size]} No.${i + 1}"
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
            }
            val b = Button(this).apply { text = "Add"; setOnClickListener { clicks.incrementAndGet() } }
            row.addView(tv, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            row.addView(b, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT))
            col.addView(row)
            names.add(tv); buttons.add(b)
        }
        scroll = ScrollView(this).apply { addView(col) }
        setContentView(scroll)
        current = this
    }

    override fun onDestroy() {
        if (current === this) current = null
        super.onDestroy()
    }
}
