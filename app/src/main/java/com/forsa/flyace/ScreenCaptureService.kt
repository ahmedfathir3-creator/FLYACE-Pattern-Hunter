package com.forsa.flyace

import android.app.*
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.*
import android.util.DisplayMetrics
import android.view.WindowManager
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.max

class ScreenCaptureService : Service() {
    companion object {
        const val ACTION_START = "com.forsa.flyace.START_CAPTURE"
        const val ACTION_STOP = "com.forsa.flyace.STOP_CAPTURE"
        const val EXTRA_RESULT_CODE = "result_code"
        const val EXTRA_RESULT_DATA = "result_data"
        private const val CHANNEL = "flyace_capture"
        private const val NOTIFICATION_ID = 41
    }
    private var projection: MediaProjection? = null
    private var reader: ImageReader? = null
    private var display: VirtualDisplay? = null
    private var worker: HandlerThread? = null
    private var handler: Handler? = null
    private val busy = AtomicBoolean(false)
    private val recognizer by lazy { TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS) }
    private lateinit var store: RoundStore
    private var lastCandidate = ""
    private var stableCount = 0
    private var lastCaptureAt = 0L
    private var stopping = false

    override fun onCreate() {
        super.onCreate()
        store = RoundStore(this)
        createChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopCapture()
            return START_NOT_STICKY
        }
        if (intent?.action == ACTION_START && projection == null) {
            startForeground(NOTIFICATION_ID, notification("جارٍ تهيئة مراقبة سجل النتائج"))
            val code = intent.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED)
            val data = if (Build.VERSION.SDK_INT >= 33)
                intent.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
            else @Suppress("DEPRECATION") intent.getParcelableExtra(EXTRA_RESULT_DATA)
            if (data != null) startCapture(code, data) else stopCapture()
        }
        return START_NOT_STICKY
    }

    private fun startCapture(resultCode: Int, data: Intent) {
        try {
            val manager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            projection = manager.getMediaProjection(resultCode, data)
            val metrics = DisplayMetrics()
            @Suppress("DEPRECATION")
            (getSystemService(Context.WINDOW_SERVICE) as WindowManager).defaultDisplay.getRealMetrics(metrics)
            val width = metrics.widthPixels
            val height = metrics.heightPixels
            reader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2)
            worker = HandlerThread("FlyaceOCR").also { it.start() }
            handler = Handler(worker!!.looper)
            reader!!.setOnImageAvailableListener({ source -> processFrame(source) }, handler)
            projection!!.registerCallback(object : MediaProjection.Callback() {
                override fun onStop() { stopCapture() }
            }, handler)
            display = projection!!.createVirtualDisplay(
                "FLYACE-analysis", width, height, metrics.densityDpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, reader!!.surface, null, handler
            )
            updateNotification("المراقبة تعمل — تحليل الجزء السفلي من الشاشة")
        } catch (_: Exception) {
            stopCapture()
        }
    }

    private fun processFrame(source: ImageReader) {
        val image = try { source.acquireLatestImage() } catch (_: Exception) { null } ?: return
        if (!busy.compareAndSet(false, true)) { image.close(); return }
        val now = System.currentTimeMillis()
        if (now - lastCaptureAt < 1400L) { image.close(); busy.set(false); return }
        lastCaptureAt = now
        var crop: Bitmap? = null
        try {
            val bitmap = imageToBitmap(image)
            image.close()
            if (bitmap == null) { busy.set(false); return }
            // Conservative initial ROI: lower 32% only; exact game-strip calibration remains required.
            val top = (bitmap.height * 0.68f).toInt()
            val cropBitmap = Bitmap.createBitmap(bitmap, 0, top, bitmap.width, max(1, bitmap.height - top))
            crop = cropBitmap
            bitmap.recycle()
            recognizer.process(InputImage.fromBitmap(cropBitmap, 0))
                .addOnSuccessListener { result ->
                    val candidates = Regex("(?i)(\\d{1,5}(?:[.,]\\d{1,2})?)\\s*[x×]")
                        .findAll(result.text)
                        .mapNotNull { it.groupValues[1].replace(',', '.').toDoubleOrNull() }
                        .filter { it >= 1.0 && it <= 100000.0 }
                        .distinctBy { String.format(Locale.US, "%.2f", it) }
                        .toList()
                    if (candidates.size == 1) {
                        val value = candidates.first()
                        val key = String.format(Locale.US, "%.2f", value)
                        if (key == lastCandidate) stableCount++ else { lastCandidate = key; stableCount = 1 }
                        if (stableCount >= 2) {
                            store.insert(value, result.text)
                            updateNotification("المراقبة تعمل — " + store.count() + " نتيجة محفوظة")
                            stableCount = 0
                        }
                    } else { lastCandidate = ""; stableCount = 0 }
                    crop?.recycle()
                    busy.set(false)
                }
                .addOnFailureListener {
                    crop?.recycle()
                    busy.set(false)
                }
        } catch (_: Exception) {
            try { image.close() } catch (_: Exception) {}
            try { crop?.recycle() } catch (_: Exception) {}
            busy.set(false)
        }
    }

    private fun imageToBitmap(image: Image): Bitmap? {
        val plane = image.planes.firstOrNull() ?: return null
        val buffer = plane.buffer
        val pixelStride = plane.pixelStride
        val rowPadding = plane.rowStride - pixelStride * image.width
        val padded = Bitmap.createBitmap(image.width + rowPadding / pixelStride, image.height, Bitmap.Config.ARGB_8888)
        padded.copyPixelsFromBuffer(buffer)
        val cropped = Bitmap.createBitmap(padded, 0, 0, image.width, image.height)
        padded.recycle()
        return cropped
    }

    private fun stopCapture() {
        if (stopping) return
        stopping = true
        try { display?.release() } catch (_: Exception) {}
        display = null
        try { reader?.setOnImageAvailableListener(null, null); reader?.close() } catch (_: Exception) {}
        reader = null
        val oldProjection = projection
        projection = null
        try { oldProjection?.stop() } catch (_: Exception) {}
        try { recognizer.close() } catch (_: Exception) {}
        worker?.quitSafely()
        worker = null
        handler = null
        try { stopForeground(STOP_FOREGROUND_REMOVE) } catch (_: Exception) {}
        stopSelf()
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            val channel = NotificationChannel(CHANNEL, "مراقبة FLYACE", NotificationManager.IMPORTANCE_LOW)
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private fun notification(message: String): Notification {
        val stop = Intent(this, ScreenCaptureService::class.java).setAction(ACTION_STOP)
        val pending = PendingIntent.getService(this, 42, stop, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_menu_view)
            .setContentTitle("FLYACE Pattern Hunter")
            .setContentText(message)
            .setOngoing(true)
            .addAction(Notification.Action.Builder(null, "إيقاف", pending).build())
            .build()
    }
    private fun updateNotification(message: String) {
        try { getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification(message)) } catch (_: Exception) {}
    }
    override fun onBind(intent: Intent?) = null
    override fun onDestroy() {
        if (!stopping && projection != null) stopCapture()
        super.onDestroy()
    }
}
