package com.example.offlinetranslator

import android.Manifest
import android.app.*
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.*
import android.provider.Settings
import android.view.*
import android.widget.*

// เก็บ error ล่าสุดไว้ดูในแอป
class App : Application() {
    override fun onCreate() {
        super.onCreate()
        val old = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            getSharedPreferences("log", MODE_PRIVATE).edit()
                .putString("error", e.stackTraceToString()).commit()
            old?.uncaughtException(t, e)
        }
    }
}

// หน้าจอหลัก
class MainActivity : Activity() {
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 48, 48, 48)
        }
        fun button(label: String, action: () -> Unit) {
            box.addView(Button(this).apply {
                text = label
                setOnClickListener { action() }
            })
        }
        button("1. อนุญาตให้แสดงทับแอปอื่น") {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:$packageName")))
        }
        button("2. เปิดกล่องลอย") { send("SHOW") }
        button("เปิด/ปิด โหมดแตะทะลุ") { send("PASS") }
        button("ปิดกล่องลอย") {
            stopService(Intent(this, OverlayService::class.java))
        }
        button("ดู error ล่าสุด") {
            val error = getSharedPreferences("log", MODE_PRIVATE)
                .getString("error", "ยังไม่มี error")
            AlertDialog.Builder(this).setMessage(error)
                .setPositiveButton("ปิด", null).show()
        }
        setContentView(ScrollView(this).apply {
            fitsSystemWindows = true
            addView(box)
        })
        if (Build.VERSION.SDK_INT >= 33) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }
    }

    private fun send(command: String) {
        if (!Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "กดปุ่มข้อ 1 ก่อน", Toast.LENGTH_LONG).show()
            return
        }
        startForegroundService(
            Intent(this, OverlayService::class.java).setAction(command))
    }
}

// บริการเบื้องหลัง + กล่องลอย
class OverlayService : Service() {
    private lateinit var wm: WindowManager
    private lateinit var params: WindowManager.LayoutParams
    private var view: View? = null
    private var passThrough = false
    private var opacity = 1f

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        showNotification()
        if (!Settings.canDrawOverlays(this) || intent?.action == "STOP") {
            stopSelf()
            return START_NOT_STICKY
        }
        if (view == null) createBox()
        if (intent?.action == "PASS") togglePass()
        return START_NOT_STICKY
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun createBox() {
        wm = getSystemService(WindowManager::class.java)
        passThrough = false
        opacity = 1f
        params = WindowManager.LayoutParams(
            dp(420), WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT)
        params.gravity = Gravity.TOP or Gravity.START
        params.x = dp(40)
        params.y = dp(40)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(8), dp(12), dp(12))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#E6202020"))
                cornerRadius = dp(16).toFloat()
            }
        }
        val header = LinearLayout(this)
        val body = TextView(this).apply {
            text = "Hello, how are you?\nสวัสดี คุณเป็นอย่างไรบ้าง"
            setTextColor(Color.WHITE)
            textSize = 20f
        }
        fun label(value: String) = TextView(this).apply {
            text = value
            setTextColor(Color.LTGRAY)
            textSize = 18f
            setPadding(dp(10), dp(6), dp(10), dp(6))
        }
        fun control(value: String, action: () -> Unit) {
            header.addView(label(value).apply { setOnClickListener { action() } })
        }

        val handle = label("☰ ลาก")
        header.addView(handle, LinearLayout.LayoutParams(0, -2, 1f))

        var startX = 0
        var startY = 0
        var touchX = 0f
        var touchY = 0f
        handle.setOnTouchListener { _, e ->
            if (e.action == MotionEvent.ACTION_DOWN) {
                startX = params.x
                startY = params.y
                touchX = e.rawX
                touchY = e.rawY
            } else if (e.action == MotionEvent.ACTION_MOVE) {
                params.x = startX + (e.rawX - touchX).toInt()
                params.y = startY + (e.rawY - touchY).toInt()
                wm.updateViewLayout(root, params)
            }
            true
        }

        control("A−") { body.textSize = 16f }
        control("A+") { body.textSize = 28f }
        control("↔") {
            params.width = if (params.width == dp(420)) dp(600) else dp(420)
            wm.updateViewLayout(root, params)
        }
        control("—") {
            body.visibility = if (body.visibility == View.VISIBLE) View.GONE else View.VISIBLE
        }
        control("◐") {
            opacity = if (opacity > 0.8f) 0.7f else if (opacity > 0.5f) 0.4f else 1f
            params.alpha = opacity
            wm.updateViewLayout(root, params)
        }
        control("✕") { stopSelf() }

        root.addView(header)
        root.addView(body)
        wm.addView(root, params)
        view = root
    }

    private fun togglePass() {
        passThrough = !passThrough
        if (passThrough) {
            params.flags = params.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
            // Android ยอมให้แตะทะลุเมื่อความทึบไม่เกิน 0.8
            params.alpha = minOf(opacity, 0.7f)
        } else {
            params.flags = params.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
            params.alpha = opacity
        }
        view?.let { wm.updateViewLayout(it, params) }
    }

    private fun showNotification() {
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel("overlay", "กล่องแปล", NotificationManager.IMPORTANCE_LOW))
        fun action(command: String, code: Int, label: String) = Notification.Action.Builder(
            null, label,
            PendingIntent.getService(this, code,
                Intent(this, OverlayService::class.java).setAction(command),
                PendingIntent.FLAG_IMMUTABLE)).build()
        val note = Notification.Builder(this, "overlay")
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("แปลลอยกำลังทำงาน")
            .addAction(action("PASS", 1, "แตะทะลุ เปิด/ปิด"))
            .addAction(action("STOP", 2, "หยุด"))
            .build()
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(1, note, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(1, note)
        }
    }

    override fun onDestroy() {
        view?.let { wm.removeView(it) }
        view = null
        super.onDestroy()
    }
}
