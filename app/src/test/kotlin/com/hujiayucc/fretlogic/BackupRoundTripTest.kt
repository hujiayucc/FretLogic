package com.hujiayucc.fretlogic

import com.hujiayucc.fretlogic.data.currentPrivacyNoticeVersion
import com.hujiayucc.fretlogic.core.audio.model.AudioQualityMode
import com.hujiayucc.fretlogic.core.audio.model.AudioBitDepth
import com.hujiayucc.fretlogic.core.audio.model.AudioOutputMode
import com.hujiayucc.fretlogic.core.audio.model.DsdMode
import com.hujiayucc.fretlogic.core.audio.model.SoundBankPreset
import com.hujiayucc.fretlogic.core.theory.codec.FretLogicBackupCodec
import com.hujiayucc.fretlogic.core.theory.codec.JsonProgressionCodec
import com.hujiayucc.fretlogic.core.theory.engine.ChordParser
import com.hujiayucc.fretlogic.core.theory.model.*
import com.hujiayucc.fretlogic.data.AppLanguage
import com.hujiayucc.fretlogic.data.BottomNavigationAppearance
import com.hujiayucc.fretlogic.data.BottomNavigationStyle
import com.hujiayucc.fretlogic.data.UpdateSource
import com.hujiayucc.fretlogic.data.decodeStoredWorkbench
import com.hujiayucc.fretlogic.data.decodeWorkbenchPreferences
import com.hujiayucc.fretlogic.data.ScoreImportMode
import com.hujiayucc.fretlogic.data.WorkbenchPreferences
import com.hujiayucc.fretlogic.data.mergeLibraries
import com.hujiayucc.fretlogic.ui.settings.WirelessPreset
import com.hujiayucc.fretlogic.ui.settings.appLanguageForTag
import com.hujiayucc.fretlogic.ui.settings.languageLabelRes
import com.hujiayucc.fretlogic.ui.theme.AppThemeStyle
import kotlinx.serialization.encodeToString
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class BackupRoundTripTest {
    @Test fun wirelessPresetsUseExistingPreferencesAndRespectPcm24ApiLevel() {
        val presets = WirelessPreset.entries
        assertEquals(listOf(44100, 48000, 96000), presets.map { it.rate.config!!.sampleRateHz })
        assertEquals(listOf(AudioBitDepth.PCM16, AudioBitDepth.PCM24, AudioBitDepth.PCM24), presets.map { it.depth })
        assertEquals(listOf(WirelessPreset.STANDARD), presets.filter { it.available(30) })
        for (preset in presets) {
            assertTrue(preset.available(31))
            val prefs = WorkbenchPreferences(audioQuality = preset.rate, audioBitDepth = preset.depth)
            assertEquals(prefs, decodeWorkbenchPreferences(JsonProgressionCodec.json.encodeToString(prefs)))
        }
    }

    private val quality = ChordQualitySpec(
        "custom", suffix = "test", requiredIntervals = listOf(Interval(0, 0, "1"), Interval(4, 2, "3")),
        isCustom = true
    )
    private val chord = ChordSpec(NoteSpelling(NoteLetter.C), quality)
    private val payload = FretLogicBackupPayload(
        exportedAtEpochMs = 123,
        favoriteChords = listOf("Ctest"),
        customTunings = listOf(Tuning("u-std", customName = "User", openMidiNotes = listOf(40, 45, 50, 55, 59, 64))),
        customChordQualities = listOf(quality),
        customScales = listOf(CustomScaleSpec("u-scale", "User", quality.requiredIntervals)),
        customProgressions = listOf(Progression(id = "u-song", bars = listOf(ProgressionBar("bar", chord))))
    )

    @Test
    fun restoresFavoritesOfCustomChordTypesWithoutExistingRegistryEntries() {
        assertEquals(null, ChordParser.parse("Ctest"))
        val restored = FretLogicBackupCodec.decode(FretLogicBackupCodec.encode(payload)).getOrThrow()
        assertEquals(payload, restored)
        assertEquals(null, ChordParser.parse("Ctest"))
    }

    @Test
    fun mergeKeepsLocalEntriesAndReplacesMatchingIds() {
        val updated = payload.customTunings.single().copy(customName = "Updated")
        val incoming = payload.copy(favoriteChords = listOf("Ctest", "D7"), customTunings = listOf(updated))
        val merged = mergeLibraries(payload.copy(favoriteChords = listOf("G7")), incoming)
        assertEquals(listOf("G7", "Ctest", "D7"), merged.favoriteChords)
        assertEquals(listOf(updated), merged.customTunings)
        assertEquals(merged, FretLogicBackupCodec.decode(FretLogicBackupCodec.encode(merged)).getOrThrow())
    }

    @Test
    fun rejectsUnsupportedVersionsEmptyProgressionsAndInvalidMidi() {
        val json = JsonProgressionCodec.json
        val empty = payload.copy(customProgressions = listOf(payload.customProgressions.single().copy(bars = emptyList())))
        assertTrue(FretLogicBackupCodec.decode(json.encodeToString(empty)).isFailure)
        assertTrue(FretLogicBackupCodec.decode(json.encodeToString(payload.copy(schemaVersion = 2))).isFailure)
        assertTrue(FretLogicBackupCodec.decode(json.encodeToString(payload).replace("[40,45", "[1,45")).isFailure)
    }

    @Test
    fun settingsRestoreOlderDefaultsAndRoundTrip() {
        val json = JsonProgressionCodec.json
        val old = json.decodeFromString<WorkbenchPreferences>("""{"capo":3}""")
        assertEquals(WorkbenchPreferences(capo = 3), old)
        assertEquals(1, old.acceptedPrivacyVersion)
        assertTrue(old.acceptedPrivacyVersion < currentPrivacyNoticeVersion)
        assertEquals(AppThemeStyle.LIQUID_GLASS, old.theme)
        val fromCalibration = json.decodeFromString<WorkbenchPreferences>("""{"calibrateScoreImports":true}""")
        assertEquals(ScoreImportMode.LOCAL, fromCalibration.scoreImportMode)
        val classic = json.decodeFromString<WorkbenchPreferences>("""{"theme":"CLASSIC_STUDIO"}""")
        assertEquals(AppThemeStyle.CLASSIC_STUDIO, classic.theme)
        val changed = old.copy(language = AppLanguage.SIMPLIFIED_CHINESE, bpm = 128, leftHanded = true, completedIntroduction = true, scoreImportMode = ScoreImportMode.TRANSCRIBE)
        assertEquals(changed, json.decodeFromString<WorkbenchPreferences>(json.encodeToString(changed)))
    }

    @Test fun qualityChoicesSurviveRestartAndOlderSettings() {
        assertEquals(AudioQualityMode.AUTO, decodeWorkbenchPreferences("{}").audioQuality)
        assertEquals(AudioBitDepth.AUTO, decodeWorkbenchPreferences("{}").audioBitDepth)
        assertEquals(AudioOutputMode.SYSTEM, decodeWorkbenchPreferences("{}").audioOutput)
        for (depth in AudioBitDepth.entries) {
            val prefs = WorkbenchPreferences(audioBitDepth = depth, audioOutput = AudioOutputMode.USB, dsdMode = DsdMode.DOP)
            assertEquals(prefs, decodeWorkbenchPreferences(JsonProgressionCodec.json.encodeToString(prefs)))
        }
        for (quality in AudioQualityMode.entries) {
            val prefs = WorkbenchPreferences(audioQuality = quality)
            assertEquals(quality, decodeWorkbenchPreferences(JsonProgressionCodec.json.encodeToString(prefs)).audioQuality)
        }
    }

    @Test
    fun instrumentChoiceSurvivesOldBrightnessSettingsAndRestarts() {
        val old = decodeWorkbenchPreferences("""{"soundBank":"NYLON_CLASSICAL","brightness":0.97,"capo":2}""")
        assertEquals(SoundBankPreset.NYLON_CLASSICAL, old.soundBank)
        assertEquals(2, old.capo)
        assertEquals(SoundBankPreset.ACOUSTIC_STEEL, decodeWorkbenchPreferences("""{"brightness":0.15}""").soundBank)
        for (instrument in SoundBankPreset.entries) {
            val selected = old.copy(soundBank = instrument)
            val saved = JsonProgressionCodec.json.encodeToString(selected)
            assertTrue("brightness" !in saved)
            assertEquals(selected, decodeWorkbenchPreferences(saved))
        }
    }

    @Test
    fun importModeMigratesTheExistingChoiceAndRoundTripsEveryMode() {
        assertEquals(ScoreImportMode.LOCAL, decodeWorkbenchPreferences("{}").scoreImportMode)
        assertEquals(ScoreImportMode.LOCAL, decodeWorkbenchPreferences("""{"useAiScoreConversion":false}""").scoreImportMode)
        val previous = decodeWorkbenchPreferences("""{"useAiScoreConversion":true,"capo":3}""")
        assertEquals(ScoreImportMode.TRANSCRIBE, previous.scoreImportMode)
        val explicit = decodeWorkbenchPreferences("""{"useAiScoreConversion":true,"scoreImportMode":"REPAIR"}""")
        assertEquals(ScoreImportMode.REPAIR, explicit.scoreImportMode)
        for (mode in ScoreImportMode.entries) {
            val updated = previous.copy(scoreImportMode = mode)
            assertEquals(updated, decodeWorkbenchPreferences(JsonProgressionCodec.json.encodeToString(updated)))
        }
    }

    @Test
    fun navigationAppearanceDefaultsForExistingLayoutsAndRoundTrips() {
        val json = JsonProgressionCodec.json
        val old = json.decodeFromString<WorkbenchPreferences>("""{"bottomNavigationStyle":"FLOATING"}""")
        assertEquals(BottomNavigationStyle.FLOATING, old.bottomNavigationStyle)
        assertEquals(BottomNavigationAppearance.DEFAULT, old.bottomNavigationAppearance)
        for (appearance in BottomNavigationAppearance.entries) {
            val changed = old.copy(bottomNavigationAppearance = appearance)
            assertEquals(changed, json.decodeFromString<WorkbenchPreferences>(json.encodeToString(changed)))
        }
    }

    @Test
    fun corruptedStoredJsonFallsBackGracefullyInsteadOfThrowing() {
        val corruptedSettings = decodeStoredWorkbench("{broken json", FretLogicBackupCodec.encode(payload))
        assertTrue(corruptedSettings.corrupted)
        assertEquals(WorkbenchPreferences(), corruptedSettings.preferences)
        assertEquals(payload, corruptedSettings.library)

        val corruptedLibrary = decodeStoredWorkbench("""{"capo":2}""", "{bad library")
        assertTrue(corruptedLibrary.corrupted)
        assertEquals(2, corruptedLibrary.preferences.capo)
        assertEquals(FretLogicBackupPayload(exportedAtEpochMs = 0), corruptedLibrary.library)

        val healthy = decodeStoredWorkbench("""{"capo":4}""", FretLogicBackupCodec.encode(payload))
        assertTrue(!healthy.corrupted)
        assertEquals(4, healthy.preferences.capo)
        assertEquals(payload, healthy.library)
    }

    @Test
    fun appLanguageRoundTripsAndResolvesRegionalTags() {
        val json = JsonProgressionCodec.json
        for (language in AppLanguage.entries) {
            val saved = json.encodeToString(WorkbenchPreferences(language = language))
            assertEquals(language, decodeWorkbenchPreferences(saved).language)
            assertTrue(languageLabelRes(language) != 0)
        }
        assertEquals(AppLanguage.JAPANESE, appLanguageForTag("ja"))
        assertEquals(AppLanguage.JAPANESE, appLanguageForTag("ja-JP"))
        assertEquals(AppLanguage.SPANISH, appLanguageForTag("es"))
        assertEquals(AppLanguage.SPANISH, appLanguageForTag("es-419"))
        assertEquals(AppLanguage.KOREAN, appLanguageForTag("ko"))
        assertEquals(AppLanguage.KOREAN, appLanguageForTag("ko-KR"))
        assertEquals(AppLanguage.SIMPLIFIED_CHINESE, appLanguageForTag("zh-Hans"))
        assertEquals(AppLanguage.TRADITIONAL_CHINESE, appLanguageForTag("zh-Hant"))
        assertEquals(AppLanguage.ENGLISH, appLanguageForTag("en-US"))
        assertEquals(AppLanguage.SYSTEM, appLanguageForTag(""))
        assertEquals(AppLanguage.SYSTEM, appLanguageForTag(null))

        for (source in UpdateSource.entries) {
            val saved = json.encodeToString(WorkbenchPreferences(updateSource = source))
            assertEquals(source, decodeWorkbenchPreferences(saved).updateSource)
        }
    }
}
