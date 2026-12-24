package com.huavod.app.player

import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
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
import com.huavod.app.data.HistoryStore
import com.huavod.app.data.HuavodApi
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
    private lateinit var topBar: LinearLayout
    private lateinit var titleView: TextView
    private lateinit var adBadge: TextView
    private lateinit var quickControls: LinearLayout
    private lateinit var speedBtn: TextView
    private lateinit var loadingView: ProgressBar
    private lateinit var errorBox: LinearLayout
    private lateinit var errorText: TextView

    private var vodId: String = ""
    private var vodTitle: String = ""
    private var vodPoster: String? = null
    private var sid: Int = 1
    private var currentNid: Int = 1
    private var epNames: ArrayList<String> = arrayListOf()
    private var epNids: IntArray = intArrayOf()

    private val speeds = floatArrayOf(1.0f, 1.25f, 1.5f, 2.0f)
    private var speedIdx = 0

    private var isAdPlaying = false
    private var isErrorShowing = false
    private var hasSeekedResume = false
    private var adEndedSignal: CompletableDeferred<Unit>? = null
    private var playJob: Job? = null
    private var savePosJob: Job? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        hideSystemBars()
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

    private fun hideSystemBars() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())
    }

    private fun pillBg(color: Int = 0x99000000.toInt(), radiusDp: Int = 16): GradientDrawable =
        GradientDrawable().apply {
            setColor(color)
            cornerRadius = dp(radiusDp).toFloat()
        }

    private fun makeActionChip(label: String, onClick: () -> Unit): TextView =
        TextView(this).apply {
            text = label
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setPadding(dp(12), dp(6), dp(12), dp(6))
            background = pillBg(0xAA1E222E.toInt(), 14)
            setOnClickListener { onClick() }
        }

    private fun buildUi() {
        val root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }

        playerView = PlayerView(this).apply {
            keepScreenOn = true
            setShowPreviousButton(false)
            setShowNextButton(false)
            controllerShowTimeoutMs = 3500
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
            setControllerVisibilityListener(PlayerView.ControllerVisibilityListener { visibility ->
                if (!isAdPlaying && !isErrorShowing) {
                    topBar.visibility = visibility
                    quickControls.visibility = visibility
                }
            })
        }
        root.addView(playerView)

        topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(12))
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.TOP
            )
        }

        val backBtn = makeActionChip("← 返回") { finish() }
        topBar.addView(backBtn)

        titleView = TextView(this).apply {
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            setPadding(dp(12), 0, dp(12), 0)
            maxLines = 1
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        topBar.addView(titleView)

        quickControls = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            visibility = View.GONE
        }
        quickControls.addView(makeActionChip("上一集") { playPrevEpisode() })
        quickControls.addView(makeActionChip("下一集") { playNextEpisode() }.apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { leftMargin = dp(8) }
        })
        speedBtn = makeActionChip("1.0x") { cycleSpeed() }.apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { leftMargin = dp(8) }
        }
        quickControls.addView(speedBtn)
        topBar.addView(quickControls)

        adBadge = TextView(this).apply {
            setTextColor(0xFFFFD166.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setPadding(dp(14), dp(6), dp(14), dp(6))
            background = pillBg(0xCC000000.toInt(), 16)
            visibility = View.GONE
        }
        topBar.addView(adBadge)

        root.addView(topBar)

        loadingView = ProgressBar(this).apply {
            visibility = View.GONE
            layoutParams = FrameLayout.LayoutParams(dp(48), dp(48), Gravity.CENTER)
        }
        root.addView(loadingView)

        errorBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(24), dp(18), dp(24), dp(18))
            background = pillBg(0xDD111319.toInt(), 12)
            visibility = View.GONE
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER
            )
        }
        errorText = TextView(this).apply {
            setTextColor(0xFFFF8A80.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            gravity = Gravity.CENTER
        }
        errorBox.addView(errorText)
        val retryBtn = makeActionChip("重试") { playEpisode(currentNid) }.apply {
            background = pillBg(0xFFE50914.toInt(), 8)
            setPadding(dp(20), dp(8), dp(20), dp(8))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(12) }
        }
        errorBox.addView(retryBtn)
        root.addView(errorBox)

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
                    Player.STATE_BUFFERING -> if (!isErrorShowing) loadingView.visibility = View.VISIBLE
                    Player.STATE_READY -> {
                        loadingView.visibility = View.GONE
                        if (!isAdPlaying && !hasSeekedResume) {
                            hasSeekedResume = true
                            tryResumePosition()
                        }
                    }
                    Player.STATE_ENDED -> {
                        loadingView.visibility = View.GONE
                        if (isAdPlaying) adEndedSignal?.complete(Unit) else playNextEpisode()
                    }
                    Player.STATE_IDLE -> Unit
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                if (isAdPlaying) {
                    adEndedSignal?.complete(Unit)
                    return
                }
                showError(error.message ?: "视频加载失败")
            }
        })

        playerView.player = player
    }

    private fun cycleSpeed() {
        speedIdx = (speedIdx + 1) % speeds.size
        val spd = speeds[speedIdx]
        player.setPlaybackSpeed(spd)
        speedBtn.text = "${spd}x"
    }

    private fun playEpisode(nid: Int) {
        currentNid = nid
        hasSeekedResume = false
        isErrorShowing = false
        isAdPlaying = false
        adEndedSignal = null
        playJob?.cancel()

        errorBox.visibility = View.GONE
        adBadge.visibility = View.GONE
        quickControls.visibility = View.GONE
        topBar.visibility = View.VISIBLE
        loadingView.visibility = View.VISIBLE
        playerView.useController = false
        player.stop()
        player.clearMediaItems()

        val epName = currentEpName()
        titleView.text = "$vodTitle - $epName"
        historyStore.save(vodId, vodTitle, vodPoster, sid, nid, epName)

        playJob = lifecycleScope.launch {
            try {
                val cfg = HuavodApi.playerConfig(vodId, sid, nid)
                val displayName = cfg.name.ifBlank { "$vodTitle - $epName" }
                titleView.text = displayName

                if (!cfg.inlineUrl.isNullOrBlank()) {
                    startMainVideo(cfg.inlineUrl)
                    return@launch
                }

                val mt = cfg.mt ?: throw IllegalStateException("未获取到播放凭证")
                val waitMs = if (cfg.adDurationMs > 0L) cfg.adDurationMs + 500L else 0L
                val hasPreroll = !cfg.prerollUrl.isNullOrBlank()
                val episodeKey = "$vodId-$sid-$nid"

                if (hasPreroll || waitMs > 0L) {
                    isAdPlaying = true
                    val adEnded = CompletableDeferred<Unit>()
                    adEndedSignal = adEnded

                    if (hasPreroll) {
                        player.setMediaItem(MediaItem.fromUri(cfg.prerollUrl!!))
                        player.prepare()
                        player.playWhenReady = true
                        player.volume = 1f
                    } else {
                        adEnded.complete(Unit)
                    }

                    val startMs = System.currentTimeMillis()
                    val timerJob = launch {
                        while (isActive) {
                            val elapsed = System.currentTimeMillis() - startMs
                            val remainSec = ((waitMs - elapsed + 999L) / 1000L).coerceAtLeast(0L)
                            adBadge.visibility = View.VISIBLE
                            adBadge.text = if (hasPreroll) "广告 · $remainSec 秒" else "加载中 $remainSec 秒"
                            if (elapsed >= waitMs) break
                            delay(250L)
                        }
                    }

                    val resolveDeferred = async {
                        val remaining = waitMs - (System.currentTimeMillis() - startMs)
                        if (remaining > 0L) delay(remaining)
                        HuavodApi.resolveUrl(mt, episodeKey)
                    }

                    timerJob.join()
                    val mainUrl = resolveDeferred.await()

                    if (hasPreroll && !adEnded.isCompleted) {
                        adBadge.text = "广告即将结束..."
                        adEnded.await()
                    }

                    adBadge.visibility = View.GONE
                    isAdPlaying = false
                    adEndedSignal = null
                    startMainVideo(mainUrl)
                } else {
                    startMainVideo(HuavodApi.resolveUrl(mt, episodeKey))
                }
            } catch (e: Exception) {
                isAdPlaying = false
                adBadge.visibility = View.GONE
                adEndedSignal = null
                showError(e.message ?: "解析失败")
            }
        }
    }

    private fun startMainVideo(url: String) {
        loadingView.visibility = View.VISIBLE
        errorBox.visibility = View.GONE
        isErrorShowing = false
        isAdPlaying = false
        playerView.useController = true
        quickControls.visibility = View.VISIBLE
        player.setPlaybackSpeed(speeds[speedIdx])

        val builder = MediaItem.Builder().setUri(url)
        if (url.contains("m3u8", ignoreCase = true)) {
            builder.setMimeType(MimeTypes.APPLICATION_M3U8)
        }
        player.setMediaItem(builder.build())
        player.prepare()
        player.playWhenReady = true
    }

    private fun tryResumePosition() {
        val savedPos = historyStore.getPos(vodId, sid, currentNid)
        val duration = player.duration
        if (savedPos > 30_000L && duration > 90_000L && savedPos < duration - 60_000L) {
            player.seekTo(savedPos)
            Toast.makeText(this, "已从 ${formatTime(savedPos)} 继续", Toast.LENGTH_SHORT).show()
        }
    }

    private fun showError(msg: String) {
        isErrorShowing = true
        loadingView.visibility = View.GONE
        adBadge.visibility = View.GONE
        quickControls.visibility = View.GONE
        topBar.visibility = View.VISIBLE
        playerView.useController = false
        errorText.text = "播放失败：$msg"
        errorBox.visibility = View.VISIBLE
    }

    private fun playNextEpisode() {
        val idx = epNids.indexOf(currentNid)
        if (idx >= 0 && idx + 1 < epNids.size) {
            historyStore.savePos(vodId, sid, currentNid, 0L)
            playEpisode(epNids[idx + 1])
        } else {
            Toast.makeText(this, "已播完最后一集", Toast.LENGTH_SHORT).show()
        }
    }

    private fun playPrevEpisode() {
        val idx = epNids.indexOf(currentNid)
        if (idx > 0) playEpisode(epNids[idx - 1])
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
        if (pos > 0L) historyStore.savePos(vodId, sid, currentNid, pos)
    }

    override fun onStop() {
        super.onStop()
        saveCurrentPosition()
        if (::player.isInitialized) player.playWhenReady = false
    }

    override fun onDestroy() {
        super.onDestroy()
        playJob?.cancel()
        savePosJob?.cancel()
        if (::player.isInitialized) player.release()
    }

    private fun formatTime(ms: Long): String {
        val totalSec = ms / 1000L
        return String.format("%02d:%02d", totalSec / 60L, totalSec % 60L)
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}
