package com.huavod.tv.player

import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import com.huavod.tv.data.HistoryStore
import com.huavod.tv.data.HuavodApi
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

@UnstableApi
class PlayerActivity : ComponentActivity() {
    private lateinit var historyStore: HistoryStore
    private lateinit var playerView: PlayerView
    private lateinit var player: ExoPlayer
    private lateinit var adBadge: TextView
    private lateinit var titleBadge: TextView
    private lateinit var loadingView: ProgressBar
    private lateinit var errorView: TextView

    private var vodId: String = ""
    private var vodTitle: String = ""
    private var vodPoster: String? = null
    private var sid: Int = 1
    private var currentNid: Int = 1
    private var epNames: ArrayList<String> = arrayListOf()
    private var epNids: IntArray = intArrayOf()

    private var isAdPlaying = false
    private var isErrorShowing = false
    private var hasSeekedResume = false
    private var adEndedSignal: CompletableDeferred<Unit>? = null
    private var playJob: Job? = null
    private var savePosJob: Job? = null
    private var titleHideJob: Job? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        historyStore = HistoryStore(applicationContext)

        vodId = intent.getStringExtra("vodId").orEmpty()
        vodTitle = intent.getStringExtra("title").orEmpty()
        vodPoster = intent.getStringExtra("poster")
        sid = intent.getIntExtra("sid", 1)
        currentNid = intent.getIntExtra("nid", 1)
        epNames = intent.getStringArrayListExtra("epNames") ?: arrayListOf()
        epNids = intent.getIntArrayExtra("epNids") ?: intArrayOf(currentNid)

        buildUi()
        initPlayer()
        startPositionSaver()
        playEpisode(currentNid)
    }

    private fun buildUi() {
        val root = FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
        }

        playerView = PlayerView(this).apply {
            keepScreenOn = true
            setShowPreviousButton(false)
            setShowNextButton(false)
            controllerAutoShow = false
            controllerShowTimeoutMs = 4000
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }
        root.addView(playerView)

        titleBadge = TextView(this).apply {
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
            setPadding(dp(18), dp(10), dp(18), dp(10))
            background = GradientDrawable().apply {
                setColor(0x99000000.toInt())
                cornerRadius = dp(8).toFloat()
            }
            visibility = View.GONE
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.START
            ).apply {
                setMargins(dp(28), dp(24), dp(28), 0)
            }
        }
        root.addView(titleBadge)

        adBadge = TextView(this).apply {
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            setPadding(dp(16), dp(8), dp(16), dp(8))
            background = GradientDrawable().apply {
                setColor(0xCC000000.toInt())
                cornerRadius = dp(20).toFloat()
            }
            visibility = View.GONE
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.END
            ).apply {
                setMargins(0, dp(24), dp(28), 0)
            }
        }
        root.addView(adBadge)

        loadingView = ProgressBar(this).apply {
            visibility = View.GONE
            layoutParams = FrameLayout.LayoutParams(
                dp(56),
                dp(56),
                Gravity.CENTER
            )
        }
        root.addView(loadingView)

        errorView = TextView(this).apply {
            setTextColor(0xFFFF8A80.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
            gravity = Gravity.CENTER
            setPadding(dp(28), dp(20), dp(28), dp(20))
            background = GradientDrawable().apply {
                setColor(0xDD111319.toInt())
                cornerRadius = dp(12).toFloat()
            }
            visibility = View.GONE
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER
            )
        }
        root.addView(errorView)

        setContentView(root)
    }

    private fun initPlayer() {
        val dataSourceFactory = DefaultHttpDataSource.Factory()
            .setUserAgent(HuavodApi.USER_AGENT)
            .setDefaultRequestProperties(mapOf("Referer" to "https://huavod.com/"))
            .setAllowCrossProtocolRedirects(true)

        player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(DefaultMediaSourceFactory(dataSourceFactory))
            .build()

        player.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                when (playbackState) {
                    Player.STATE_BUFFERING -> {
                        if (!isErrorShowing) loadingView.visibility = View.VISIBLE
                    }
                    Player.STATE_READY -> {
                        loadingView.visibility = View.GONE
                        if (!isAdPlaying && !hasSeekedResume) {
                            hasSeekedResume = true
                            tryResumePosition()
                        }
                    }
                    Player.STATE_ENDED -> {
                        loadingView.visibility = View.GONE
                        if (isAdPlaying) {
                            adEndedSignal?.complete(Unit)
                        } else {
                            playNextEpisodeIfAvailable()
                        }
                    }
                    Player.STATE_IDLE -> Unit
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                if (isAdPlaying) {
                    // Ad load failure: fall back to countdown and continue resolving main video
                    adEndedSignal?.complete(Unit)
                    return
                }
                showError(error.message ?: "视频加载失败")
            }
        })

        playerView.player = player
    }

    private fun playEpisode(nid: Int) {
        currentNid = nid
        hasSeekedResume = false
        isErrorShowing = false
        isAdPlaying = false
        adEndedSignal = null
        playJob?.cancel()

        errorView.visibility = View.GONE
        adBadge.visibility = View.GONE
        loadingView.visibility = View.VISIBLE
        playerView.useController = false
        player.stop()
        player.clearMediaItems()

        val epName = currentEpName()
        historyStore.save(
            id = vodId,
            title = vodTitle,
            poster = vodPoster,
            sid = sid,
            nid = nid,
            epName = epName
        )

        playJob = lifecycleScope.launch {
            try {
                val cfg = HuavodApi.playerConfig(vodId, sid, nid)
                val displayName = cfg.name.ifBlank { "$vodTitle - $epName" }

                if (!cfg.inlineUrl.isNullOrBlank()) {
                    startMainVideo(cfg.inlineUrl, displayName)
                    return@launch
                }

                val mt = cfg.mt
                    ?: throw IllegalStateException("未获取到播放凭证")

                val waitMs = if (cfg.adDurationMs > 0L) cfg.adDurationMs + 500L else 0L
                val hasPreroll = !cfg.prerollUrl.isNullOrBlank()
                val episodeKey = "$vodId-$sid-$nid"

                if (hasPreroll || waitMs > 0L) {
                    isAdPlaying = true
                    val adEnded = CompletableDeferred<Unit>()
                    adEndedSignal = adEnded

                    if (hasPreroll) {
                        val adItem = MediaItem.fromUri(cfg.prerollUrl!!)
                        player.setMediaItem(adItem)
                        player.prepare()
                        player.playWhenReady = true
                        player.volume = 1f
                    } else {
                        adEnded.complete(Unit)
                    }

                    // Countdown job
                    val startMs = System.currentTimeMillis()
                    val timerJob = launch {
                        while (isActive) {
                            val elapsed = System.currentTimeMillis() - startMs
                            val remainSec = ((waitMs - elapsed + 999L) / 1000L).coerceAtLeast(0L)
                            adBadge.visibility = View.VISIBLE
                            adBadge.text = if (hasPreroll) {
                                "广告 · ${remainSec} 秒"
                            } else {
                                "加载中 ${remainSec} 秒"
                            }
                            if (elapsed >= waitMs) break
                            delay(250L)
                        }
                    }

                    // Resolve URL only after waitMs has elapsed
                    val resolveDeferred = async {
                        val remaining = waitMs - (System.currentTimeMillis() - startMs)
                        if (remaining > 0L) delay(remaining)
                        HuavodApi.resolveUrl(mt, episodeKey)
                    }

                    timerJob.join()
                    val mainUrl = resolveDeferred.await()

                    // Wait for preroll to finish if still playing
                    if (hasPreroll && !adEnded.isCompleted) {
                        adBadge.text = "广告即将结束..."
                        adEnded.await()
                    }

                    adBadge.visibility = View.GONE
                    isAdPlaying = false
                    adEndedSignal = null
                    startMainVideo(mainUrl, displayName)
                } else {
                    val mainUrl = HuavodApi.resolveUrl(mt, episodeKey)
                    startMainVideo(mainUrl, displayName)
                }
            } catch (e: Exception) {
                isAdPlaying = false
                adBadge.visibility = View.GONE
                adEndedSignal = null
                showError(e.message ?: "解析失败")
            }
        }
    }

    private fun startMainVideo(url: String, displayName: String) {
        loadingView.visibility = View.VISIBLE
        errorView.visibility = View.GONE
        isErrorShowing = false
        isAdPlaying = false
        playerView.useController = true

        val builder = MediaItem.Builder().setUri(url)
        if (url.contains("m3u8", ignoreCase = true)) {
            builder.setMimeType(MimeTypes.APPLICATION_M3U8)
        }
        player.setMediaItem(builder.build())
        player.prepare()
        player.playWhenReady = true
        showTitleTemporarily(displayName)
    }

    private fun tryResumePosition() {
        val savedPos = historyStore.getPos(vodId, sid, currentNid)
        val duration = player.duration
        if (savedPos > 30_000L && duration > 90_000L && savedPos < duration - 60_000L) {
            player.seekTo(savedPos)
            Toast.makeText(this, "已从 ${formatTime(savedPos)} 继续", Toast.LENGTH_SHORT).show()
        }
    }

    private fun showTitleTemporarily(text: String) {
        titleHideJob?.cancel()
        titleBadge.text = text
        titleBadge.visibility = View.VISIBLE
        titleHideJob = lifecycleScope.launch {
            delay(3000L)
            titleBadge.visibility = View.GONE
        }
    }

    private fun showError(msg: String) {
        isErrorShowing = true
        loadingView.visibility = View.GONE
        adBadge.visibility = View.GONE
        playerView.useController = false
        errorView.text = "播放失败：$msg\n按确认键重试"
        errorView.visibility = View.VISIBLE
    }

    private fun playNextEpisodeIfAvailable() {
        val idx = epNids.indexOf(currentNid)
        if (idx >= 0 && idx + 1 < epNids.size) {
            historyStore.savePos(vodId, sid, currentNid, 0L)
            playEpisode(epNids[idx + 1])
        } else {
            Toast.makeText(this, "已播完最后一集", Toast.LENGTH_SHORT).show()
        }
    }

    private fun playPrevEpisodeIfAvailable() {
        val idx = epNids.indexOf(currentNid)
        if (idx > 0) {
            playEpisode(epNids[idx - 1])
        }
    }

    private fun currentEpName(): String {
        val idx = epNids.indexOf(currentNid)
        return if (idx in epNames.indices) epNames[idx] else "第${currentNid}集"
    }

    private fun startPositionSaver() {
        savePosJob?.cancel()
        savePosJob = lifecycleScope.launch {
            while (isActive) {
                delay(10_000L)
                saveCurrentPosition()
            }
        }
    }

    private fun saveCurrentPosition() {
        if (!::player.isInitialized || isAdPlaying || isErrorShowing) return
        val pos = player.currentPosition
        if (pos > 0L) {
            historyStore.savePos(vodId, sid, currentNid, pos)
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val keyCode = event.keyCode

        // Always allow BACK
        if (keyCode == KeyEvent.KEYCODE_BACK) {
            return super.dispatchKeyEvent(event)
        }

        // Error state: confirm retries full flow
        if (isErrorShowing) {
            if (event.action == KeyEvent.ACTION_DOWN &&
                (keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyCode == KeyEvent.KEYCODE_ENTER)
            ) {
                playEpisode(currentNid)
            }
            return true
        }

        // During preroll ad, swallow all keys except BACK
        if (isAdPlaying) {
            return true
        }

        // Channel / next episode keys
        if (event.action == KeyEvent.ACTION_DOWN) {
            when (keyCode) {
                KeyEvent.KEYCODE_MEDIA_NEXT, KeyEvent.KEYCODE_CHANNEL_UP -> {
                    playNextEpisodeIfAvailable()
                    return true
                }
                KeyEvent.KEYCODE_MEDIA_PREVIOUS, KeyEvent.KEYCODE_CHANNEL_DOWN -> {
                    playPrevEpisodeIfAvailable()
                    return true
                }
            }
        }

        // Custom handling when controller is hidden
        if (!playerView.isControllerFullyVisible && event.action == KeyEvent.ACTION_DOWN) {
            val stepMs = if (event.repeatCount > 0) 30_000L else 10_000L
            when (keyCode) {
                KeyEvent.KEYCODE_DPAD_LEFT -> {
                    val target = (player.currentPosition - stepMs).coerceAtLeast(0L)
                    player.seekTo(target)
                    playerView.showController()
                    return true
                }
                KeyEvent.KEYCODE_DPAD_RIGHT -> {
                    val dur = player.duration.takeIf { it > 0L } ?: Long.MAX_VALUE
                    val target = (player.currentPosition + stepMs).coerceAtMost(dur)
                    player.seekTo(target)
                    playerView.showController()
                    return true
                }
                KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                    player.playWhenReady = !player.playWhenReady
                    playerView.showController()
                    return true
                }
                KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_MENU -> {
                    playerView.showController()
                    showTitleTemporarily("$vodTitle - ${currentEpName()}")
                    return true
                }
            }
        }

        return super.dispatchKeyEvent(event)
    }

    override fun onStop() {
        super.onStop()
        saveCurrentPosition()
        if (::player.isInitialized) {
            player.playWhenReady = false
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        playJob?.cancel()
        savePosJob?.cancel()
        titleHideJob?.cancel()
        if (::player.isInitialized) {
            player.release()
        }
    }

    private fun formatTime(ms: Long): String {
        val totalSec = ms / 1000L
        val m = totalSec / 60L
        val s = totalSec % 60L
        return String.format("%02d:%02d", m, s)
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()
}
