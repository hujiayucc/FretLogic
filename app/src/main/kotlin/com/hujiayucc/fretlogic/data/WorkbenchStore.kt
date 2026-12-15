package com.hujiayucc.fretlogic.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.hujiayucc.fretlogic.core.audio.model.AudioOutputMode
import com.hujiayucc.fretlogic.core.audio.model.AudioQualityMode
import com.hujiayucc.fretlogic.core.audio.model.AudioBitDepth
import com.hujiayucc.fretlogic.core.audio.model.DsdMode
import com.hujiayucc.fretlogic.core.audio.model.SoundBankPreset
import com.hujiayucc.fretlogic.core.theory.codec.BackupValidationError
import com.hujiayucc.fretlogic.core.theory.codec.BackupValidationException
import com.hujiayucc.fretlogic.core.theory.codec.FretLogicBackupCodec
import com.hujiayucc.fretlogic.core.theory.codec.JsonProgressionCodec
import com.hujiayucc.fretlogic.core.theory.model.FretLogicBackupPayload
import com.hujiayucc.fretlogic.core.theory.model.PerformanceMode
import com.hujiayucc.fretlogic.core.theory.model.RhythmPatternId
import com.hujiayucc.fretlogic.core.theory.model.VoiceLeadingProfile
import com.hujiayucc.fretlogic.ui.theme.AppThemeStyle
import com.hujiayucc.fretlogic.ui.theme.DarkModePreference
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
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
    val audioBitDepth: AudioBitDepth = AudioBitDepth.AUTO,
    val audioOutput: AudioOutputMode = AudioOutputMode.SYSTEM,
    val backgroundMusic: Boolean = false,
    val dsdMode: DsdMode = DsdMode.NATIVE,
    val glassMotion: Boolean = true,
    val hapticFeedback: Boolean = true,
    val dismissedHints: Set<String> = emptySet(),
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

internal enum class StorageHealth { OK, DAMAGED, INCOMPATIBLE, UNAVAILABLE }
internal enum class StoragePart { SETTINGS, LIBRARY }

internal data class StoredWorkbench(
    val preferences: WorkbenchPreferences = WorkbenchPreferences(),
    val library: FretLogicBackupPayload = FretLogicBackupPayload(exportedAtEpochMs = 0),
    val settingsHealth: StorageHealth = StorageHealth.OK,
    val libraryHealth: StorageHealth = StorageHealth.OK
) {
    val corrupted get() = settingsHealth != StorageHealth.OK || libraryHealth != StorageHealth.OK
    fun health(part: StoragePart) = if (part == StoragePart.LIBRARY) libraryHealth else settingsHealth
}

internal fun decodeWorkbenchPreferences(raw: String): WorkbenchPreferences {
    val json = JsonProgressionCodec.json
    val data = json.parseToJsonElement(raw).jsonObject
    data["schemaVersion"]?.let { version ->
        if (version.toString() != "1") throw BackupValidationException(BackupValidationError.UNSUPPORTED_SCHEMA)
    }
    val legacyEnabled = (data["useAiScoreConversion"] as? JsonPrimitive)?.booleanOrNull
    val migrated = if ("scoreImportMode" !in data && legacyEnabled == true) {
        JsonObject(data + ("scoreImportMode" to JsonPrimitive(ScoreImportMode.TRANSCRIBE.name)))
    } else data
    return json.decodeFromJsonElement<WorkbenchPreferences>(migrated).also {
        require(it.capo in 0..11 && it.bpm in 40..240)
    }
}

internal fun decodeStoredWorkbench(rawSettings: String?, rawLibrary: String?): StoredWorkbench {
    val preferences = rawSettings?.let { runCatching { decodeWorkbenchPreferences(it) } }
    val library = rawLibrary?.let { FretLogicBackupCodec.decode(it) }
    fun health(error: Throwable?) = when {
        error == null -> StorageHealth.OK
        error is BackupValidationException && error.errorCode == BackupValidationError.UNSUPPORTED_SCHEMA ->
            StorageHealth.INCOMPATIBLE
        else -> StorageHealth.DAMAGED
    }
    return StoredWorkbench(
        preferences?.getOrNull() ?: WorkbenchPreferences(),
        library?.getOrNull() ?: FretLogicBackupPayload(exportedAtEpochMs = 0),
        health(preferences?.exceptionOrNull()), health(library?.exceptionOrNull())
    )
}

private val Context.workbenchDataStore by preferencesDataStore("workbench")

internal class WorkbenchStore(
    private val store: DataStore<Preferences>,
    private val archive: suspend (StoragePart, String) -> Unit
) {
    constructor(context: Context) : this(context.workbenchDataStore, { part, raw ->
        withContext(Dispatchers.IO) {
            val dir = File(context.noBackupFilesDir, "workbench-recovery")
            if (!dir.isDirectory && !dir.mkdirs()) throw IOException()
            val atomic = android.util.AtomicFile(File(dir, part.name.lowercase() + "-"
                + System.currentTimeMillis() + "-" + java.util.UUID.randomUUID() + ".json"))
            val stream = atomic.startWrite()
            try {
                stream.write(raw.toByteArray(Charsets.UTF_8))
                atomic.finishWrite(stream)
            } catch (failure: Throwable) {
                atomic.failWrite(stream)
                throw failure
            }
            if (!atomic.readFully().contentEquals(raw.toByteArray())) throw IOException()
        }
    })

    private val settingsKey = stringPreferencesKey("settings")
    private val libraryKey = stringPreferencesKey("library")
    private val json = JsonProgressionCodec.json
    val state = store.data.map { values ->
        decodeStoredWorkbench(values[settingsKey], values[libraryKey])
    }.catch { error ->
        if (error is IOException || error is SerializationException || error is IllegalArgumentException) {
            emit(StoredWorkbench(settingsHealth = StorageHealth.UNAVAILABLE, libraryHealth = StorageHealth.UNAVAILABLE))
        } else throw error
    }

    private fun key(part: StoragePart) = if (part == StoragePart.SETTINGS) settingsKey else libraryKey

    suspend fun raw(part: StoragePart): String = store.data.first()[key(part)] ?: throw IOException()

    // Restrict recovery to the failed field. The archive is durable before the transaction commits.
    suspend fun recover(part: StoragePart, replacement: FretLogicBackupPayload?) {
        val encoded = withContext(Dispatchers.Default) {
            when (part) {
                StoragePart.LIBRARY -> FretLogicBackupCodec.encode(replacement ?: FretLogicBackupPayload(exportedAtEpochMs = 0))
                StoragePart.SETTINGS -> json.encodeToString(WorkbenchPreferences())
            }
        }
        store.edit { values ->
            val snapshot = decodeStoredWorkbench(values[settingsKey], values[libraryKey])
            if (snapshot.health(part) == StorageHealth.OK) throw IOException("Data already recovered")
            val key = key(part)
            archive(part, values[key] ?: throw IOException())
            values[key] = encoded
        }
    }

    suspend fun updatePreferences(change: (WorkbenchPreferences) -> WorkbenchPreferences): WorkbenchPreferences {
        lateinit var updated: WorkbenchPreferences
        store.edit { values ->
            val snapshot = decodeStoredWorkbench(values[settingsKey], null)
            if (snapshot.settingsHealth != StorageHealth.OK) throw IOException("Settings are read-only")
            val current = snapshot.preferences
            updated = change(current)
            values[settingsKey] = json.encodeToString(updated)
        }
        return updated
    }

    suspend fun updateLibrary(change: (FretLogicBackupPayload) -> FretLogicBackupPayload): FretLogicBackupPayload {
        lateinit var updated: FretLogicBackupPayload
        store.edit { values ->
            val snapshot = withContext(Dispatchers.Default) { decodeStoredWorkbench(null, values[libraryKey]) }
            if (snapshot.libraryHealth != StorageHealth.OK) throw IOException("Library is read-only")
            updated = change(snapshot.library)
            values[libraryKey] = withContext(Dispatchers.Default) { FretLogicBackupCodec.encode(updated) }
        }
        return updated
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
