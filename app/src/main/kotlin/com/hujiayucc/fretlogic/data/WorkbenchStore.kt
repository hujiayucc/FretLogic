package com.hujiayucc.fretlogic.data

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.hujiayucc.fretlogic.core.audio.model.AudioQualityMode
import com.hujiayucc.fretlogic.core.audio.model.SoundBankPreset
import com.hujiayucc.fretlogic.core.theory.codec.FretLogicBackupCodec
import com.hujiayucc.fretlogic.core.theory.codec.JsonProgressionCodec
import com.hujiayucc.fretlogic.core.theory.model.FretLogicBackupPayload
import com.hujiayucc.fretlogic.core.theory.model.PerformanceMode
import com.hujiayucc.fretlogic.core.theory.model.RhythmPatternId
import com.hujiayucc.fretlogic.core.theory.model.VoiceLeadingProfile
import com.hujiayucc.fretlogic.ui.theme.AppThemeStyle
import com.hujiayucc.fretlogic.ui.theme.DarkModePreference
import java.io.IOException
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.jsonObject

enum class AppLanguage(val tag: String) {
    SYSTEM(""), ENGLISH("en"), SIMPLIFIED_CHINESE("zh-Hans"), TRADITIONAL_CHINESE("zh-Hant"), JAPANESE("ja"), SPANISH("es"), KOREAN("ko")
}

@Serializable
enum class BottomNavigationStyle { FIXED, FLOATING, COMPACT }

@Serializable
enum class BottomNavigationAppearance { DEFAULT, LIQUID_GLASS, FLAT, OUTLINE, GAUSSIAN_BLUR }

@Serializable
enum class ScoreImportMode { LOCAL, TRANSCRIBE, REPAIR }

@Serializable
data class WorkbenchPreferences(
    val language: AppLanguage = AppLanguage.SYSTEM,
    val theme: AppThemeStyle = AppThemeStyle.LIQUID_GLASS,
    val darkMode: DarkModePreference = DarkModePreference.FOLLOW_SYSTEM,
    val performance: PerformanceMode = PerformanceMode.AUTO,
    val audioQuality: AudioQualityMode = AudioQualityMode.AUTO,
    val glassMotion: Boolean = true,
    val leftHanded: Boolean = false,
    val tuningId: String = "standard",
    val capo: Int = 0,
    val soundBank: SoundBankPreset = SoundBankPreset.ACOUSTIC_STEEL,
    val bpm: Int = 96,
    val metronome: Boolean = false,
    val countIn: Boolean = false,
    val voiceLeading: VoiceLeadingProfile = VoiceLeadingProfile.GUITAR_ERGONOMICS,
    val rhythm: RhythmPatternId = RhythmPatternId.FOLK_STRUM,
    val loop: Boolean = false,
    val completedIntroduction: Boolean = false,
    val scoreImportMode: ScoreImportMode = ScoreImportMode.LOCAL,
    val acceptedPrivacyVersion: Int = 1,
    val bottomNavigationStyle: BottomNavigationStyle = BottomNavigationStyle.FIXED,
    val bottomNavigationAppearance: BottomNavigationAppearance = BottomNavigationAppearance.DEFAULT,
    val updateSource: UpdateSource = UpdateSource.WEBSITE
)

internal data class StoredWorkbench(
    val preferences: WorkbenchPreferences = WorkbenchPreferences(),
    val library: FretLogicBackupPayload = FretLogicBackupPayload(exportedAtEpochMs = 0),
    val corrupted: Boolean = false
)

internal fun decodeWorkbenchPreferences(raw: String): WorkbenchPreferences {
    val json = JsonProgressionCodec.json
    val data = json.parseToJsonElement(raw).jsonObject
    val legacyEnabled = (data["useAiScoreConversion"] as? JsonPrimitive)?.booleanOrNull
    val migrated = if ("scoreImportMode" !in data && legacyEnabled == true) {
        JsonObject(data + ("scoreImportMode" to JsonPrimitive(ScoreImportMode.TRANSCRIBE.name)))
    } else data
    return json.decodeFromJsonElement(migrated)
}

internal fun decodeStoredWorkbench(rawSettings: String?, rawLibrary: String?): StoredWorkbench {
    var corrupted = false
    val preferences = rawSettings?.let { raw ->
        try {
            decodeWorkbenchPreferences(raw)
        } catch (_: SerializationException) {
            corrupted = true
            WorkbenchPreferences()
        } catch (_: IllegalArgumentException) {
            corrupted = true
            WorkbenchPreferences()
        }
    } ?: WorkbenchPreferences()
    val library = rawLibrary?.let { raw ->
        FretLogicBackupCodec.decode(raw).getOrElse {
            corrupted = true
            FretLogicBackupPayload(exportedAtEpochMs = 0)
        }
    } ?: FretLogicBackupPayload(exportedAtEpochMs = 0)
    return StoredWorkbench(preferences, library, corrupted)
}

private val Context.workbenchDataStore by preferencesDataStore("workbench")

internal class WorkbenchStore(context: Context) {
    private val store = context.workbenchDataStore
    private val settingsKey = stringPreferencesKey("settings")
    private val libraryKey = stringPreferencesKey("library")
    private val json = JsonProgressionCodec.json
    val state = store.data.map { values ->
        decodeStoredWorkbench(values[settingsKey], values[libraryKey])
    }.catch { error ->
        if (error is IOException || error is SerializationException || error is IllegalArgumentException) {
            emit(StoredWorkbench(corrupted = true))
        } else throw error
    }

    suspend fun updatePreferences(change: (WorkbenchPreferences) -> WorkbenchPreferences): WorkbenchPreferences {
        lateinit var updated: WorkbenchPreferences
        store.edit { values ->
            val current = decodeStoredWorkbench(values[settingsKey], null).preferences
            updated = change(current)
            values[settingsKey] = json.encodeToString(updated)
        }
        return updated
    }

    suspend fun updateLibrary(change: (FretLogicBackupPayload) -> FretLogicBackupPayload): FretLogicBackupPayload {
        val updated = store.edit { values ->
            val current = decodeStoredWorkbench(null, values[libraryKey]).library
            values[libraryKey] = FretLogicBackupCodec.encode(change(current))
        }
        return FretLogicBackupCodec.decode(checkNotNull(updated[libraryKey])).getOrThrow()
    }
}

internal fun mergeLibraries(current: FretLogicBackupPayload, incoming: FretLogicBackupPayload): FretLogicBackupPayload =
    current.copy(
        favoriteChords = (current.favoriteChords + incoming.favoriteChords).distinct(),
        customTunings = (current.customTunings + incoming.customTunings).associateBy { it.id }.values.toList(),
        customChordQualities = (current.customChordQualities + incoming.customChordQualities).associateBy { it.id }.values.toList(),
        customScales = (current.customScales + incoming.customScales).associateBy { it.id }.values.toList(),
        customProgressions = (current.customProgressions + incoming.customProgressions).associateBy { it.id }.values.toList()
    )
