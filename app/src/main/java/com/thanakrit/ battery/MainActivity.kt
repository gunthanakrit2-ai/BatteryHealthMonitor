package com.thanakrit.battery

import android.app.Activity
import android.os.Bundle
import android.widget.TextView

class MainActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val tv = TextView(this).apply {
            text = "Battery Health 17 เปิดติดแล้ว"
            textSize = 22f
            setPadding(40, 80, 40, 40)
        }
        setContentView(tv)
    }
}
