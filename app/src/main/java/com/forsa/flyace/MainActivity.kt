package com.forsa.flyace

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import android.graphics.Color
import android.widget.*
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : Activity() {
    private lateinit var store: RoundStore
    private lateinit var status: TextView
    private lateinit var stats: TextView
    private lateinit var history: TextView
    private val captureRequest = 901

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = RoundStore(this)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 28, 24, 20)
            setBackgroundColor(Color.rgb(15, 17, 22))
        }
        fun label(value: String, size: Float, color: Int = Color.WHITE) =
            TextView(this).apply { text = value; textSize = size; setTextColor(color); setPadding(0, 8, 0, 12) }
        root.addView(label("FLYACE Pattern Hunter", 25f))
        root.addView(label("مراقبة سجل الجولات وتحليله محليًا — دون حفظ فيديو", 14f, Color.LTGRAY))
        status = label("المراقبة متوقفة", 15f, Color.rgb(255, 170, 70))
        root.addView(status)
        root.addView(Button(this).apply {
            text = "بدء التسجيل التحليلي"
            setOnClickListener {
                val manager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
                @Suppress("DEPRECATION")
                startActivityForResult(manager.createScreenCaptureIntent(), captureRequest)
            }
        })
        root.addView(Button(this).apply {
            text = "إنهاء التسجيل"
            setOnClickListener {
                startService(Intent(this@MainActivity, ScreenCaptureService::class.java).setAction(ScreenCaptureService.ACTION_STOP))
                status.text = "تم طلب إيقاف المراقبة"
            }
        })
        stats = label("", 16f)
        root.addView(stats)
        history = label("", 14f, Color.LTGRAY)
        root.addView(ScrollView(this).apply { addView(history) }, LinearLayout.LayoutParams(-1, 0, 1f))
        root.addView(label("تنبيه الدقة: الالتقاط الأولي يقرأ الجزء السفلي من الشاشة فقط، ويشترط ثبات معامل واحد في إطارين. يلزم اختبار موضع سجل النتائج داخل اللعبة قبل اعتماد القراءة.", 12f, Color.LTGRAY))
        setContentView(root)
        render()
    }

    @Deprecated("MediaProjection consent result")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == captureRequest && resultCode == RESULT_OK && data != null) {
            val intent = Intent(this, ScreenCaptureService::class.java).apply {
                action = ScreenCaptureService.ACTION_START
                putExtra(ScreenCaptureService.EXTRA_RESULT_CODE, resultCode)
                putExtra(ScreenCaptureService.EXTRA_RESULT_DATA, data)
            }
            if (Build.VERSION.SDK_INT >= 26) startForegroundService(intent) else startService(intent)
            status.text = "تم منح الإذن — بدء المراقبة"
        } else if (requestCode == captureRequest) status.text = "لم يتم منح إذن التقاط الشاشة"
    }

    override fun onResume() { super.onResume(); if (::store.isInitialized) render() }
    private fun render() {
        val records = store.latest(200)
        val recentRecords = records.take(40)
        val total = store.count()
        if (records.isEmpty()) {
            stats.text = "إجمالي النتائج المحفوظة: " + total + "\nفي انتظار أول نتيجة مقروءة."
            history.text = ""
            return
        }
        val values = records.map { it.multiplier }
        val recentValues = recentRecords.map { it.multiplier }
        val under2 = recentValues.count { it < 2.0 }
        val from2to5 = recentValues.count { it >= 2.0 && it < 5.0 }
        val over5 = recentValues.count { it >= 5.0 }
        val report = AnalysisEngine.analyze(values)
        stats.text = "إجمالي النتائج المحفوظة: " + total + "\n" + (report?.let { AnalysisEngine.format(it) } ?: "لا توجد بيانات كافية للتحليل") + "\n\nتصنيف آخر 40 نتيجة: أقل من 2x: " + under2 + " | 2x إلى أقل من 5x: " + from2to5 + " | 5x فأكثر: " + over5
        val date = SimpleDateFormat("MM-dd HH:mm:ss", Locale.US)
        history.text = "أحدث النتائج:\n" + recentRecords.joinToString("\n") { String.format(Locale.US, "%.2fx", it.multiplier) + " • " + date.format(Date(it.capturedAt)) }
    }
}
