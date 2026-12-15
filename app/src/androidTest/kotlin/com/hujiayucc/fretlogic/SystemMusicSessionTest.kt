package com.hujiayucc.fretlogic

import android.app.Notification
import android.app.NotificationManager
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.PlaybackState
import android.net.Uri
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import com.hujiayucc.fretlogic.core.audio.model.DsdMode
import com.hujiayucc.fretlogic.ui.workbench.ForegroundMusicSession
import com.hujiayucc.fretlogic.ui.workbench.MusicNotification
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test

class SystemMusicSessionTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val inspectIsland = InstrumentationRegistry.getArguments().getString("inspectIsland") == "true"

    @Test fun platformControllerPublishesMusicAndHandlesTransportCommands() {
        for (pause in listOf(false, true)) {
            val stopped = CountDownLatch(1)
            val released = CountDownLatch(1)
            lateinit var music: ForegroundMusicSession
            val callback = object : MediaController.Callback() {
                override fun onSessionDestroyed() { released.countDown() }
            }
            instrumentation.runOnMainSync {
                music = ForegroundMusicSession(context, "Test") { stopped.countDown() }
                music.controller.registerCallback(callback)
            }
            try {
                val controller = music.controller
                val attributes = requireNotNull(controller.playbackInfo).audioAttributes
                assertEquals(AudioAttributes.USAGE_MEDIA, attributes.usage)
                assertEquals(AudioAttributes.CONTENT_TYPE_MUSIC, attributes.contentType)
                assertEquals(PlaybackState.STATE_PLAYING, controller.playbackState?.state)
                assertEquals("Test", controller.metadata?.getString(MediaMetadata.METADATA_KEY_TITLE))
                if (pause) controller.transportControls.pause() else controller.transportControls.stop()
                assertTrue(stopped.await(3, TimeUnit.SECONDS))
            } finally {
                instrumentation.runOnMainSync { music.close() }
            }
            assertTrue(released.await(3, TimeUnit.SECONDS))
            music.controller.unregisterCallback(callback)
        }
    }

    private val notifications get() = context.getSystemService(NotificationManager::class.java)
        .activeNotifications.filter { it.id == MusicNotification.ID || it.id == MusicNotification.SERVICE_ID }

    @Test fun silentMusicPublishesOneControllableCardAndRemovesIt() = runBlocking {
        val silence = ByteArray(48000 * 4 * 6)
        val track = AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
            .setAudioFormat(AudioFormat.Builder().setSampleRate(48000)
                .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).setEncoding(AudioFormat.ENCODING_PCM_16BIT).build())
            .setTransferMode(AudioTrack.MODE_STATIC).setBufferSizeInBytes(silence.size).build()
        val stopped = CompletableDeferred<Unit>()
        try {
            assertEquals(silence.size, track.write(silence, 0, silence.size))
            track.play()
            val title = context.getString(R.string.tab_scores)
            withContext(Dispatchers.Main) {
                val music = ForegroundMusicSession(context, title) { stopped.complete(Unit) }
                try {
                    music.showPlaybackNotification()
                    music.showPlaybackNotification()
                    withTimeout(3000) { while (notifications.isEmpty()) delay(30) }
                    val card = notifications.single().notification
                    assertEquals(Notification.CATEGORY_TRANSPORT, card.category)
                    assertEquals(Notification.MediaStyle::class.java.name, card.extras.getString(Notification.EXTRA_TEMPLATE))
                    assertEquals(music.controller.sessionToken, androidx.core.os.BundleCompat.getParcelable(
                        card.extras, Notification.EXTRA_MEDIA_SESSION, android.media.session.MediaSession.Token::class.java))
                    assertEquals(title, card.extras.getCharSequence(Notification.EXTRA_TITLE))
                    assertEquals(music.controller.sessionActivity, card.contentIntent)
                    assertNotNull(card.contentIntent)
                    assertNotNull(card.getLargeIcon())
                    assertNotNull(music.controller.metadata?.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART))
                    android.util.Log.i("HiFiCheck", "Music card active")
                    if (inspectIsland) delay(4000)
                    card.actions.single().actionIntent.send()
                    withTimeout(2000) { stopped.await() }
                } finally {
                    music.close()
                }
            }
            withTimeout(3000) { while (notifications.isNotEmpty()) delay(30) }
        } finally {
            track.release()
        }
    }

    @Test fun playingSilentWavAttachesAndDetachesTheActivityController() = checkPlayback(background = false)

    @Test fun backgroundMusicSurvivesHomeAndStopsFromCard() = checkPlayback(background = true)

    private fun checkPlayback(background: Boolean) {
        val host = launchScoresActivity(context, instrumentation)
        val app = context.applicationContext as FretLogicApplication
        val container = app.container
        val audio = container.audio
        val wav = File.createTempFile("session", ".wav", context.cacheDir)
        try {
            val bytes = 96000 * 2 * 3 * (if (inspectIsland) 12 else 6)
            val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
                .put("RIFF".toByteArray()).putInt(bytes + 36).put("WAVEfmt ".toByteArray())
                .putInt(16).putShort(1).putShort(2).putInt(96000).putInt(96000 * 6)
                .putShort(6).putShort(24).put("data".toByteArray()).putInt(bytes)
            wav.outputStream().use { it.write(header.array()); it.write(ByteArray(bytes)) }
            runBlocking {
                withContext(Dispatchers.Main) {
                    withTimeout(8000) { while (!container.ready || !host.activity.hasWindowFocus()) delay(25) }
                    check(!audio.hiFi.exclusive)
                    container.applyPreviewPreferences { it.copy(backgroundMusic = background) }
                    delay(120)
                    assertNull(host.activity.mediaController)
                    audio.playFile(Uri.fromFile(wav), DsdMode.NATIVE)
                    withTimeout(3500) {
                        while (host.activity.mediaController == null ||
                            audio.hiFi.status.value.systemRoutes.isNullOrEmpty()) delay(25)
                    }
                    val controller = requireNotNull(host.activity.mediaController)
                    assertEquals(PlaybackState.STATE_PLAYING, controller.playbackState?.state)
                    assertEquals(host.activity.getString(R.string.hifi_local),
                        controller.metadata?.getString(MediaMetadata.METADATA_KEY_TITLE))
                    android.util.Log.i("HiFiCheck", "Music session route=" +
                        audio.hiFi.status.value.systemRoutes?.map { it.kind })
                    withTimeout(2000) { while (notifications.isEmpty()) delay(30) }
                    assertEquals(if (background) MusicNotification.SERVICE_ID else MusicNotification.ID,
                        notifications.single().id)
                    controller.transportControls.pause()
                    withTimeout(2000) {
                        while (audio.transport.value?.paused != true ||
                            controller.playbackState?.state != PlaybackState.STATE_PAUSED) delay(25)
                    }
                    assertTrue(audio.isPlaying.value)
                    assertEquals(2, notifications.single().notification.actions.size)
                    controller.transportControls.play()
                    withTimeout(2000) {
                        while (audio.transport.value?.paused != false ||
                            controller.playbackState?.state != PlaybackState.STATE_PLAYING) delay(25)
                    }
                    if (background) {
                        withContext(Dispatchers.IO) { UiDevice.getInstance(instrumentation).pressHome() }
                        withTimeout(2000) {
                            while (host.activity.lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)) delay(25)
                        }
                        assertTrue(audio.isPlaying.value)
                        assertEquals(controller.sessionToken, app.musicController?.sessionToken)
                        android.util.Log.i("HiFiCheck", "Background music active")
                        if (inspectIsland) delay(6500)
                        notifications.single().notification.actions.last().actionIntent.send()
                    } else {
                        controller.transportControls.stop()
                    }
                    withTimeout(3000) {
                        while (audio.isPlaying.value || app.musicController != null || notifications.isNotEmpty() ||
                            (!background && host.activity.mediaController != null)) delay(25)
                    }
                }
            }
        } finally {
            audio.stop()
            wav.delete()
            host.close(instrumentation)
        }
    }
}
