package com.hujiayucc.fretlogic.ui.workbench

import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.hujiayucc.fretlogic.core.audio.engine.AndroidGuitarAudioEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import android.app.Service
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import androidx.activity.compose.LocalActivity
import androidx.appcompat.content.res.AppCompatResources
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.res.stringResource
import androidx.core.graphics.drawable.toBitmap
import androidx.lifecycle.compose.LifecycleStartEffect
import com.hujiayucc.fretlogic.FretLogicApplication
import com.hujiayucc.fretlogic.R

/** Publish foreground music to Android without creating a second player or exposing file paths. */
@Composable
internal fun SystemMusicSession(titleId: Int, background: Boolean, stop: () -> Unit) {
    val activity = LocalActivity.current ?: return
    val stopPlayback = rememberUpdatedState(stop)
    val title = stringResource(titleId)
    val app = activity.application as FretLogicApplication
    val audio = app.container.audio
    val transport by audio.transport.collectAsState()
    val sessionId = transport?.id
    if (background && !app.backgroundUnavailable) {
        val controller = app.musicController
        LifecycleStartEffect(activity, title, sessionId) {
            // Start while visible. Only the service may keep playback after onStop.
            try {
                activity.startService(Intent(activity, MusicPlaybackService::class.java)
                    .putExtra(MusicPlaybackService.TITLE, title))
            } catch (_: IllegalStateException) {
                app.backgroundUnavailable = true
            } catch (_: SecurityException) {
                app.backgroundUnavailable = true
            }
            onStopOrDispose {}
        }
        DisposableEffect(activity, controller) {
            activity.mediaController = controller
            onDispose {
                if (activity.mediaController == controller) activity.mediaController = null
            }
        }
        DisposableEffect(activity) {
            onDispose {
                if (!app.container.preferences.backgroundMusic || !audio.backgroundEligible ||
                    !audio.isPlaying.value || audio.hiFi.exclusive) {
                    activity.stopService(Intent(activity, MusicPlaybackService::class.java))
                }
            }
        }
        return
    }
    LifecycleStartEffect(activity, title, sessionId) {
        val music = ForegroundMusicSession(activity, title, audio) { stopPlayback.value() }
        activity.mediaController = music.controller
        music.showPlaybackNotification()
        onStopOrDispose {
            if (activity.mediaController?.sessionToken == music.controller.sessionToken) activity.mediaController = null
            music.close()
        }
    }
}

internal class ForegroundMusicSession(
    context: Context, private val title: String, private val audio: AndroidGuitarAudioEngine? = null, stop: () -> Unit
) : AutoCloseable {
    private val scope = CoroutineScope(Dispatchers.Main.immediate + SupervisorJob())
    private val transport = audio?.transport?.value
    val playbackId = transport?.id
    private var paused = transport?.paused ?: false
    private var showing = false
    private var service: Service? = null
    private val session = MediaSession(context, "FretLogic")
    private val notification = MusicNotification(context, session)
    private val openPlayer = MusicNotification.openPlayer(context)
    private val cover = requireNotNull(AppCompatResources.getDrawable(context, R.mipmap.ic_launcher))
        .toBitmap(256, 256)
    val controller get() = session.controller

    val promoted get() = notification.promoted
    fun showPlaybackNotification(service: Service? = null) {
        this.service = service
        showing = true
        notification.show(title, cover, openPlayer, service, paused.takeIf { transport?.canPause == true })
    }

    private fun publish() {
        val action = if (paused) PlaybackState.ACTION_PLAY else PlaybackState.ACTION_PAUSE
        session.setPlaybackState(PlaybackState.Builder()
            .setActions(action or PlaybackState.ACTION_STOP or
                (if (transport?.canPause == true) PlaybackState.ACTION_PLAY_PAUSE else 0L))
            .setState(if (paused) PlaybackState.STATE_PAUSED else PlaybackState.STATE_PLAYING,
                PlaybackState.PLAYBACK_POSITION_UNKNOWN, if (paused) 0f else 1f)
            .build())
        if (showing) showPlaybackNotification(service)
    }

    init {
        session.setPlaybackToLocal(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                .build()
        )
        session.setSessionActivity(openPlayer)
        session.setMetadata(MediaMetadata.Builder()
            .putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, cover)
            .putString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE, title)
            .putString(MediaMetadata.METADATA_KEY_TITLE, title)
            .putString(MediaMetadata.METADATA_KEY_ARTIST, context.getString(R.string.app_name))
            .build())
        session.setCallback(object : MediaSession.Callback() {
            private fun valid() = session.isActive && audio?.transport?.value?.id == playbackId
            override fun onPlay() {
                if (valid() && transport?.canPause == true) audio?.setPaused(transport.id, false)
            }
            override fun onPause() {
                if (!valid()) return
                if (transport?.canPause == true) audio?.setPaused(transport.id, true) else stop()
            }
            override fun onStop() {
                if (valid()) stop()
            }
        })
        publish()
        session.isActive = true
        if (audio != null && transport != null) scope.launch {
            audio.transport.collect { current ->
                if (current?.id == transport.id && current.paused != paused && session.isActive) {
                    paused = current.paused
                    publish()
                }
            }
        }
    }

    override fun close() {
        scope.cancel()
        showing = false
        service = null
        session.isActive = false
        notification.close()
        session.setCallback(null)
        session.release()
    }
}
