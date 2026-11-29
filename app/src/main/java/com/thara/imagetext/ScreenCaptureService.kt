package com.thara.imagetext

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.ClipData
import android.content.ClipboardManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.DisplayMetrics
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.TextView
import android.text.Selection
import android.text.Spannable
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.graphics.Typeface
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

class ScreenCaptureService : Service() {
    companion object {
        const val EXTRA_RESULT_CODE = "capture_result_code"
        const val EXTRA_RESULT_DATA = "capture_result_data"
        const val ACTION_STOP_CAPTURE = "com.thara.imagetext.STOP_CAPTURE"
        const val ACTION_SHOW_BUBBLE = "com.thara.imagetext.SHOW_BUBBLE"
        private const val PREFS = "ocr_settings"
        private const val PREF_CAPTURE_ACTIVE = "capture_active"
        private const val NOTIFICATION_ID = 701
        private const val CHANNEL_ID = "screen_ocr_capture"
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private lateinit var windowManager: WindowManager
    private var projection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private var bubble: TextView? = null
    private var closeTarget: TextView? = null
    private var selectionView: SelectionOverlayView? = null
    private var resultPanel: View? = null
    private var screenWidth = 0
    private var screenHeight = 0
    private var density = 1
    private val recognizer by lazy { TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS) }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP_CAPTURE) {
            getSharedPreferences(PREFS, MODE_PRIVATE).edit().putBoolean(PREF_CAPTURE_ACTIVE, false).apply()
            stopSelf()
            return START_NOT_STICKY
        }
        if (intent?.action == ACTION_SHOW_BUBBLE) {
            if (projection != null) showFloatingBubble()
            return if (projection != null) START_STICKY else START_NOT_STICKY
        }
        if (projection != null) return START_STICKY
        val resultCode = intent?.getIntExtra(EXTRA_RESULT_CODE, 0) ?: 0
        val data = if (Build.VERSION.SDK_INT >= 33) {
            intent?.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent?.getParcelableExtra(EXTRA_RESULT_DATA) as? Intent
        }
        if (data == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        createNotificationChannel()
        val notification = buildNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIFICATION_ID, notification, android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val metrics = DisplayMetrics()
        @Suppress("DEPRECATION")
        windowManager.defaultDisplay.getRealMetrics(metrics)
        screenWidth = metrics.widthPixels
        screenHeight = metrics.heightPixels
        density = metrics.densityDpi
        try {
            val manager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            projection = manager.getMediaProjection(resultCode, data)
            getSharedPreferences(PREFS, MODE_PRIVATE).edit().putBoolean(PREF_CAPTURE_ACTIVE, true).apply()
            projection?.registerCallback(object : MediaProjection.Callback() {
                override fun onStop() { stopSelf() }
            }, mainHandler)
            imageReader = ImageReader.newInstance(screenWidth, screenHeight, PixelFormat.RGBA_8888, 3)
            virtualDisplay = projection?.createVirtualDisplay(
                "ImageTextExtractor",
                screenWidth,
                screenHeight,
                density,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                imageReader?.surface,
                null,
                mainHandler
            )
            showFloatingBubble()
        } catch (error: Exception) {
            android.util.Log.e("ScreenCaptureService", "Could not start screen capture", error)
            stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(CHANNEL_ID, "Screen text capture", NotificationManager.IMPORTANCE_LOW)
            (getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).createNotificationChannel(channel)
        }
    }

    private fun buildNotification(): Notification {
        val stopIntent = Intent(this, ScreenCaptureService::class.java).setAction(ACTION_STOP_CAPTURE)
        val stopPending = PendingIntent.getService(this, 702, stopIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) Notification.Builder(this, CHANNEL_ID) else Notification.Builder(this)
        return builder
            .setSmallIcon(android.R.drawable.ic_menu_camera)
            .setContentTitle("Image Text Extractor is ready")
            .setContentText("Floating OCR stays active until you press Stop.")
            .setOngoing(true)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Stop", stopPending)
            .build()
    }

    private fun showFloatingBubble() {
        if (bubble != null) return
        val view = TextView(this).apply {
            text = "T"
            textSize = 22f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setBackgroundColor(0xEE5146D8.toInt())
            elevation = 12f
            setPadding(dp(12), dp(12), dp(12), dp(12))
        }
        val params = WindowManager.LayoutParams(
            dp(58), dp(58),
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY else WindowManager.LayoutParams.TYPE_PHONE,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = screenWidth - dp(76)
            y = screenHeight / 3
        }
        var downX = 0f
        var downY = 0f
        var startX = 0
        var startY = 0
        var moved = false
        var closeZoneVisible = false
        view.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX; downY = event.rawY
                    startX = params.x; startY = params.y; moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - downX).toInt()
                    val dy = (event.rawY - downY).toInt()
                    if (kotlin.math.abs(dx) + kotlin.math.abs(dy) > dp(6)) moved = true
                    params.x = (startX + dx).coerceIn(0, (screenWidth - params.width).coerceAtLeast(0))
                    params.y = (startY + dy).coerceIn(0, (screenHeight - params.height).coerceAtLeast(0))
                    try { windowManager.updateViewLayout(view, params) } catch (_: Exception) {}
                    if (!closeZoneVisible) { showCloseTarget(); closeZoneVisible = true }
                    updateCloseTargetHighlight(params.x + params.width / 2, params.y + params.height / 2)
                    true
                }
                MotionEvent.ACTION_UP -> {
                    hideCloseTarget()
                    val bubbleCenterX = params.x + params.width / 2
                    val bubbleCenterY = params.y + params.height / 2
                    val overCloseTarget = bubbleCenterX in (screenWidth / 2 - dp(76))..(screenWidth / 2 + dp(76)) && bubbleCenterY >= screenHeight - dp(125)
                    if (moved && overCloseTarget) {
                        removeBubble()
                        android.widget.Toast.makeText(this@ScreenCaptureService, "Floating OCR bubble closed. Re-enable it from the app.", android.widget.Toast.LENGTH_SHORT).show()
                    } else if (!moved) showSelectionOverlay()
                    true
                }
                else -> true
            }
        }
        bubble = view
        try { windowManager.addView(view, params) } catch (error: Exception) {
            bubble = null
            android.util.Log.e("ScreenCaptureService", "Overlay permission unavailable", error)
        }
    }

    private fun showCloseTarget() {
        if (closeTarget != null) return
        val target = TextView(this).apply {
            text = "×"
            textSize = 32f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setBackgroundColor(0xFFE04455.toInt())
            elevation = dp(18).toFloat()
        }
        val targetParams = WindowManager.LayoutParams(
            dp(68), dp(68),
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY else WindowManager.LayoutParams.TYPE_PHONE,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL; y = dp(28) }
        closeTarget = target
        try { windowManager.addView(target, targetParams) } catch (_: Exception) { closeTarget = null }
    }

    private fun updateCloseTargetHighlight(centerX: Int, centerY: Int) {
        val target = closeTarget ?: return
        val overTarget = centerX in (screenWidth / 2 - dp(76))..(screenWidth / 2 + dp(76)) && centerY >= screenHeight - dp(125)
        target.setBackgroundColor(if (overTarget) 0xFFB91C3A.toInt() else 0xFFE04455.toInt())
        target.text = if (overTarget) "✓" else "×"
    }

    private fun hideCloseTarget() {
        closeTarget?.let { try { windowManager.removeView(it) } catch (_: Exception) {} }
        closeTarget = null
    }

    private fun showSelectionOverlay() {
        if (selectionView != null) return
        val overlay = SelectionOverlayView(this) { selection ->
            selectionView?.let { try { windowManager.removeView(it) } catch (_: Exception) {} }
            selectionView = null
            mainHandler.postDelayed({ captureSelectedArea(selection) }, 350)
        }
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY else WindowManager.LayoutParams.TYPE_PHONE,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.TOP or Gravity.START }
        selectionView = overlay
        try { windowManager.addView(overlay, params) } catch (error: Exception) {
            selectionView = null
            android.util.Log.e("ScreenCaptureService", "Could not show selection overlay", error)
            showFloatingBubble()
        }
        overlay.onCancel = {
            selectionView?.let { try { windowManager.removeView(it) } catch (_: Exception) {} }
            selectionView = null
            showFloatingBubble()
        }
    }

    private fun captureSelectedArea(selection: SelectionData) {
        try {
            val image = imageReader?.acquireLatestImage()
            if (image == null) {
                showFloatingBubble()
                android.widget.Toast.makeText(this, "Could not capture screen. Try again.", android.widget.Toast.LENGTH_SHORT).show()
                return
            }
            val fullBitmap = imageToBitmap(image)
            image.close()
            if (fullBitmap == null) {
                showFloatingBubble()
                return
            }
            val bounds = RectF(selection.bounds)
            bounds.left = max(0f, bounds.left)
            bounds.top = max(0f, bounds.top)
            bounds.right = min(fullBitmap.width.toFloat(), bounds.right)
            bounds.bottom = min(fullBitmap.height.toFloat(), bounds.bottom)
            val left = bounds.left.toInt()
            val top = bounds.top.toInt()
            val right = ceil(bounds.right).toInt()
            val bottom = ceil(bounds.bottom).toInt()
            if (right <= left || bottom <= top) {
                fullBitmap.recycle()
                showFloatingBubble()
                return
            }
            val crop = Bitmap.createBitmap(fullBitmap, left, top, right - left, bottom - top)
            fullBitmap.recycle()
            if (selection.mode == SelectionMode.FREEHAND && selection.path != null) {
                val localPath = Path(selection.path)
                val matrix = Matrix().apply { setTranslate(-left.toFloat(), -top.toFloat()) }
                localPath.transform(matrix)
                val masked = Bitmap.createBitmap(crop.width, crop.height, Bitmap.Config.ARGB_8888)
                val canvas = Canvas(masked)
                canvas.drawColor(Color.WHITE)
                canvas.save()
                canvas.clipPath(localPath)
                canvas.drawBitmap(crop, 0f, 0f, Paint(Paint.ANTI_ALIAS_FLAG))
                canvas.restore()
                crop.recycle()
                runOcr(masked)
            } else {
                runOcr(crop)
            }
        } catch (error: Exception) {
            android.util.Log.e("ScreenCaptureService", "Screen crop failed", error)
            showFloatingBubble()
            android.widget.Toast.makeText(this, "Screen capture failed. Please try again.", android.widget.Toast.LENGTH_SHORT).show()
        }
    }

    private fun imageToBitmap(image: Image): Bitmap? {
        val plane = image.planes.firstOrNull() ?: return null
        val buffer = plane.buffer
        val pixelStride = plane.pixelStride
        val rowStride = plane.rowStride
        val paddedWidth = rowStride / pixelStride
        val padded = Bitmap.createBitmap(paddedWidth, image.height, Bitmap.Config.ARGB_8888)
        buffer.rewind()
        padded.copyPixelsFromBuffer(buffer)
        val result = Bitmap.createBitmap(padded, 0, 0, min(screenWidth, padded.width), min(screenHeight, padded.height))
        padded.recycle()
        return result
    }

    private fun runOcr(bitmap: Bitmap) {
        android.widget.Toast.makeText(this, "Extracting selected text…", android.widget.Toast.LENGTH_SHORT).show()
        try {
            val enhanced = enhanceForOcr(bitmap)
            bitmap.recycle()
            recognizer.process(InputImage.fromBitmap(enhanced, 0))
                .addOnSuccessListener { result ->
                    val text = result.text.trim()
                    enhanced.recycle()
                    showFloatingBubble()
                    showResultPanel(text)
                }
                .addOnFailureListener { error ->
                    enhanced.recycle()
                    android.widget.Toast.makeText(this, "OCR failed: ${error.localizedMessage ?: "Try again."}", android.widget.Toast.LENGTH_LONG).show()
                    showFloatingBubble()
                }
        } catch (error: Exception) {
            if (!bitmap.isRecycled) bitmap.recycle()
            showFloatingBubble()
        }
    }

    private fun enhanceForOcr(source: Bitmap): Bitmap {
        val factor = if (source.width < 1200 || source.height < 900) 2f else 1.25f
        val w = (source.width * factor).toInt().coerceAtMost(4096)
        val h = (source.height * factor).toInt().coerceAtMost(4096)
        val output = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        val matrix = Matrix().apply { setScale(w / source.width.toFloat(), h / source.height.toFloat()) }
        canvas.drawBitmap(source, matrix, paint)
        val pixels = IntArray(w * h)
        output.getPixels(pixels, 0, w, 0, 0, w, h)
        for (i in pixels.indices) {
            val c = pixels[i]
            val gray = ((Color.red(c) * 30 + Color.green(c) * 59 + Color.blue(c) * 11) / 100)
            val adjusted = ((gray - 128) * 1.2f + 128).toInt().coerceIn(0, 255)
            pixels[i] = Color.rgb(adjusted, adjusted, adjusted)
        }
        output.setPixels(pixels, 0, w, 0, 0, w, h)
        return output
    }

    private fun showResultPanel(text: String) {
        removeResultPanel()
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(14))
            setBackgroundColor(Color.WHITE)
            elevation = dp(18).toFloat()
        }
        val heading = TextView(this).apply {
            this.text = "Extracted text"
            textSize = 18f
            setTextColor(Color.rgb(25, 35, 52))
            setTypeface(null, Typeface.BOLD)
        }
        val scroll = ScrollView(this)
        val content = TextView(this).apply {
            this.text = if (text.isBlank()) "No readable text found. Try a larger or clearer area." else text
            textSize = 16f
            setTextColor(Color.rgb(25, 35, 52))
            setTextIsSelectable(true)
            setPadding(0, dp(12), 0, dp(12))
        }
        scroll.addView(content)
        root.addView(heading)
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        val actions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        val copy = Button(this).apply {
            this.text = "Copy"
            isEnabled = text.isNotBlank()
            setOnClickListener {
                (getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("Extracted text", text))
                android.widget.Toast.makeText(this@ScreenCaptureService, "Text copied", android.widget.Toast.LENGTH_SHORT).show()
            }
        }
        val select = Button(this).apply { this.text = "Select all"; setOnClickListener { content.requestFocus(); (content.text as? Spannable)?.let { Selection.selectAll(it) } } }
        val share = Button(this).apply {
            this.text = "Share"
            isEnabled = text.isNotBlank()
            setOnClickListener {
                val send = Intent(Intent.ACTION_SEND).apply { type = "text/plain"; putExtra(Intent.EXTRA_TEXT, text) }
                startActivity(Intent.createChooser(send, "Share extracted text").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        }
        val done = Button(this).apply { this.text = "Done"; setOnClickListener { removeResultPanel() } }
        actions.addView(copy, LinearLayout.LayoutParams(0, dp(48), 1f))
        actions.addView(select, LinearLayout.LayoutParams(0, dp(48), 1f))
        actions.addView(share, LinearLayout.LayoutParams(0, dp(48), 1f))
        actions.addView(done, LinearLayout.LayoutParams(0, dp(48), 1f))
        root.addView(actions)
        val params = WindowManager.LayoutParams(
            (resources.displayMetrics.widthPixels - dp(28)).coerceAtLeast(dp(260)),
            (resources.displayMetrics.heightPixels * 0.62f).toInt(),
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY else WindowManager.LayoutParams.TYPE_PHONE,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.CENTER }
        resultPanel = root
        try { windowManager.addView(root, params) } catch (_: Exception) { resultPanel = null }
    }

    private fun removeResultPanel() {
        resultPanel?.let { try { windowManager.removeView(it) } catch (_: Exception) {} }
        resultPanel = null
    }

    private fun removeBubble() {
        bubble?.let { try { windowManager.removeView(it) } catch (_: Exception) {} }
        bubble = null
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    override fun onDestroy() {
        getSharedPreferences(PREFS, MODE_PRIVATE).edit().putBoolean(PREF_CAPTURE_ACTIVE, false).apply()
        selectionView?.let { try { windowManager.removeView(it) } catch (_: Exception) {} }
        selectionView = null
        hideCloseTarget()
        removeResultPanel()
        removeBubble()
        virtualDisplay?.release()
        virtualDisplay = null
        imageReader?.close()
        imageReader = null
        projection?.stop()
        projection = null
        recognizer.close()
        super.onDestroy()
    }
}
