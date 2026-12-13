package org.openlist.mobile

import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView

class PlayerActivity : AppCompatActivity() {
    private var player: ExoPlayer? = null
    private lateinit var playerView: PlayerView
    private var isAudio = false
    private var resumePositionMs = 0L
    private val prefs by lazy { getSharedPreferences("openlist", MODE_PRIVATE) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.statusBarColor = android.graphics.Color.BLACK
        window.navigationBarColor = android.graphics.Color.BLACK
        val uri = intent.data ?: run { finish(); return }
        isAudio = intent.getStringExtra("mediaKind") == MediaLinks.Kind.AUDIO.name
        val frame = FrameLayout(this).apply { setBackgroundColor(android.graphics.Color.BLACK) }
        playerView = PlayerView(this).apply {
            useController = true
            controllerAutoShow = true
            setShowBuffering(PlayerView.SHOW_BUFFERING_ALWAYS)
        }
        frame.addView(playerView, FrameLayout.LayoutParams(-1, -1))
        val title = TextView(this).apply {
            text = intent.getStringExtra("title") ?: "OpenList Player"
            textSize = 14f
            setTextColor(android.graphics.Color.WHITE)
            setPadding(dp(16), dp(8), dp(16), dp(8))
            setBackgroundColor(0x99000000.toInt())
            gravity = Gravity.CENTER_VERTICAL
        }
        frame.addView(title, FrameLayout.LayoutParams(-1, dp(48), Gravity.TOP))
        val options = TextView(this).apply {
            text = "⋮"; textSize = 24f; setTextColor(-1); gravity = Gravity.CENTER
            setBackgroundColor(0x66000000)
            setOnClickListener { showPlaybackOptions() }
        }
        frame.addView(options, FrameLayout.LayoutParams(dp(44), dp(48), Gravity.TOP or Gravity.END))
        setContentView(frame)

        initializePlayer(uri)
    }

    private fun initializePlayer(uri: Uri) {
        val headers = linkedMapOf<String, String>()
        intent.getStringExtra("cookie")?.takeIf { it.isNotBlank() }?.let { headers["Cookie"] = it }
        val userAgent = intent.getStringExtra("userAgent") ?: "OpenListAndroid/1.0"
        val httpFactory = DefaultHttpDataSource.Factory().setUserAgent(userAgent).setAllowCrossProtocolRedirects(true).setDefaultRequestProperties(headers)
        val upstream = DefaultDataSource.Factory(this, httpFactory)
        val sourceFactory = CacheDataSource.Factory()
            .setCache(CachePolicy.mediaCache(this))
            .setUpstreamDataSourceFactory(upstream)
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
        player = ExoPlayer.Builder(this).setMediaSourceFactory(androidx.media3.exoplayer.source.DefaultMediaSourceFactory(sourceFactory)).build().also { exo ->
            playerView.player = exo
            val item = MediaItem.Builder().setUri(uri).setMediaId(uri.toString()).setMediaMetadata(
                androidx.media3.common.MediaMetadata.Builder().setTitle(intent.getStringExtra("title") ?: uri.lastPathSegment).build(),
            ).build()
            exo.setMediaItem(item)
            exo.playbackParameters = androidx.media3.common.PlaybackParameters(prefs.getFloat("playback_speed", 1f))
            exo.addListener(object : Player.Listener {
                override fun onPlayerError(error: PlaybackException) {
                    android.widget.Toast.makeText(this@PlayerActivity, "Playback failed: ${error.errorCodeName}", android.widget.Toast.LENGTH_LONG).show()
                }
            })
            exo.prepare()
            if (resumePositionMs > 0) exo.seekTo(resumePositionMs)
            exo.playWhenReady = true
        }
    }

    private fun showPlaybackOptions() {
        val speeds = arrayOf("0.5×", "0.75×", "1×", "1.25×", "1.5×", "2×")
        val values = floatArrayOf(.5f, .75f, 1f, 1.25f, 1.5f, 2f)
        androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle(if (isAudio) "Audio playback" else "Playback settings")
            .setItems(speeds) { _, which ->
                val speed = values[which]
                player?.setPlaybackSpeed(speed)
                prefs.edit().putFloat("playback_speed", speed).apply()
            }
            .setNeutralButton("Close", null).show()
    }

    override fun onStart() {
        super.onStart()
        if (player == null) intent.data?.let(::initializePlayer)
    }
    override fun onStop() {
        resumePositionMs = player?.currentPosition?.coerceAtLeast(0L) ?: resumePositionMs
        playerView.player = null
        player?.release()
        player = null
        super.onStop()
    }
    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
}
