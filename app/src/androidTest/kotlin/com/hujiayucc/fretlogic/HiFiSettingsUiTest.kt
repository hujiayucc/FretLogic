package com.hujiayucc.fretlogic

import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.*
import com.hujiayucc.fretlogic.core.audio.model.*
import com.hujiayucc.fretlogic.ui.settings.AudioOutputSettings
import com.hujiayucc.fretlogic.ui.settings.HiFiPlayerDialog
import com.hujiayucc.fretlogic.ui.settings.SettingSwitch
import com.hujiayucc.fretlogic.ui.settings.WirelessAudioSettings
import com.hujiayucc.fretlogic.ui.settings.WirelessPreset
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class HiFiSettingsUiTest {
    @get:Rule val compose = createScoresActivityComposeRule()

    private fun showTestContent(content: @Composable () -> Unit) {
        val activity = compose.activity
        compose.runOnUiThread { activity.setContent(content = content) }
    }

    @Test fun backgroundSettingHasOneAccessibleToggleForBothTheLabelAndTheSwitch() {
        val enabled = mutableStateOf(false)
        var changes = 0
        showTestContent {
            DefaultTestTheme {
                SettingSwitch(R.string.music_background, enabled.value) {
                    changes++
                    enabled.value = it
                }
            }
        }
        val row = compose.onNodeWithText(compose.activity.getString(R.string.music_background))
        row.assertIsOff().performTouchInput { click(Offset(width * 0.1f, centerY)) }
        row.assertIsOn().performTouchInput { click(Offset(width - 24f, centerY)) }
        row.assertIsOff()
        compose.runOnIdle { assertEquals(2, changes) }
    }

    @Test fun expandingAudioOnceShowsAllSettingsInlineWithoutClaimingUsb() {
        val activity = compose.activity
        val container = (activity.application as FretLogicApplication).container
        compose.waitUntil(10000) { container.ready }
        val before = container.preferences
        showTestContent {
            DefaultTestTheme {
                Column(Modifier.verticalScroll(rememberScrollState())) { AudioOutputSettings(container) }
            }
        }
        val section = compose.onNodeWithText(activity.getString(R.string.ui_output))
        val rate = compose.onNodeWithText(activity.getString(R.string.hifi_rate))
        rate.assertDoesNotExist()
        section.performClick()
        compose.onNode(isDialog()).assertDoesNotExist()
        rate.assertIsDisplayed()
        for (label in listOf(R.string.hifi_depth, R.string.music_background, R.string.hifi_connect,
            R.string.hifi_local, R.string.hifi_pick)) {
            compose.onNodeWithText(activity.getString(label)).performScrollTo().assertIsDisplayed()
        }
        section.performScrollTo().performClick()
        rate.assertDoesNotExist()
        compose.runOnIdle {
            assertEquals(before.audioQuality, container.preferences.audioQuality)
            assertEquals(before.audioBitDepth, container.preferences.audioBitDepth)
            assertEquals(before.audioOutput, container.preferences.audioOutput)
        }
    }

    @Test fun playerShortcutStillOpensAndClosesTheSharedControls() {
        val activity = compose.activity
        val container = (activity.application as FretLogicApplication).container
        compose.waitUntil(10000) { container.ready }
        val open = mutableStateOf(true)
        showTestContent {
            DefaultTestTheme {
                if (open.value) HiFiPlayerDialog(container) { open.value = false }
            }
        }
        compose.onNode(isDialog()).assertExists()
        compose.onNodeWithText(activity.getString(R.string.hifi_rate)).assertIsDisplayed()
        compose.onNodeWithText(activity.getString(R.string.hifi_pick)).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText(activity.getString(R.string.label_done)).performClick()
        compose.onNode(isDialog()).assertDoesNotExist()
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
