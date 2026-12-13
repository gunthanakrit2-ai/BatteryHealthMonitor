package com.thanakrit.battery

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.content.pm.ServiceInfo
import android.os.BatteryManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import kotlin.math.abs

class BatteryService : Service() {

    private val handler = Handler(Looper.getMainLooper())
    private var batteryManager: BatteryManager? = null
    private var prefs: SharedPreferences? = null

    private var lastUpdateTime = 0L
    private var accumulatedMah = 0.0
    private var startPercent = -1
    private var isForegroundStarted = false

    private val updateRunnable = object : Runnable {
        override fun run() {
            try {
                measureBattery()
            } catch (_: Throwable) {
            }
            handler.postDelayed(this, 2000)
        }
    }

    override fun onCreate() {
        super.onCreate()
        try {
            batteryManager = getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
            prefs = getSharedPreferences("BatteryPrefs", Context.MODE_PRIVATE)
            createNotificationChannel()
            ensureForegroundStarted("กำลังเริ่มระบบตรวจวัดแบตเตอรี่...")
            lastUpdateTime = SystemClock.elapsedRealtime()
            handler.post(updateRunnable)
        } catch (_: Throwable) {
            try {
                stopSelf()
            } catch (_: Throwable) {
            }
        }
    }

    private fun ensureForegroundStarted(text: String) {
        if (isForegroundStarted) return
        val notification = buildNotification(text)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(1, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            startForeground(1, notification)
        }
        isForegroundStarted = true
    }

    private fun measureBattery() {
        val intent = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ?: return

        val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
        val pct = if (scale > 0 && level >= 0) (level * 100) / scale else 0

        val voltageMv = intent.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0)
        val voltageV = voltageMv / 1000.0

        val tempTenths = intent.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0)
        val tempC = tempTenths / 10.0

        val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        val isCharging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL

        val rawCurrent = batteryManager?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW) ?: 0
        val currentMa = if (abs(rawCurrent) > 10000) rawCurrent / 1000 else rawCurrent

        val chargeCounterUah = batteryManager?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER) ?: 0
        val chargeCounterMah = if (chargeCounterUah > 0) chargeCounterUah / 1000.0 else 0.0

        val currentPrefs = prefs ?: return
        val designCap = currentPrefs.getFloat("design_capacity", 5000f).toDouble()
        var estimatedFullCap = currentPrefs.getFloat("estimated_capacity", 0f).toDouble()

        if (chargeCounterMah > 0 && pct > 10) {
            val hardwareEst = (chargeCounterMah / pct) * 100.0
            if (hardwareEst in (designCap * 0.4)..(designCap * 1.15)) {
                estimatedFullCap = if (estimatedFullCap == 0.0) hardwareEst else (estimatedFullCap * 0.9) + (hardwareEst * 0.1)
                currentPrefs.edit().putFloat("estimated_capacity", estimatedFullCap.toFloat()).apply()
            }
        }

        val now = SystemClock.elapsedRealtime()
        val deltaHours = (now - lastUpdateTime) / 3600000.0
        lastUpdateTime = now

        if (isCharging && abs(currentMa) > 50) {
            if (startPercent == -1) startPercent = pct
            accumulatedMah += abs(currentMa) * deltaHours
            val gainedPct = pct - startPercent
            if (gainedPct >= 15) {
                val coulombEst = (accumulatedMah / gainedPct) * 100.0
                if (coulombEst in (designCap * 0.4)..(designCap * 1.15)) {
                    estimatedFullCap = if (estimatedFullCap == 0.0) coulombEst else (estimatedFullCap * 0.7) + (coulombEst * 0.3)
                    currentPrefs.edit().putFloat("estimated_capacity", estimatedFullCap.toFloat()).apply()
                }
            }
        } else {
            startPercent = -1
            accumulatedMah = 0.0
        }

        val healthPct = if (estimatedFullCap > 0) (estimatedFullCap / designCap) * 100.0 else 0.0

        val sign = if (isCharging) "+" else ""
        val healthText = if (healthPct > 0) String.format("สุขภาพ %.1f%%", healthPct) else "รอการชาร์จเพื่อประเมิน"
        val notifText = String.format("%s%d mA | %.2f V | %.1f°C | %s", sign, currentMa, voltageV, tempC, healthText)

        ensureForegroundStarted(notifText)
        val manager = getSystemService(NotificationManager::class.java)
        manager?.notify(1, buildNotification(notifText))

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
        val intent = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        val pendingIntent = PendingIntent.getActivity(
            this,
            0,
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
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
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                "BATTERY_MONITOR_CHANNEL",
                "Battery Real-time Monitor",
                NotificationManager.IMPORTANCE_LOW
            )
            val manager = getSystemService(NotificationManager::class.java)
            manager?.createNotificationChannel(channel)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        try {
            ensureForegroundStarted("กำลังทำงานเบื้องหลัง")
        } catch (_: Throwable) {
        }
        return START_STICKY
    }

    override fun onDestroy() {
        try {
            handler.removeCallbacks(updateRunnable)
        } catch (_: Throwable) {
        }
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
