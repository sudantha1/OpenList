package org.openlist.mobile

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity

class MainActivity : AppCompatActivity() {
    private lateinit var root: LinearLayout
    private var webView: WebView? = null
    private val prefs by lazy { getSharedPreferences("openlist", MODE_PRIVATE) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        CachePolicy.pruneWebCache(this)
        window.statusBarColor = Color.rgb(16, 21, 43)
        window.navigationBarColor = Color.rgb(16, 21, 43)
        root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(Color.rgb(16, 21, 43)) }
        setContentView(root)
        val saved = prefs.getString("server", null)
        if (saved.isNullOrBlank()) showConnectScreen() else openServer(saved)
    }

    private fun showConnectScreen() {
        root.removeAllViews()
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(28), dp(40), dp(28), dp(40))
        }
        val mark = TextView(this).apply {
            text = "◉"; textSize = 54f; setTextColor(Color.rgb(124, 131, 255)); gravity = Gravity.CENTER
        }
        val title = TextView(this).apply {
            text = "OpenList"; textSize = 32f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
            typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.BOLD)
        }
        val tagline = TextView(this).apply {
            text = "Your files. Your server. Anywhere."; textSize = 15f; setTextColor(0xFFB5BCD5.toInt()); gravity = Gravity.CENTER
            setPadding(0, dp(8), 0, dp(28))
        }
        val address = EditText(this).apply {
            hint = "https://openlist.example.com"; setSingleLine(true); textSize = 16f
            setTextColor(Color.WHITE); setHintTextColor(0xFF8E96B5.toInt()); setPadding(dp(16), dp(13), dp(16), dp(13))
            setBackgroundColor(0xFF202743.toInt()); inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_URI
        }
        val connect = Button(this).apply {
            text = "Connect to server"; isAllCaps = false; textSize = 16f
            setOnClickListener {
                val serverUrl = normalize(address.text.toString())
                if (serverUrl == null) address.error = "Enter a valid server URL" else saveAndOpen(serverUrl)
            }
        }
        content.addView(mark, LinearLayout.LayoutParams(-1, dp(76)))
        content.addView(title, LinearLayout.LayoutParams(-1, dp(48)))
        content.addView(tagline)
        content.addView(address, LinearLayout.LayoutParams(-1, dp(54)))
        content.addView(connect, LinearLayout.LayoutParams(-1, dp(54)).apply { topMargin = dp(14) })
        val help = TextView(this).apply {
            text = "Sign in with your OpenList account after connecting.\nUse your server's HTTPS address when available."
            textSize = 13f; setTextColor(0xFF929AB8.toInt()); gravity = Gravity.CENTER; setPadding(0, dp(24), 0, 0)
        }
        content.addView(help)
        root.addView(content, LinearLayout.LayoutParams(-1, 0, 1f))
        content.alpha = 0f; content.translationY = dp(18).toFloat()
        content.animate().alpha(1f).translationY(0f).setDuration(520).setInterpolator(DecelerateInterpolator()).start()
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun openServer(server: String) {
        root.removeAllViews()
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(14), 0, dp(8), 0)
            setBackgroundColor(Color.rgb(16, 21, 43))
        }
        val brand = TextView(this).apply { text = "OPENLIST"; textSize = 14f; letterSpacing = .12f; setTextColor(Color.WHITE) }
        val space = View(this)
        val settings = TextView(this).apply {
            text = "⋮"; textSize = 28f; gravity = Gravity.CENTER; setTextColor(Color.WHITE); setPadding(dp(12), 0, dp(12), 0)
            setOnClickListener { showServerMenu(server) }
        }
        bar.addView(brand); bar.addView(space, LinearLayout.LayoutParams(0, 1, 1f)); bar.addView(settings, LinearLayout.LayoutParams(dp(48), dp(48)))
        val browser = WebView(this)
        webView = browser
        browser.setBackgroundColor(Color.rgb(16, 21, 43))
        browser.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            cacheMode = WebSettings.LOAD_DEFAULT
            loadsImagesAutomatically = true
            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            userAgentString = "$userAgentString OpenListAndroid/1.0"
        }
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(browser, false)
        browser.webChromeClient = WebChromeClient()
        browser.addJavascriptInterface(NativeMediaBridge(), "OpenListNative")
        browser.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView, url: String) {
                super.onPageFinished(view, url)
                view.evaluateJavascript(MEDIA_BRIDGE_SCRIPT, null)
            }
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val uri = request.url
                if (uri.scheme != "http" && uri.scheme != "https") return true
                val kind = MediaLinks.kind(uri)
                if (kind != null) { launchMedia(uri, kind); return true }
                return false
            }
        }
        root.addView(bar, LinearLayout.LayoutParams(-1, dp(48)))
        root.addView(browser, LinearLayout.LayoutParams(-1, 0, 1f))
        browser.loadUrl(server)
        browser.alpha = 0f
        browser.animate().alpha(1f).setDuration(280).start()
    }

    private fun launchMedia(uri: Uri, kind: MediaLinks.Kind) {
        val cookie = CookieManager.getInstance().getCookie(uri.toString()).orEmpty()
        if (kind == MediaLinks.Kind.VIDEO && prefs.getBoolean("prefer_nextplayer", false)) {
            val headers = buildList {
                add("User-Agent"); add(webView?.settings?.userAgentString ?: "OpenListAndroid/1.0")
                if (cookie.isNotBlank()) { add("Cookie"); add(cookie) }
            }.toTypedArray()
            val mime = if (uri.lastPathSegment?.endsWith(".m3u8", ignoreCase = true) == true) "application/vnd.apple.mpegurl" else "video/*"
            val nextPlayer = Intent(Intent.ACTION_VIEW).apply {
                setClassName("dev.anilbeesetti.nextplayer", "dev.anilbeesetti.nextplayer.feature.player.PlayerActivity")
                setDataAndType(uri, mime)
                putExtra("title", uri.lastPathSegment ?: "OpenList video")
                putExtra("headers", headers)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            try {
                startActivity(nextPlayer)
                return
            } catch (_: android.content.ActivityNotFoundException) {
                Toast.makeText(this, "Next Player is not installed; using built-in player", Toast.LENGTH_SHORT).show()
            }
        }
        val activity = if (kind == MediaLinks.Kind.PHOTO) PhotoActivity::class.java else PlayerActivity::class.java
        startActivity(Intent(this, activity).apply {
            data = uri
            putExtra("title", uri.lastPathSegment ?: "OpenList media")
            putExtra("cookie", cookie)
            putExtra("userAgent", webView?.settings?.userAgentString ?: "OpenListAndroid/1.0")
            putExtra("mediaKind", kind.name)
        }, android.app.ActivityOptions.makeCustomAnimation(this, android.R.anim.fade_in, android.R.anim.fade_out).toBundle())
    }

    private fun showServerMenu(server: String) {
        androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle("OpenList")
            .setItems(arrayOf(
                "Reconnect / change server",
                "Clear browser cache",
                "Prefer Next Player app for video: ${if (prefs.getBoolean("prefer_nextplayer", false)) "ON" else "OFF"}",
                "About",
            )) { _, which ->
                when (which) {
                    0 -> { prefs.edit().remove("server").apply(); webView?.destroy(); webView = null; showConnectScreen() }
                    1 -> { webView?.clearCache(true); Toast.makeText(this, "Temporary browser cache cleared", Toast.LENGTH_SHORT).show() }
                    2 -> {
                        val enabled = !prefs.getBoolean("prefer_nextplayer", false)
                        prefs.edit().putBoolean("prefer_nextplayer", enabled).apply()
                        Toast.makeText(this, if (enabled) "Next Player will be used when installed; built-in playback remains the fallback" else "Built-in playback selected", Toast.LENGTH_LONG).show()
                    }
                    3 -> androidx.appcompat.app.AlertDialog.Builder(this).setTitle("OpenList Mobile").setMessage("A companion client for your self-hosted OpenList. File browsing, sharing and administration are provided by your server's web interface.").setPositiveButton("OK", null).show()
                }
            }.show()
    }

    inner class NativeMediaBridge {
        @JavascriptInterface
        fun play(rawUrl: String, reportedKind: String) {
            runOnUiThread {
                val uri = runCatching { Uri.parse(rawUrl) }.getOrNull() ?: return@runOnUiThread
                val configured = Uri.parse(prefs.getString("server", "") ?: "")
                val page = Uri.parse(webView?.url ?: "")
                val isTrustedPage = page.scheme == configured.scheme && page.host == configured.host && effectivePort(page) == effectivePort(configured)
                if (!isTrustedPage || uri.scheme !in listOf("http", "https") || uri.host != configured.host || effectivePort(uri) != effectivePort(configured)) return@runOnUiThread
                val kind = MediaLinks.kind(uri) ?: when (reportedKind) {
                    "video" -> MediaLinks.Kind.VIDEO
                    "audio" -> MediaLinks.Kind.AUDIO
                    else -> return@runOnUiThread
                }
                launchMedia(uri, kind)
            }
        }
    }

    private fun saveAndOpen(url: String) { prefs.edit().putString("server", url).apply(); openServer(url) }
    private fun normalize(value: String): String? = runCatching {
        val candidate = if (value.contains("://")) value.trim() else "https://${value.trim()}"
        val uri = Uri.parse(candidate)
        require(uri.scheme in listOf("http", "https") && !uri.host.isNullOrBlank())
        uri.buildUpon().path(uri.path?.takeIf { it.isNotEmpty() } ?: "/").build().toString().trimEnd('/')
    }.getOrNull()

    private fun effectivePort(uri: Uri) = uri.port.takeIf { it >= 0 } ?: if (uri.scheme == "https") 443 else 80
    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
    override fun onBackPressed() {
        val browser = webView
        if (browser?.canGoBack() == true) browser.goBack() else super.onBackPressed()
    }
    override fun onDestroy() { webView?.removeJavascriptInterface("OpenListNative"); webView?.destroy(); webView = null; super.onDestroy() }

    private companion object {
        val MEDIA_BRIDGE_SCRIPT = """
            (function() {
              if (window.__openListNativeInstalled) return;
              window.__openListNativeInstalled = true;
              const send = (url, kind) => { try { window.OpenListNative.play(new URL(url, location.href).href, kind); } catch (_) {} };
              document.addEventListener('click', function(event) {
                const link = event.target && event.target.closest ? event.target.closest('a[href]') : null;
                if (!link) return;
                const path = new URL(link.href, location.href).pathname.toLowerCase();
                const ext = path.split('.').pop();
                const videos = ['mp4','m4v','mkv','webm','mov','avi','3gp','ts','m3u8','mpd'];
                const audios = ['mp3','m4a','aac','ogg','opus','flac','wav','wma','mid'];
                const photos = ['jpg','jpeg','png','gif','webp','bmp','avif','heic'];
                if (videos.includes(ext) || audios.includes(ext) || photos.includes(ext)) {
                  event.preventDefault(); event.stopImmediatePropagation();
                  send(link.href, videos.includes(ext) ? 'video' : (audios.includes(ext) ? 'audio' : 'photo'));
                }
              }, true);
              document.addEventListener('play', function(event) {
                const media = event.target;
                if (!media || !/^(VIDEO|AUDIO)$/.test(media.tagName) || media.dataset.openListNative === '1') return;
                const source = media.currentSrc || media.src;
                if (!source || !/^https?:/i.test(source)) return;
                media.dataset.openListNative = '1'; media.pause();
                send(source, media.tagName.toLowerCase());
              }, true);
            })();
        """.trimIndent()
    }
}
