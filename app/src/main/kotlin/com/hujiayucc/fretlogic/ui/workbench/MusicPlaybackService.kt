package com.hujiayucc.fretlogic.ui.workbench

import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import android.os.IBinder
import androidx.core.content.ContextCompat
import com.hujiayucc.fretlogic.FretLogicApplication
import com.hujiayucc.fretlogic.R
import kotlinx.coroutines.*

/** Keeps the existing engine alive only for opted-in playback. Never restarts a stopped song. */
class MusicPlaybackService : Service() {
    private val app get() = application as FretLogicApplication
    private val audio get() = app.container.audio
    private val scope = CoroutineScope(Dispatchers.Main.immediate + SupervisorJob())
    private var music: ForegroundMusicSession? = null
    private var currentTitle: String? = null
    private val noisy = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY && ownsPlayback()) audio.stop()
        }
    }

    override fun onCreate() {
        super.onCreate()
        ContextCompat.registerReceiver(this, noisy, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY),
            ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun ownsPlayback() = music != null && app.musicController == music?.controller &&
        audio.backgroundEligible && !audio.hiFi.exclusive

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!app.container.preferences.backgroundMusic || !audio.isPlaying.value ||
            !audio.backgroundEligible || audio.hiFi.exclusive) {
            stopSelfResult(startId)
            return START_NOT_STICKY
        }
        val title = intent?.getStringExtra(TITLE) ?: getString(R.string.app_name)
        if (currentTitle == title && music != null && music?.playbackId == audio.transport.value?.id) return START_NOT_STICKY
        releasePlayer()
        val player = ForegroundMusicSession(this, title, audio) { if (ownsPlayback()) audio.stop() }
        music = player
        currentTitle = title
        player.showPlaybackNotification(this)
        if (!player.promoted) {
            app.backgroundUnavailable = true
            stopSelfResult(startId)
            return START_NOT_STICKY
        }
        app.musicController = player.controller
        scope.launch {
            audio.isPlaying.collect { playing ->
                if (!playing || !audio.backgroundEligible || audio.hiFi.exclusive) {
                    stopSelf()
                }
            }
        }
        return START_NOT_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        if (ownsPlayback()) audio.stop()
        stopSelf()
    }

    private fun releasePlayer() {
        scope.coroutineContext.cancelChildren()
        if (music != null && app.musicController == music?.controller) app.musicController = null
        music?.close()
        music = null
    }

    override fun onDestroy() {
        unregisterReceiver(noisy)
        releasePlayer()
        scope.cancel()
        super.onDestroy()
    }

    internal companion object {
        const val TITLE = "title"
    }
}
