package com.hujiayucc.fretlogic

import androidx.activity.compose.setContent
import androidx.compose.ui.test.*
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import com.hujiayucc.fretlogic.core.audio.model.*
import com.hujiayucc.fretlogic.ui.settings.WirelessAudioSettings
import com.hujiayucc.fretlogic.ui.settings.WirelessPreset
import com.hujiayucc.fretlogic.ui.settings.HiFiSetting
import org.junit.Rule
import org.junit.Test

class HiFiSettingsUiTest {
    @get:Rule val compose = createScoresActivityComposeRule()

    private fun showTestContent(content: @Composable () -> Unit) {
        val activity = compose.activity
        compose.runOnUiThread { activity.setContent(content = content) }
    }

    @Test fun displaysFormatsWithoutClaimingUsbOrChangingSettings() {
        val activity = compose.activity
        val container = (activity.application as FretLogicApplication).container
        compose.waitUntil(10000) { container.ready }
        showTestContent { DefaultTestTheme { HiFiSetting(container) } }
        compose.onNodeWithText(activity.getString(R.string.label_audio_quality) + " · HiFi").performClick()
        compose.onNodeWithText(activity.getString(R.string.hifi_rate)).assertIsDisplayed()
        compose.onNodeWithText(activity.getString(R.string.hifi_depth)).assertIsDisplayed()
        compose.onNodeWithText(activity.getString(R.string.hifi_pick)).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText(activity.getString(R.string.label_done)).performClick()
    }

    @Test fun connectedIsNotActiveAndPresetsSelectBothFields() {
        val activity = compose.activity
        val headset = SystemAudioRoute(SystemRouteKind.A2DP, "Test headset")
        val devices = mutableStateOf(listOf(headset))
        val routes = mutableStateOf<List<SystemAudioRoute>?>(null)
        val selected = mutableStateOf(WirelessPreset.STANDARD)
        showTestContent {
            DefaultTestTheme {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    WirelessAudioSettings(devices.value, routes.value, selected.value.rate, selected.value.depth) {
                        selected.value = it
                    }
                }
            }
        }
        compose.onNodeWithText(activity.getString(R.string.hifi_route_idle)).assertExists()
        compose.onNodeWithText(activity.getString(R.string.hifi_connected, "Test headset (Bluetooth A2DP)")).assertExists()
        compose.runOnIdle { routes.value = listOf(SystemAudioRoute(SystemRouteKind.SPEAKER, "")) }
        compose.onNodeWithText(activity.getString(R.string.hifi_route, activity.getString(R.string.hifi_speaker))).assertExists()
        compose.runOnIdle { routes.value = listOf(headset) }
        compose.onNodeWithText(activity.getString(R.string.hifi_route, "Test headset (Bluetooth A2DP)")).assertExists()
        compose.runOnIdle {
            routes.value = null
            devices.value = emptyList()
        }
        compose.onNodeWithText(activity.getString(R.string.hifi_bt_none)).assertExists()
        for (preset in WirelessPreset.entries) {
            val node = compose.onNodeWithText(activity.getString(preset.title) + " ·", substring = true)
            if (preset.available(android.os.Build.VERSION.SDK_INT)) {
                node.performScrollTo().performClick().assertIsSelected()
            } else node.assertIsNotEnabled()
        }
    }
}
