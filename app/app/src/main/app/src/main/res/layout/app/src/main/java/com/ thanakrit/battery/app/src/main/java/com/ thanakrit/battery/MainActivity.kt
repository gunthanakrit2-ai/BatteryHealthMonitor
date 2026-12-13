package com.thanakrit.battery

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat

class MainActivity : AppCompatActivity() {

    private var tvHealth: TextView? = null
    private var tvEstimatedCap: TextView? = null
    private var tvCurrent: TextView? = null
    private var tvVoltage: TextView? = null
    private var tvTemp: TextView? = null
    private var tvChargeCounter: TextView? = null
    private var etDesignCapacity: EditText? = null
    private var prefs: SharedPreferences? = null
    private var isReceiverRegistered = false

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
            setContentView(R.layout.activity_main)

            tvHealth = findViewById(R.id.tvHealth)
            tvEstimatedCap = findViewById(R.id.tvEstimatedCap)
            tvCurrent = findViewById(R.id.tvCurrent)
            tvVoltage = findViewById(R.id.tvVoltage)
            tvTemp = findViewById(R.id.tvTemp)
            tvChargeCounter = findViewById(R.id.tvChargeCounter)
            etDesignCapacity = findViewById(R.id.etDesignCapacity)

            prefs = getSharedPreferences("BatteryPrefs", Context.MODE_PRIVATE)
            val savedCap = prefs?.getFloat("design_capacity", 5000f)?.toInt() ?: 5000
            etDesignCapacity?.setText(savedCap.toString())

            findViewById<Button?>(R.id.btnSaveCap)?.setOnClickListener {
                try {
                    val input = etDesignCapacity?.text?.toString()?.toFloatOrNull()
                    if (input != null && input > 500f) {
                        prefs?.edit()
                            ?.putFloat("design_capacity", input)
                            ?.putFloat("estimated_capacity", 0f)
                            ?.apply()
                        Toast.makeText(this, "บันทึกความจุสเปก ${input.toInt()} mAh เรียบร้อย", Toast.LENGTH_SHORT).show()
                    } else {
                        Toast.makeText(this, "กรุณากรอกความจุให้ถูกต้อง", Toast.LENGTH_SHORT).show()
                    }
                } catch (_: Throwable) {
                }
            }

            findViewById<Button?>(R.id.btnBatteryOpt)?.setOnClickListener {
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

            checkPermissionsAndStartService()
        } catch (e: Throwable) {
            Toast.makeText(this, "Error: ${e.javaClass.simpleName}: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun checkPermissionsAndStartService() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                val granted = ContextCompat.checkSelfPermission(
                    this,
                    Manifest.permission.POST_NOTIFICATIONS
                ) == PackageManager.PERMISSION_GRANTED
                if (!granted) {
                    ActivityCompat.requestPermissions(
                        this,
                        arrayOf(Manifest.permission.POST_NOTIFICATIONS),
                        101
                    )
                    return
                }
            }
            startBatteryServiceSafely()
        } catch (_: Throwable) {
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 101) {
            startBatteryServiceSafely()
        }
    }

    private fun startBatteryServiceSafely() {
        try {
            val serviceIntent = Intent(this, BatteryService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                ContextCompat.startForegroundService(this, serviceIntent)
            } else {
                startService(serviceIntent)
            }
        } catch (_: Throwable) {
        }
    }

    override fun onResume() {
        super.onResume()
        try {
            if (!isReceiverRegistered) {
                ContextCompat.registerReceiver(
                    this,
                    dataReceiver,
                    IntentFilter("BATTERY_DATA_UPDATE"),
                    ContextCompat.RECEIVER_NOT_EXPORTED
                )
                isReceiverRegistered = true
            }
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
