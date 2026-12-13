package com.thanakrit.battery

import android.app.*
import android.content.*
import android.os.*
import androidx.core.app.NotificationCompat
import kotlin.math.abs

class BatteryService : Service() {

    private val handler = Handler(Looper.getMainLooper())
    private lateinit var batteryManager: BatteryManager
    private lateinit var prefs: SharedPreferences

    private var lastUpdateTime = 0L
    private var accumulatedMah = 0.0
    private var startPercent = -1

    private val updateRunnable = object : Runnable {
        override fun run() {
            measureBattery()
            handler.postDelayed(this, 2000) // อัปเดตทุก 2 วินาที
        }
    }

    override fun onCreate() {
        super.onCreate()
        batteryManager = getSystemService(Context.BATTERY_SERVICE) as BatteryManager
        prefs = getSharedPreferences("BatteryPrefs", Context.MODE_PRIVATE)
        createNotificationChannel()
        startForeground(1, buildNotification("กำลังเริ่มระบบตรวจวัดแบตเตอรี่..."))
        lastUpdateTime = SystemClock.elapsedRealtime()
        handler.post(updateRunnable)
    }

    private fun measureBattery() {
        val intent = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ?: return

        val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
        val pct = (level * 100) / scale

        val voltageMv = intent.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0)
        val voltageV = voltageMv / 1000.0

        val tempTenths = intent.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0)
        val tempC = tempTenths / 10.0

        val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        val isCharging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL

        // อ่านค่ากระแสไฟ (บางรุ่นคืนค่าเป็น uA บางรุ่นเป็น mA)
        val rawCurrent = batteryManager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)
        val currentMa = if (abs(rawCurrent) > 10000) rawCurrent / 1000 else rawCurrent

        // อ่านค่าประจุคงเหลือในเซลล์จากชิปวัดไฟ (uAh -> mAh)
        val chargeCounterUah = batteryManager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER)
        val chargeCounterMah = if (chargeCounterUah > 0) chargeCounterUah / 1000.0 else 0.0

        val designCap = prefs.getFloat("design_capacity", 5000f).toDouble()
        var estimatedFullCap = prefs.getFloat("estimated_capacity", 0f).toDouble()

        // วิธีที่ 1: คำนวณจากชิป Charge Counter โดยตรง (แม่นยำและไวที่สุดถ้ารองรับ)
        if (chargeCounterMah > 0 && pct > 10) {
            val hardwareEst = (chargeCounterMah / pct) * 100.0
            if (hardwareEst in (designCap * 0.4)..(designCap * 1.15)) {
                estimatedFullCap = if (estimatedFullCap == 0.0) hardwareEst else (estimatedFullCap * 0.9) + (hardwareEst * 0.1)
                prefs.edit().putFloat("estimated_capacity", estimatedFullCap.toFloat()).apply()
            }
        }

        // วิธีที่ 2: สะสมกระแสไฟขณะชาร์จ (Coulomb Counting) สำหรับเครื่องที่ไม่มี Charge Counter
        val now = SystemClock.elapsedRealtime()
        val deltaHours = (now - lastUpdateTime) / 3600000.0
        lastUpdateTime = now

        if (isCharging && abs(currentMa) > 50) {
            if (startPercent == -1) startPercent = pct
            accumulatedMah += abs(currentMa) * deltaHours
            val gainedPct = pct - startPercent
            if (gainedPct >= 15) { // เมื่อชาร์จเพิ่มเกิน 15% จะคำนวณความจุรวม
                val coulombEst = (accumulatedMah / gainedPct) * 100.0
                if (coulombEst in (designCap * 0.4)..(designCap * 1.15)) {
                    estimatedFullCap = if (estimatedFullCap == 0.0) coulombEst else (estimatedFullCap * 0.7) + (coulombEst * 0.3)
                    prefs.edit().putFloat("estimated_capacity", estimatedFullCap.toFloat()).apply()
                }
            }
        } else {
            startPercent = -1
            accumulatedMah = 0.0
        }

        val healthPct = if (estimatedFullCap > 0) (estimatedFullCap / designCap) * 100.0 else 0.0

        // อัปเดตการแจ้งเตือนบนแถบสถานะ
        val sign = if (isCharging) "+" else ""
        val healthText = if (healthPct > 0) String.format("สุขภาพ %.1f%%", healthPct) else "รอการชาร์จเพื่อประเมิน"
        val notifText = String.format("%s%d mA | %.2f V | %.1f°C | %s", sign, currentMa, voltageV, tempC, healthText)
        val manager = getSystemService(NotificationManager::class.java)
        manager.notify(1, buildNotification(notifText))

        // ส่งข้อมูลไปหน้าจอ MainActivity
        val updateIntent = Intent("BATTERY_DATA_UPDATE").apply {
            setPackage(packageName)
            putExtra("current", currentMa)
            putExtra("voltage", voltageV)
            putExtra("temp", tempC)
            putExtra("chargeCounter", chargeCounterMah)
            putExtra("estimatedCap", estimatedFullCap)
            putExtra("healthPct", healthPct)
            putExtra("isCharging", isCharging)
        }
        sendBroadcast(updateIntent)
    }

    private fun buildNotification(content: String): Notification {
        val pendingIntent = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, "BATTERY_MONITOR_CHANNEL")
            .setContentTitle("Battery Health Monitor")
            .setContentText(content)
            .setSmallIcon(android.R.drawable.ic_lock_idle_charging)
            .setContentIntent(pendingIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .build()
    }

    private fun createNotificationChannel() {
        val channel = NotificationChannel(
            "BATTERY_MONITOR_CHANNEL",
            "Battery Real-time Monitor",
            NotificationManager.IMPORTANCE_LOW
        )
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        return START_STICKY // สั่งให้ระบบเปิด Service ใหม่ทันทีหากถูกปิด
    }

    override fun onDestroy() {
        handler.removeCallbacks(updateRunnable)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
