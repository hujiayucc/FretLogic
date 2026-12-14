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
    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == stopAction && session.isActive) session.controller.transportControls.stop()
        }
    }
    private var stopIntent: PendingIntent? = null
    private var foreground: Service? = null
    val promoted get() = foreground != null

    // Android exempts MediaStyle notifications linked to a media session from POST_NOTIFICATIONS.
    @SuppressLint("MissingPermission")
    fun show(title: String, cover: Bitmap, open: PendingIntent, service: Service?) {
        if (stopIntent != null) return
        try {
            manager.createNotificationChannel(NotificationChannel(
                CHANNEL, context.getString(R.string.music_notification_channel), NotificationManager.IMPORTANCE_LOW
            ).apply {
                setSound(null, null)
                setShowBadge(false)
            })
            val stop = PendingIntent.getBroadcast(context, 0, Intent(stopAction).setPackage(context.packageName),
                PendingIntent.FLAG_IMMUTABLE)
            ContextCompat.registerReceiver(context, receiver, IntentFilter(stopAction), ContextCompat.RECEIVER_NOT_EXPORTED)
            stopIntent = stop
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
                .addAction(Notification.Action.Builder(Icon.createWithResource(context, R.drawable.ic_music_stop),
                    context.getString(R.string.label_stop), stop).build())
                .setStyle(Notification.MediaStyle().setMediaSession(session.sessionToken).setShowActionsInCompactView(0))
                .build()
            if (service == null) manager.notify(ID, notification)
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
