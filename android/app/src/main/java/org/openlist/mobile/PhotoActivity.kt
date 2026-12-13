package org.openlist.mobile

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Bundle
import android.view.Gravity
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException

class PhotoActivity : AppCompatActivity() {
    private var scale = 1f
    private var offsetX = 0f
    private var offsetY = 0f
    private var lastX = 0f
    private var lastY = 0f
    private lateinit var image: ImageView
    private lateinit var detector: ScaleGestureDetector
    private lateinit var loading: ProgressBar
    private val client by lazy { OkHttpClient() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val uri = intent.data ?: run { finish(); return }
        window.statusBarColor = android.graphics.Color.BLACK
        window.navigationBarColor = android.graphics.Color.BLACK
        image = ImageView(this).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            setBackgroundColor(android.graphics.Color.BLACK)
        }
        detector = ScaleGestureDetector(this, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(detector: ScaleGestureDetector): Boolean {
                scale = (scale * detector.scaleFactor).coerceIn(1f, 6f)
                applyTransform()
                return true
            }
        })
        image.setOnTouchListener { _, event ->
            detector.onTouchEvent(event)
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> { lastX = event.x; lastY = event.y }
                MotionEvent.ACTION_MOVE -> {
                    if (event.pointerCount == 1 && scale > 1f) {
                        offsetX += event.x - lastX
                        offsetY += event.y - lastY
                        applyTransform()
                    }
                    lastX = event.x
                    lastY = event.y
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> image.performClick()
            }
            true
        }
        val root = FrameLayout(this).apply {
            setBackgroundColor(android.graphics.Color.BLACK)
            addView(image, FrameLayout.LayoutParams(-1, -1))
        }
        loading = ProgressBar(this).apply { isIndeterminate = true }
        root.addView(loading, FrameLayout.LayoutParams(dp(48), dp(48), Gravity.CENTER))
        val label = TextView(this).apply {
            text = intent.getStringExtra("title") ?: "Photo"
            setTextColor(-1)
            textSize = 14f
            setPadding(dp(16), dp(8), dp(16), dp(8))
            setBackgroundColor(0x88000000.toInt())
        }
        root.addView(label, FrameLayout.LayoutParams(-1, dp(48), Gravity.TOP))
        setContentView(root)
        loadImage(uri.toString())
    }

    private fun loadImage(url: String) {
        val request = Request.Builder().url(url).apply {
            header("User-Agent", intent.getStringExtra("userAgent") ?: "OpenListAndroid/1.0")
            intent.getStringExtra("cookie")?.takeIf { it.isNotBlank() }?.let { header("Cookie", it) }
        }.build()
        client.newCall(request).enqueue(object : okhttp3.Callback {
            override fun onFailure(call: okhttp3.Call, error: IOException) {
                runOnUiThread {
                    if (!isFinishing) {
                        loading.visibility = android.view.View.GONE
                        Toast.makeText(this@PhotoActivity, "Could not load photo: ${error.localizedMessage}", Toast.LENGTH_LONG).show()
                    }
                }
            }

            override fun onResponse(call: okhttp3.Call, response: okhttp3.Response) {
                val bitmap = response.use { result ->
                    if (!result.isSuccessful) return@use null
                    val bytes = result.body?.bytes() ?: return@use null
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                    val targetWidth = window.decorView.width.coerceAtLeast(1)
                    val targetHeight = window.decorView.height.coerceAtLeast(1)
                    var sample = 1
                    while (bounds.outWidth / (sample * 2) >= targetWidth && bounds.outHeight / (sample * 2) >= targetHeight) sample *= 2
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample; inPreferredConfig = Bitmap.Config.ARGB_8888 })
                }
                runOnUiThread {
                    if (!isFinishing) {
                        loading.visibility = android.view.View.GONE
                        if (bitmap != null) image.setImageBitmap(bitmap)
                        else Toast.makeText(this@PhotoActivity, "Photo could not be decoded", Toast.LENGTH_LONG).show()
                    } else bitmap?.recycle()
                }
            }
        })
    }

    private fun applyTransform() { image.scaleX = scale; image.scaleY = scale; image.translationX = offsetX; image.translationY = offsetY }
    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
}
