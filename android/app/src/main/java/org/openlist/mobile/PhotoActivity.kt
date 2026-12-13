package org.openlist.mobile

import android.os.Bundle
import android.view.Gravity
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import coil.ImageLoader
import coil.request.ImageRequest

class PhotoActivity : AppCompatActivity() {
    private var scale = 1f
    private var offsetX = 0f
    private var offsetY = 0f
    private var lastX = 0f
    private var lastY = 0f
    private lateinit var image: ImageView
    private lateinit var detector: ScaleGestureDetector

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val uri = intent.data ?: run { finish(); return }
        window.statusBarColor = android.graphics.Color.BLACK
        window.navigationBarColor = android.graphics.Color.BLACK
        image = ImageView(this).apply { scaleType = ImageView.ScaleType.FIT_CENTER; setBackgroundColor(android.graphics.Color.BLACK) }
        detector = ScaleGestureDetector(this, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(detector: ScaleGestureDetector): Boolean {
                scale = (scale * detector.scaleFactor).coerceIn(1f, 6f); applyTransform(); return true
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
                    lastX = event.x; lastY = event.y
                }
            }
            true
        }
        val root = FrameLayout(this).apply { setBackgroundColor(android.graphics.Color.BLACK); addView(image, FrameLayout.LayoutParams(-1, -1)) }
        val label = TextView(this).apply {
            text = intent.getStringExtra("title") ?: "Photo"; setTextColor(-1); textSize = 14f
            setPadding(dp(16), dp(8), dp(16), dp(8)); setBackgroundColor(0x88000000.toInt())
        }
        root.addView(label, FrameLayout.LayoutParams(-1, dp(48), Gravity.TOP))
        setContentView(root)
        val headers = mutableMapOf<String, String>()
        intent.getStringExtra("cookie")?.takeIf(String::isNotBlank)?.let { headers["Cookie"] = it }
        val request = ImageRequest.Builder(this).data(uri).httpHeaders(okhttp3.Headers.Builder().apply { headers.forEach { (key, value) -> add(key, value) } }.build()).target(image).crossfade(180).build()
        ImageLoader(this).enqueue(request)
    }

    private fun applyTransform() { image.scaleX = scale; image.scaleY = scale; image.translationX = offsetX; image.translationY = offsetY }
    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
}
