package com.thara.imagetext

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Bundle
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

    private val recognizer by lazy {
        TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    }

    private lateinit var imagePreview: ImageView
    private lateinit var resultText: TextView
    private lateinit var statusText: TextView
    private lateinit var progressBar: ProgressBar
    private lateinit var copyButton: Button
    private lateinit var selectAllButton: Button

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
        val page = ScrollView(this).apply {
            setBackgroundColor(0xFFF7F8FA.toInt())
            isFillViewport = true
        }

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(24), dp(20), dp(28))
        }

        val title = TextView(this).apply {
            text = "Image Text Extractor"
            textSize = 25f
            setTextColor(0xFF172033.toInt())
            setTypeface(null, android.graphics.Typeface.BOLD)
        }

        val subtitle = TextView(this).apply {
            text = "Share an image to extract its text automatically."
            textSize = 14f
            setTextColor(0xFF667085.toInt())
        }

        imagePreview = ImageView(this).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            adjustViewBounds = true
            visibility = View.GONE
            setBackgroundColor(0xFFE9EDF3.toInt())
        }

        statusText = TextView(this).apply {
            text = "No image received yet. Share an image from Gallery or Photos."
            textSize = 14f
            setTextColor(0xFF475467.toInt())
            setPadding(0, dp(18), 0, dp(10))
        }

        progressBar = ProgressBar(this).apply {
            visibility = View.GONE
        }

        val sectionTitle = TextView(this).apply {
            text = "EXTRACTED TEXT"
            textSize = 12f
            setTextColor(0xFF667085.toInt())
            setTypeface(null, android.graphics.Typeface.BOLD)
            setPadding(0, dp(18), 0, dp(8))
        }

        resultText = TextView(this).apply {
            text = "Your extracted text will appear here."
            textSize = 16f
            setTextColor(0xFF172033.toInt())
            setTextIsSelectable(true)
            setPadding(dp(14), dp(14), dp(14), dp(14))
            setBackgroundColor(0xFFFFFFFF.toInt())
            minHeight = dp(180)
            gravity = Gravity.TOP or Gravity.START
            setTextIsSelectable(true)
        }

        copyButton = Button(this).apply {
            text = "Copy"
            isEnabled = false
            setOnClickListener { copyText() }
        }

        selectAllButton = Button(this).apply {
            text = "Select All"
            isEnabled = false
            setOnClickListener {
                val length = resultText.text.length
                if (length > 0) {
                    resultText.requestFocus()
                    val selectableText = resultText.text as? android.text.Spannable
                    selectableText?.let {
                        android.text.Selection.setSelection(it, 0, length)
                    }
                }
            }
        }

        val actions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            addView(copyButton, LinearLayout.LayoutParams(0, dp(52), 1f).apply {
                marginEnd = dp(6)
            })
            addView(selectAllButton, LinearLayout.LayoutParams(0, dp(52), 1f).apply {
                marginStart = dp(6)
            })
        }

        content.addView(title)
        content.addView(subtitle, spacedParams(top = 6, bottom = 18))
        content.addView(imagePreview, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply {
            bottomMargin = dp(10)
        })
        content.addView(statusText)
        content.addView(progressBar, spacedParams(bottom = 8))
        content.addView(sectionTitle)
        content.addView(resultText, spacedParams(bottom = 12))
        content.addView(actions)

        page.addView(content)
        setContentView(page)
    }

    private fun handleIncomingIntent(incoming: Intent?) {
        val uri = getSharedImage(incoming)
        if (uri != null) {
            showImageAndExtract(uri)
        }
    }

    @Suppress("DEPRECATION")
    private fun getSharedImage(incoming: Intent?): Uri? {
        if (incoming == null) return null

        return when (incoming.action) {
            Intent.ACTION_SEND -> {
                if (Build.VERSION.SDK_INT >= 33) {
                    incoming.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
                } else {
                    incoming.getParcelableExtra(Intent.EXTRA_STREAM) as? Uri
                } ?: incoming.clipData?.getItemAt(0)?.uri
            }

            Intent.ACTION_SEND_MULTIPLE -> {
                val items = if (Build.VERSION.SDK_INT >= 33) {
                    incoming.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java)
                } else {
                    incoming.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM)
                }
                items?.firstOrNull() ?: incoming.clipData?.getItemAt(0)?.uri
            }

            else -> incoming.data
        }
    }

    private fun showImageAndExtract(uri: Uri) {
        try {
            contentResolver.openInputStream(uri)?.use { stream ->
                val bitmap = BitmapFactory.decodeStream(stream)
                imagePreview.setImageBitmap(bitmap)
                imagePreview.visibility = View.VISIBLE
            }
        } catch (_: Exception) {
            imagePreview.visibility = View.GONE
        }

        resultText.text = ""
        copyButton.isEnabled = false
        selectAllButton.isEnabled = false
        statusText.text = "Reading image..."
        progressBar.visibility = View.VISIBLE

        try {
            val image = InputImage.fromFilePath(this, uri)
            recognizer.process(image)
                .addOnSuccessListener { visionText ->
                    progressBar.visibility = View.GONE
                    val extracted = visionText.text.trim()
                    resultText.text = extracted
                    if (extracted.isBlank()) {
                        statusText.text = "No readable text found in this image."
                        Toast.makeText(this, "No text found", Toast.LENGTH_SHORT).show()
                    } else {
                        statusText.text = "Text extracted successfully."
                        copyButton.isEnabled = true
                        selectAllButton.isEnabled = true
                    }
                }
                .addOnFailureListener { error ->
                    progressBar.visibility = View.GONE
                    statusText.text = "Could not extract text: ${error.localizedMessage ?: "Please try another image."}"
                }
        } catch (error: Exception) {
            progressBar.visibility = View.GONE
            statusText.text = "Unable to open this image: ${error.localizedMessage ?: "Unknown error"}"
        }
    }

    private fun copyText() {
        val text = resultText.text.toString()
        if (text.isBlank()) return

        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("Extracted text", text))
        Toast.makeText(this, "Text copied", Toast.LENGTH_SHORT).show()
    }

    private fun spacedParams(top: Int = 0, bottom: Int = 0) =
        LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply {
            topMargin = dp(top)
            bottomMargin = dp(bottom)
        }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()

    override fun onDestroy() {
        recognizer.close()
        super.onDestroy()
    }
}
