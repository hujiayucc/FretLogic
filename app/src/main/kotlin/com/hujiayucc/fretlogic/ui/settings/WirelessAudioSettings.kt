package com.hujiayucc.fretlogic.ui.settings

import android.content.ActivityNotFoundException
import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.hujiayucc.fretlogic.R
import com.hujiayucc.fretlogic.core.audio.model.*

internal enum class WirelessPreset(val title: Int, val rate: AudioQualityMode, val depth: AudioBitDepth) {
    STANDARD(R.string.hifi_standard, AudioQualityMode.HIGH_44K_12V, AudioBitDepth.PCM16),
    HIGH(R.string.hifi_high, AudioQualityMode.HIGH_48K, AudioBitDepth.PCM24),
    HI_RES(R.string.hifi_wireless_hd, AudioQualityMode.ULTRA_96K_12V, AudioBitDepth.PCM24);

    fun available(sdk: Int) = depth != AudioBitDepth.PCM24 || sdk >= 31
}

@Composable
private fun routeText(devices: List<SystemAudioRoute>): String {
    val speaker = stringResource(R.string.hifi_speaker)
    val other = stringResource(R.string.hifi_other)
    return devices.joinToString(" · ") { device ->
        val type = when (device.kind) {
            SystemRouteKind.A2DP -> "Bluetooth A2DP"
            SystemRouteKind.LE_AUDIO -> "LE Audio"
            SystemRouteKind.SCO -> "Bluetooth SCO"
            SystemRouteKind.SPEAKER -> speaker
            SystemRouteKind.OTHER -> other
        }
        if (device.productName.isBlank() || device.kind == SystemRouteKind.SPEAKER) type
        else if (device.kind == SystemRouteKind.OTHER) device.productName
        else "${device.productName} ($type)"
    }
}

@Composable
internal fun WirelessAudioSettings(
    connected: List<SystemAudioRoute>,
    routes: List<SystemAudioRoute>?,
    rate: AudioQualityMode,
    depth: AudioBitDepth,
    onSelect: (WirelessPreset) -> Unit
) {
    val context = LocalContext.current
    HorizontalDivider()
    Text(stringResource(R.string.hifi_wireless), style = MaterialTheme.typography.titleMedium)
    Text(if (connected.isEmpty()) stringResource(R.string.hifi_bt_none)
        else stringResource(R.string.hifi_connected, routeText(connected)))
    Text(when {
        routes == null -> stringResource(R.string.hifi_route_idle)
        routes.isEmpty() -> stringResource(R.string.hifi_route_unknown)
        else -> stringResource(R.string.hifi_route, routeText(routes))
    })
    Text(stringResource(R.string.hifi_bt_hint), style = MaterialTheme.typography.bodySmall)
    TextButton({
        try {
            context.startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(context, R.string.hifi_bt_unavailable, Toast.LENGTH_LONG).show()
        } catch (_: SecurityException) {
            Toast.makeText(context, R.string.hifi_bt_unavailable, Toast.LENGTH_LONG).show()
        }
    }) { Text(stringResource(R.string.hifi_bt_settings)) }
    Text(stringResource(R.string.hifi_presets), style = MaterialTheme.typography.labelLarge)
    Column(Modifier.selectableGroup()) {
        WirelessPreset.entries.forEach { preset ->
            val selected = rate == preset.rate && depth == preset.depth
            val enabled = preset.available(Build.VERSION.SDK_INT)
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
                .selectable(selected, enabled = enabled, role = Role.RadioButton) { onSelect(preset) },
                verticalAlignment = Alignment.CenterVertically) {
                RadioButton(selected, onClick = null, enabled = enabled)
                Spacer(Modifier.width(10.dp))
                val khz = (preset.rate.config!!.sampleRateHz / 1000.0).toString().removeSuffix(".0")
                Text(stringResource(preset.title) + " · $khz kHz / ${preset.depth.bytes * 8} bit",
                    color = LocalContentColor.current.copy(alpha = if (enabled) 1f else 0.38f))
            }
        }
    }
    if (Build.VERSION.SDK_INT < 31) Text(stringResource(R.string.hifi_24_min), style = MaterialTheme.typography.bodySmall)
}
