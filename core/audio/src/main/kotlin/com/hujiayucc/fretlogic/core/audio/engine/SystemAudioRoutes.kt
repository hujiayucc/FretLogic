package com.hujiayucc.fretlogic.core.audio.engine

import android.content.Context
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.AudioRouting
import android.media.AudioTrack
import android.os.Build
import android.os.Handler
import android.os.Looper
import com.hujiayucc.fretlogic.core.audio.model.SystemAudioRoute
import com.hujiayucc.fretlogic.core.audio.model.SystemRouteKind
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged

internal fun routeKind(type: Int) = when (type) {
    AudioDeviceInfo.TYPE_BLUETOOTH_A2DP -> SystemRouteKind.A2DP
    AudioDeviceInfo.TYPE_BLE_HEADSET, AudioDeviceInfo.TYPE_BLE_SPEAKER,
    AudioDeviceInfo.TYPE_BLE_BROADCAST -> SystemRouteKind.LE_AUDIO
    AudioDeviceInfo.TYPE_BLUETOOTH_SCO -> SystemRouteKind.SCO
    AudioDeviceInfo.TYPE_BUILTIN_SPEAKER, AudioDeviceInfo.TYPE_BUILTIN_SPEAKER_SAFE -> SystemRouteKind.SPEAKER
    else -> SystemRouteKind.OTHER
}

private fun AudioDeviceInfo.route() = SystemAudioRoute(routeKind(type), productName?.toString().orEmpty())

// Connected sinks are candidates only. They do not identify the path of a playing track.
internal fun connectedWirelessDevices(context: Context) = callbackFlow {
    val manager = context.getSystemService(AudioManager::class.java)
    fun refresh() {
        trySend(manager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
            .map { it.route() }.filter { it.kind.wireless }.distinct())
    }
    val callback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>) = refresh()
        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>) = refresh()
    }
    manager.registerAudioDeviceCallback(callback, Handler(Looper.getMainLooper()))
    refresh()
    awaitClose { manager.unregisterAudioDeviceCallback(callback) }
}.distinctUntilChanged()

internal class TrackRoutes(
    private val track: AudioTrack,
    private val publish: (List<SystemAudioRoute>?) -> Unit
) : AudioRouting.OnRoutingChangedListener {
    private var active = false

    @Synchronized fun start() {
        if (active) return
        active = true
        track.addOnRoutingChangedListener(this, Handler(Looper.getMainLooper()))
        onRoutingChanged(track)
    }

    @Synchronized override fun onRoutingChanged(router: AudioRouting) {
        if (!active) return
        val devices = if (Build.VERSION.SDK_INT >= 36) track.routedDevices else listOfNotNull(track.routedDevice)
        publish(devices.map { it.route() }.distinct())
    }

    @Synchronized fun stop() {
        if (!active) return
        active = false
        track.removeOnRoutingChangedListener(this)
        publish(null)
    }
}
