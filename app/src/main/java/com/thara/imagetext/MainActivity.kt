package com.thara.imagetext

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions

class MainActivity : Activity() {

    private val recognizer by lazy { TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS) }
    private lateinit var imagePreview: ImageView
    private lateinit var resultText: TextView
    private lateinit var statusText: TextView
    private lateinit var progressBar: ProgressBar
    private lateinit var copyButton: Button
    private lateinit var selectAllButton: Button
    private lateinit var stopCaptureButton: Button
    private lateinit var shareButton: Button
    private lateinit var themeButton: Button

    companion object {
        const val ACTION_OCR_RESULT = "com.thara.imagetext.OCR_RESULT"
        const val EXTRA_OCR_TEXT = "ocr_text"
        private const val REQUEST_OVERLAY = 901
        private const val REQUEST_SCREEN_CAPTURE = 902
        private const val PREFS = "ocr_settings"
        private const val PREF_CAPTURE_ACTIVE = "capture_active"
        private const val PREF_DARK_MODE = "dark_mode"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        createScreen()
        handleIncomingIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun createScreen() {
        val dark = getSharedPreferences(PREFS, MODE_PRIVATE).getBoolean(PREF_DARK_MODE, false)
        val pageColor = if (dark) 0xFF111827.toInt() else 0xFFF4F5FB.toInt()
        val textColor = if (dark) 0xFFF3F4F6.toInt() else 0xFF18213A.toInt()
        val cardColor = if (dark) 0xFF1F2937.toInt() else 0xFFFFFFFF.toInt()
        val page = ScrollView(this).apply { setBackgroundColor(pageColor); isFillViewport = true }
        val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(24), dp(20), dp(28)) }
        val title = TextView(this).apply {
            text = "Image Text Extractor"; textSize = 27f; setTextColor(textColor)
            setTypeface(null, android.graphics.Typeface.BOLD)
        }
        val subtitle = TextView(this).apply {
            text = "Extract text from images or anything on your screen."; textSize = 14f; setTextColor(0xFF667085.toInt())
        }
        val captureButton = Button(this).apply {
            text = "Start floating OCR"
            setOnClickListener { beginCaptureFlow() }
        }
        imagePreview = ImageView(this).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER; adjustViewBounds = true
            visibility = View.GONE; setBackgroundColor(0xFFE8EAF6.toInt())
        }
        statusText = TextView(this).apply {
            text = "Share an image or tap Capture text from screen."
            textSize = 14f; setTextColor(0xFF475467.toInt()); setPadding(0, dp(18), 0, dp(10))
        }
        progressBar = ProgressBar(this).apply { visibility = View.GONE }
        val sectionTitle = TextView(this).apply {
            text = "EXTRACTED TEXT"; textSize = 12f; setTextColor(0xFF667085.toInt())
            setTypeface(null, android.graphics.Typeface.BOLD); setPadding(0, dp(18), 0, dp(8))
        }
        resultText = TextView(this).apply {
            text = "Your extracted text will appear here."; textSize = 16f
            setTextColor(textColor); setTextIsSelectable(true)
            setPadding(dp(16), dp(16), dp(16), dp(16)); setBackgroundColor(cardColor); elevation = dp(2).toFloat()
            minHeight = dp(180); gravity = Gravity.TOP or Gravity.START
        }
        copyButton = Button(this).apply { text = "Copy"; isEnabled = false; setOnClickListener { copyText() } }
        selectAllButton = Button(this).apply {
            text = "Select All"; isEnabled = false
            setOnClickListener {
                val length = resultText.text.length
                if (length > 0) {
                    resultText.requestFocus()
                    (resultText.text as? android.text.Spannable)?.let {
                        android.text.Selection.setSelection(it, 0, length)
                    }
                }
            }
        }
        shareButton = Button(this).apply {
            text = "Share text"; isEnabled = false
            setOnClickListener { shareExtractedText() }
        }
        themeButton = Button(this).apply {
            text = if (dark) "Switch to light theme" else "Switch to dark theme"
            setOnClickListener {
                getSharedPreferences(PREFS, MODE_PRIVATE).edit().putBoolean(PREF_DARK_MODE, !dark).apply()
                recreate()
            }
        }
        stopCaptureButton = Button(this).apply {
            text = "Disable floating OCR"
            setOnClickListener {
                stopService(Intent(this@MainActivity, ScreenCaptureService::class.java).apply {
                    action = ScreenCaptureService.ACTION_STOP_CAPTURE
                })
                statusText.text = "Floating OCR has been disabled. Tap Start floating OCR to enable it again."
                Toast.makeText(this@MainActivity, "Floating OCR disabled", Toast.LENGTH_SHORT).show()
            }
        }
        val actions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER
            addView(copyButton, LinearLayout.LayoutParams(0, dp(52), 1f).apply { marginEnd = dp(6) })
            addView(selectAllButton, LinearLayout.LayoutParams(0, dp(52), 1f).apply { marginStart = dp(6) })
        }
        content.addView(title)
        content.addView(subtitle, spacedParams(top = 6, bottom = 10))
        content.addView(captureButton, spacedParams(bottom = 14))
        content.addView(imagePreview, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) })
        content.addView(statusText)
        content.addView(progressBar, spacedParams(bottom = 8))
        content.addView(sectionTitle)
        content.addView(resultText, spacedParams(bottom = 12))
        content.addView(actions)
        content.addView(shareButton, spacedParams(top = 8))
        content.addView(themeButton, spacedParams(top = 8))
        content.addView(stopCaptureButton, spacedParams(top = 8))
        page.addView(content)
        setContentView(page)
    }

    private fun beginCaptureFlow() {
        val prefs = getSharedPreferences(PREFS, MODE_PRIVATE)
        if (prefs.getBoolean(PREF_CAPTURE_ACTIVE, false)) {
            startService(Intent(this, ScreenCaptureService::class.java).setAction(ScreenCaptureService.ACTION_SHOW_BUBBLE))
            statusText.text = "Floating OCR bubble restored."
            return
        }
        if (!Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "Allow display over other apps to use the floating OCR button.", Toast.LENGTH_LONG).show()
            startActivityForResult(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")), REQUEST_OVERLAY)
            return
        }
        requestScreenCapture()
    }

    private fun requestScreenCapture() {
        val manager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        startActivityForResult(manager.createScreenCaptureIntent(), REQUEST_SCREEN_CAPTURE)
    }

    @Deprecated("Legacy activity result API is used for broad Android compatibility")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQUEST_OVERLAY) {
            if (Settings.canDrawOverlays(this)) requestScreenCapture()
            else Toast.makeText(this, "Overlay permission is required.", Toast.LENGTH_SHORT).show()
        } else if (requestCode == REQUEST_SCREEN_CAPTURE) {
            if (resultCode == RESULT_OK && data != null) {
                val serviceIntent = Intent(this, ScreenCaptureService::class.java).apply {
                    putExtra(ScreenCaptureService.EXTRA_RESULT_CODE, resultCode)
                    putExtra(ScreenCaptureService.EXTRA_RESULT_DATA, data)
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(serviceIntent)
                else startService(serviceIntent)
                statusText.text = "Floating OCR is active. Drag the bubble to the bottom X to close it."
                Toast.makeText(this, "Floating OCR is ready", Toast.LENGTH_LONG).show()
            } else {
                statusText.text = "Screen capture permission was not granted."
            }
        }
    }

    private fun handleIncomingIntent(incoming: Intent?) {
        if (incoming?.action == ACTION_OCR_RESULT) {
            val extracted = incoming.getStringExtra(EXTRA_OCR_TEXT).orEmpty()
            showExtractedText(extracted)
            return
        }
        val uri = getSharedImage(incoming)
        if (uri != null) showImageAndExtract(uri)
    }

    @Suppress("DEPRECATION")
    private fun getSharedImage(incoming: Intent?): Uri? {
        if (incoming == null) return null
        return when (incoming.action) {
            Intent.ACTION_SEND -> {
                (if (Build.VERSION.SDK_INT >= 33) {
                    incoming.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
                } else {
                    incoming.getParcelableExtra(Intent.EXTRA_STREAM) as? Uri
                }) ?: incoming.clipData?.getItemAt(0)?.uri
            }
            Intent.ACTION_SEND_MULTIPLE -> {
                val items = if (Build.VERSION.SDK_INT >= 33) incoming.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java)
                else incoming.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM)
                items?.firstOrNull() ?: incoming.clipData?.getItemAt(0)?.uri
            }
            else -> incoming.data
        }
    }

    private fun showImageAndExtract(uri: Uri) {
        try {
            contentResolver.openInputStream(uri)?.use { imagePreview.setImageBitmap(BitmapFactory.decodeStream(it)) }
            imagePreview.visibility = View.VISIBLE
        } catch (_: Exception) { imagePreview.visibility = View.GONE }
        resultText.text = ""; copyButton.isEnabled = false; selectAllButton.isEnabled = false; shareButton.isEnabled = false
        statusText.text = "Reading image..."; progressBar.visibility = View.VISIBLE
        try {
            recognizer.process(InputImage.fromFilePath(this, uri))
                .addOnSuccessListener { showExtractedText(it.text.trim()) }
                .addOnFailureListener { error ->
                    progressBar.visibility = View.GONE
                    statusText.text = "Could not extract text: ${error.localizedMessage ?: "Please try another image."}"
                }
        } catch (error: Exception) {
            progressBar.visibility = View.GONE
            statusText.text = "Unable to open this image: ${error.localizedMessage ?: "Unknown error"}"
        }
    }

    private fun showExtractedText(extracted: String) {
        progressBar.visibility = View.GONE
        resultText.text = extracted
        shareButton.isEnabled = extracted.isNotBlank()
        if (extracted.isBlank()) {
            statusText.text = "No readable text found in the selected area."
            copyButton.isEnabled = false; selectAllButton.isEnabled = false
        } else {
            statusText.text = "Text extracted successfully."
            copyButton.isEnabled = true; selectAllButton.isEnabled = true
        }
    }

    private fun shareExtractedText() {
        val value = resultText.text.toString()
        if (value.isBlank()) return
        val send = Intent(Intent.ACTION_SEND).apply { type = "text/plain"; putExtra(Intent.EXTRA_TEXT, value) }
        startActivity(Intent.createChooser(send, "Share extracted text"))
    }

    private fun copyText() {
        val text = resultText.text.toString()
        if (text.isBlank()) return
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("Extracted text", text))
        Toast.makeText(this, "Text copied", Toast.LENGTH_SHORT).show()
    }

    private fun spacedParams(top: Int = 0, bottom: Int = 0) =
        LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(top); bottomMargin = dp(bottom) }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    override fun onDestroy() {
        recognizer.close()
        super.onDestroy()
    }
}
