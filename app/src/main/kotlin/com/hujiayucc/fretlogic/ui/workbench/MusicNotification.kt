package com.hujiayucc.fretlogic.ui.workbench

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.drawable.Icon
import android.media.session.MediaSession
import androidx.core.content.ContextCompat
import com.hujiayucc.fretlogic.MainActivity
import com.hujiayucc.fretlogic.R
import java.util.UUID

/** System UI and HyperOS music islands consume the same MediaStyle notification and token. */
internal class MusicNotification(private val context: Context, private val session: MediaSession) : AutoCloseable {
    private val manager = context.getSystemService(NotificationManager::class.java)
    private val stopAction = "${context.packageName}.music.STOP.${UUID.randomUUID()}"
    private val pauseAction = "$stopAction.pause"
    private val playAction = "$stopAction.play"
    private var transportIntent: PendingIntent? = null
    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (!session.isActive) return
            when (intent.action) {
                stopAction -> session.controller.transportControls.stop()
                pauseAction -> session.controller.transportControls.pause()
                playAction -> session.controller.transportControls.play()
            }
        }
    }
    private var stopIntent: PendingIntent? = null
    private var foreground: Service? = null
    val promoted get() = foreground != null

    // Android exempts MediaStyle notifications linked to a media session from POST_NOTIFICATIONS.
    @SuppressLint("MissingPermission")
    fun show(title: String, cover: Bitmap, open: PendingIntent, service: Service?, paused: Boolean? = null) {
        val initial = stopIntent == null
        try {
            if (initial) manager.createNotificationChannel(NotificationChannel(
                CHANNEL, context.getString(R.string.music_notification_channel), NotificationManager.IMPORTANCE_LOW
            ).apply {
                setSound(null, null)
                setShowBadge(false)
            })
            fun command(action: String) = PendingIntent.getBroadcast(context, 0, Intent(action).setPackage(context.packageName),
                PendingIntent.FLAG_IMMUTABLE)
            val stop = stopIntent ?: command(stopAction).also {
                val filter = IntentFilter(stopAction).apply { addAction(pauseAction); addAction(playAction) }
                ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
                stopIntent = it
            }
            val notification = Notification.Builder(context, CHANNEL)
                .setCategory(Notification.CATEGORY_TRANSPORT)
                .setSmallIcon(R.drawable.ic_music_status)
                .setLargeIcon(cover)
                .setContentTitle(title)
                .setContentText(context.getString(R.string.app_name))
                .setContentIntent(open)
                .setOnlyAlertOnce(true)
                .setShowWhen(false)
                .setOngoing(true)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .apply {
                    if (paused != null) {
                        val action = command(if (paused) playAction else pauseAction)
                        if (transportIntent != action) transportIntent?.cancel()
                        transportIntent = action
                        addAction(Notification.Action.Builder(Icon.createWithResource(context,
                            if (paused) android.R.drawable.ic_media_play else android.R.drawable.ic_media_pause),
                            context.getString(if (paused) R.string.ui_resume else R.string.transcribe_sync_pause), action).build())
                    }
                }
                .addAction(Notification.Action.Builder(Icon.createWithResource(context, R.drawable.ic_music_stop),
                    context.getString(R.string.label_stop), stop).build())
                .setStyle(Notification.MediaStyle().setMediaSession(session.sessionToken).apply {
                    if (paused == null) setShowActionsInCompactView(0) else setShowActionsInCompactView(0, 1)
                })
                .build()
            if (service == null) manager.notify(ID, notification)
            else if (foreground === service) manager.notify(SERVICE_ID, notification)
            else {
                service.startForeground(SERVICE_ID, notification)
                foreground = service
            }
        } catch (_: IllegalStateException) {
            close()
        } catch (_: SecurityException) {
            // A device policy may block notifications. Keep the audio and system session alive.
            close()
        }
    }

    override fun close() {
        val stop = stopIntent ?: return
        stopIntent = null
        context.unregisterReceiver(receiver)
        stop.cancel()
        transportIntent?.cancel()
        transportIntent = null
        try {
            foreground?.stopForeground(Service.STOP_FOREGROUND_REMOVE) ?: manager.cancel(ID)
            foreground = null
        } catch (_: SecurityException) {
            // Notifications can be disabled while playback is running.
        }
    }

    companion object {
        const val ID = 4103
        const val SERVICE_ID = 4104
        private const val CHANNEL = "fretlogic_music"

        fun openPlayer(context: Context): PendingIntent = PendingIntent.getActivity(
            context, ID, Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE
        )
    }
}
