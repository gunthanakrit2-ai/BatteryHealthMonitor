package com.thanakrit.battery

import android.Manifest
import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {

    private var tvHealth: TextView? = null
    private var tvEstimatedCap: TextView? = null
    private var tvCurrent: TextView? = null
    private var tvVoltage: TextView? = null
    private var tvTemp: TextView? = null
    private var tvChargeCounter: TextView? = null
    private var etDesignCapacity: EditText? = null
    private var prefs: SharedPreferences? = null
    private var isReceiverRegistered = false
    private var serviceStarted = false

    private val dataReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            try {
                if (intent == null) return
                val current = intent.getIntExtra("current", 0)
                val voltage = intent.getDoubleExtra("voltage", 0.0)
                val temp = intent.getDoubleExtra("temp", 0.0)
                val chargeCounter = intent.getDoubleExtra("chargeCounter", 0.0)
                val estimatedCap = intent.getDoubleExtra("estimatedCap", 0.0)
                val healthPct = intent.getDoubleExtra("healthPct", 0.0)
                val isCharging = intent.getBooleanExtra("isCharging", false)

                val stateText = if (isCharging) "(กำลังชาร์จ)" else "(กำลังใช้งาน)"
                tvCurrent?.text = "กระแสไฟ: $current mA $stateText"
                tvVoltage?.text = String.format("แรงดันไฟ: %.3f V", voltage)
                tvTemp?.text = String.format("อุณหภูมิ: %.1f °C", temp)
                tvChargeCounter?.text = if (chargeCounter > 0) {
                    String.format("ประจุคงเหลือในเซลล์: %.0f mAh", chargeCounter)
                } else {
                    "ประจุคงเหลือในเซลล์: ชิปไม่รองรับ (ใช้การนับกระแสแทน)"
                }

                if (healthPct > 0) {
                    tvHealth?.text = String.format("สุขภาพแบตเตอรี่: %.1f%%", healthPct)
                    tvEstimatedCap?.text = String.format("ความจุจริงที่ประเมินได้: %.0f mAh", estimatedCap)
                } else {
                    tvHealth?.text = "สุขภาพแบตเตอรี่: รอการชาร์จอย่างน้อย 15%"
                    tvEstimatedCap?.text = "ความจุจริงที่ประเมินได้: กำลังเก็บข้อมูล..."
                }
            } catch (_: Throwable) {
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        try {
            prefs = getSharedPreferences("BatteryPrefs", Context.MODE_PRIVATE)
            val savedCap = prefs?.getFloat("design_capacity", 5000f)?.toInt() ?: 5000

            val root = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(36, 60, 36, 36)
                setBackgroundColor(Color.parseColor("#121212"))
            }

            fun addLabel(initialText: String, colorHex: String, sizeSp: Float, bottomPad: Int): TextView {
                return TextView(this).apply {
                    text = initialText
                    setTextColor(Color.parseColor(colorHex))
                    textSize = sizeSp
                    setPadding(0, 0, 0, bottomPad)
                    root.addView(this)
                }
            }

            addLabel("สถานะแบตเตอรี่ (Real-Time)", "#FFFFFF", 20f, 20)
            tvHealth = addLabel("สุขภาพแบตเตอรี่: กำลังคำนวณ...", "#4CAF50", 17f, 8)
            tvEstimatedCap = addLabel("ความจุจริงที่ประเมินได้: - mAh", "#CCCCCC", 14f, 16)
            tvCurrent = addLabel("กระแสไฟ: - mA", "#03A9F4", 16f, 8)
            tvVoltage = addLabel("แรงดันไฟ: - V", "#FFC107", 16f, 8)
            tvTemp = addLabel("อุณหภูมิ: - °C", "#FF5722", 16f, 8)
            tvChargeCounter = addLabel("ประจุคงเหลือในเซลล์: - mAh", "#E0E0E0", 14f, 24)

            etDesignCapacity = EditText(this).apply {
                hint = "ความจุแบตตามสเปก (mAh)"
                inputType = InputType.TYPE_CLASS_NUMBER
                setText(savedCap.toString())
                setTextColor(Color.WHITE)
                setHintTextColor(Color.GRAY)
                setPadding(0, 0, 0, 16)
                root.addView(this)
            }

            val btnSave = Button(this).apply {
                text = "บันทึกความจุสเปก & รีเซ็ตการคำนวณ"
                setOnClickListener {
                    val input = etDesignCapacity?.text?.toString()?.toFloatOrNull()
                    if (input != null && input > 500f) {
                        prefs?.edit()
                            ?.putFloat("design_capacity", input)
                            ?.putFloat("estimated_capacity", 0f)
                            ?.apply()
                        Toast.makeText(this@MainActivity, "บันทึก ${input.toInt()} mAh แล้ว", Toast.LENGTH_SHORT).show()
                    } else {
                        Toast.makeText(this@MainActivity, "กรุณากรอกความจุให้ถูกต้อง", Toast.LENGTH_SHORT).show()
                    }
                }
                root.addView(this)
            }
            btnSave.setPadding(0, 12, 0, 12)

            val btnOpt = Button(this).apply {
                text = "ปลดล็อกให้ทำงานเบื้องหลังตลอดเวลา"
                setOnClickListener {
                    try {
                        val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                            data = Uri.parse("package:$packageName")
                        }
                        startActivity(intent)
                    } catch (_: Throwable) {
                        try {
                            startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                        } catch (_: Throwable) {
                        }
                    }
                }
                root.addView(this)
            }
            btnOpt.setPadding(0, 12, 0, 12)

            setContentView(root)

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                    requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 101)
                }
            }
        } catch (e: Throwable) {
            Toast.makeText(this, "Error: ${e.javaClass.simpleName}", Toast.LENGTH_LONG).show()
        }
    }

    override fun onResume() {
        super.onResume()
        try {
            if (!isReceiverRegistered) {
                val filter = IntentFilter("BATTERY_DATA_UPDATE")
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    registerReceiver(dataReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
                } else {
                    registerReceiver(dataReceiver, filter)
                }
                isReceiverRegistered = true
            }
            if (!serviceStarted) {
                startBatteryServiceSafely()
            }
        } catch (_: Throwable) {
        }
    }

    private fun startBatteryServiceSafely() {
        try {
            val serviceIntent = Intent(this, BatteryService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                startForegroundService(serviceIntent)
            } else {
                startService(serviceIntent)
            }
            serviceStarted = true
        } catch (_: Throwable) {
        }
    }

    override fun onPause() {
        super.onPause()
        try {
            if (isReceiverRegistered) {
                unregisterReceiver(dataReceiver)
                isReceiverRegistered = false
            }
        } catch (_: Throwable) {
        }
    }
}
