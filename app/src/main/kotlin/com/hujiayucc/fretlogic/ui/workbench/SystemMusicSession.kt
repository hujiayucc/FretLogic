package com.hujiayucc.fretlogic.ui.workbench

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
    if (background && !app.backgroundUnavailable) {
        val controller = app.musicController
        LifecycleStartEffect(activity, title) {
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
                val audio = app.container.audio
                if (!app.container.preferences.backgroundMusic || !audio.backgroundEligible ||
                    !audio.isPlaying.value || audio.hiFi.exclusive) {
                    activity.stopService(Intent(activity, MusicPlaybackService::class.java))
                }
            }
        }
        return
    }
    LifecycleStartEffect(activity, title) {
        val music = ForegroundMusicSession(activity, title) { stopPlayback.value() }
        activity.mediaController = music.controller
        music.showPlaybackNotification()
        onStopOrDispose {
            if (activity.mediaController?.sessionToken == music.controller.sessionToken) activity.mediaController = null
            music.close()
        }
    }
}

internal class ForegroundMusicSession(context: Context, private val title: String, stop: () -> Unit) : AutoCloseable {
    private val session = MediaSession(context, "FretLogic")
    private val notification = MusicNotification(context, session)
    private val openPlayer = MusicNotification.openPlayer(context)
    private val cover = requireNotNull(AppCompatResources.getDrawable(context, R.mipmap.ic_launcher))
        .toBitmap(256, 256)
    val controller get() = session.controller

    val promoted get() = notification.promoted
    fun showPlaybackNotification(service: Service? = null) = notification.show(title, cover, openPlayer, service)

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
            // Match the workbench's stop button. Never start a score from a stale headset command.
            override fun onPause() = onStop()
            override fun onStop() {
                if (session.isActive) stop()
            }
        })
        session.setPlaybackState(PlaybackState.Builder()
            .setActions(PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_STOP)
            .setState(PlaybackState.STATE_PLAYING, PlaybackState.PLAYBACK_POSITION_UNKNOWN, 1f)
            .build())
        session.isActive = true
    }

    override fun close() {
        session.isActive = false
        notification.close()
        session.setCallback(null)
        session.release()
    }
}
