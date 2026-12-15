package com.hujiayucc.fretlogic.application

import android.app.Application
import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import com.hujiayucc.fretlogic.core.audio.engine.AndroidGuitarAudioEngine
import com.hujiayucc.fretlogic.core.theory.codec.FretLogicBackupCodec
import com.hujiayucc.fretlogic.core.theory.engine.ChordParser
import com.hujiayucc.fretlogic.core.theory.model.*
import com.hujiayucc.fretlogic.core.theory.registry.ChordQualityRegistry
import com.hujiayucc.fretlogic.core.theory.registry.ScaleModeRegistry
import com.hujiayucc.fretlogic.core.theory.registry.TuningCatalog
import com.hujiayucc.fretlogic.data.AppLanguage
import com.hujiayucc.fretlogic.data.BottomNavigationAppearance
import com.hujiayucc.fretlogic.data.BottomNavigationStyle
import com.hujiayucc.fretlogic.data.StorageHealth
import com.hujiayucc.fretlogic.data.StoragePart
import com.hujiayucc.fretlogic.data.WorkbenchPreferences
import com.hujiayucc.fretlogic.data.WorkbenchStore
import com.hujiayucc.fretlogic.data.currentPrivacyNoticeVersion
import com.hujiayucc.fretlogic.data.mergeLibraries
import com.hujiayucc.fretlogic.debug.DebugLaunchConfig
import com.hujiayucc.fretlogic.ui.theme.AppThemeStyle
import com.hujiayucc.fretlogic.ui.theme.DarkModePreference
import com.hujiayucc.fretlogic.workbench.WorkbenchSession
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Process-level dependency container holding long-lived singletons
 * so audio playback and editing states survive locale-triggered Activity recreation.
 */
class AppContainer(val application: Application) {
    val audio by lazy { AndroidGuitarAudioEngine(application) }
    internal var appliedDebugConfig: DebugLaunchConfig? = null
    internal val scoreApiStore = com.hujiayucc.fretlogic.core.score.ScoreApiConfigStore(application)
    internal val scoreCheckpointStore = com.hujiayucc.fretlogic.core.score.EncryptedScoreCheckpointStore(application)
    internal val scoreConverter = com.hujiayucc.fretlogic.core.score.ScoreConverter(
        scoreApiStore::read,
        checkpointStore = scoreCheckpointStore
    )
    private val store = WorkbenchStore(application)
    private val startupThemePrefs = application.getSharedPreferences("workbench_startup_theme", Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val launcherTheme = MutableStateFlow<AppThemeStyle?>(null)
    private val preferencesWrites = Mutex()
    private val libraryWrites = Mutex()
    var preferences by mutableStateOf(loadStartupPreferences())
        private set
    var library by mutableStateOf(FretLogicBackupPayload(exportedAtEpochMs = 0))
        private set
    var ready by mutableStateOf(false)
        private set
    var storageError by mutableStateOf(false)
    internal var libraryHealth by mutableStateOf(StorageHealth.UNAVAILABLE)
        private set
    internal var settingsHealth by mutableStateOf(StorageHealth.UNAVAILABLE)
        private set
    internal val canWriteLibrary get() = ready && libraryHealth == StorageHealth.OK
    internal val session = WorkbenchSession()
    internal val autosave = com.hujiayucc.fretlogic.workbench.ScoreAutosaveStore(
        application, session.scores, scope
    ) { preferences }

    private fun loadStartupPreferences(): WorkbenchPreferences {
        val default = WorkbenchPreferences()
        val languageName = startupThemePrefs.getString("language", null)
        val themeName = startupThemePrefs.getString("theme", null)
        val darkModeName = startupThemePrefs.getString("darkMode", null)
        val performanceName = startupThemePrefs.getString("performance", null)
        val completedIntro = startupThemePrefs.getBoolean("completedIntroduction", default.completedIntroduction)
        return default.copy(
            language = AppLanguage.entries.firstOrNull { it.name == languageName } ?: default.language,
            theme = AppThemeStyle.entries.firstOrNull { it.name == themeName } ?: default.theme,
            darkMode = DarkModePreference.entries.firstOrNull { it.name == darkModeName } ?: default.darkMode,
            performance = PerformanceMode.entries.firstOrNull { it.name == performanceName } ?: default.performance,
            completedIntroduction = completedIntro
        )
    }

    private fun saveStartupThemeSnapshot(prefs: WorkbenchPreferences) {
        startupThemePrefs.edit {
            putString("language", prefs.language.name)
            putString("theme", prefs.theme.name)
            putString("darkMode", prefs.darkMode.name)
            putString("performance", prefs.performance.name)
            putBoolean("completedIntroduction", prefs.completedIntroduction)
        }
        launcherTheme.value = prefs.theme
    }

    init {
        // Serialize package-manager writes off the UI thread and coalesce rapid theme selections.
        scope.launch(Dispatchers.IO) {
            launcherTheme.filterNotNull().collect { syncLauncherIcon(application, it) }
        }
        scope.launch { reloadStorage() }
    }

    private suspend fun readStorage() {
        val stored = kotlinx.coroutines.withContext(Dispatchers.IO) { store.state.first() }
        libraryHealth = stored.libraryHealth
        settingsHealth = stored.settingsHealth
        if (settingsHealth == StorageHealth.OK) {
            preferences = stored.preferences
            saveStartupThemeSnapshot(stored.preferences)
        }
        if (libraryHealth == StorageHealth.OK) {
            installLibrary(stored.library)
            if (TuningCatalog.findById(preferences.tuningId) == null && settingsHealth == StorageHealth.OK) {
                preferences = store.updatePreferences { it.copy(tuningId = "standard") }
            }
        }
        storageError = stored.corrupted
    }

    internal suspend fun reloadStorage() = preferencesWrites.withLock {
        libraryWrites.withLock {
            try {
                readStorage()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                libraryHealth = StorageHealth.UNAVAILABLE
                settingsHealth = StorageHealth.UNAVAILABLE
                storageError = true
            } finally {
                ready = true
            }
        }
    }

    internal suspend fun rawStorage(part: StoragePart) = store.raw(part)

    internal suspend fun recover(part: StoragePart, replacement: FretLogicBackupPayload? = null) {
        preferencesWrites.withLock {
            libraryWrites.withLock {
                store.recover(part, replacement)
                readStorage()
            }
        }
    }

    fun updatePreferences(change: (WorkbenchPreferences) -> WorkbenchPreferences) {
        if (!ready || settingsHealth != StorageHealth.OK) return
        val before = preferences
        val after = change(before)
        preferences = after
        scope.launch {
            preferencesWrites.withLock {
                try {
                    val persisted = store.updatePreferences(change)
                    saveStartupThemeSnapshot(persisted)
                } catch (_: IOException) {
                    if (preferences == after) preferences = before
                    storageError = true
                } catch (_: IllegalArgumentException) {
                    if (preferences == after) preferences = before
                    storageError = true
                }
            }
        }
    }

    internal fun applyPreviewPreferences(change: (WorkbenchPreferences) -> WorkbenchPreferences) {
        preferences = change(preferences)
    }

    internal suspend fun completeIntroduction(
        language: AppLanguage,
        theme: AppThemeStyle,
        darkMode: DarkModePreference,
        navigationStyle: BottomNavigationStyle,
        navigationAppearance: BottomNavigationAppearance
    ) {
        val change: (WorkbenchPreferences) -> WorkbenchPreferences = {
            it.copy(
                language = language,
                theme = theme,
                darkMode = darkMode,
                bottomNavigationStyle = navigationStyle,
                bottomNavigationAppearance = navigationAppearance,
                acceptedPrivacyVersion = currentPrivacyNoticeVersion,
                completedIntroduction = true
            )
        }
        preferencesWrites.withLock {
            val persisted = store.updatePreferences(change)
            preferences = persisted
            saveStartupThemeSnapshot(persisted)
        }
    }

    suspend fun updateLibrary(change: (FretLogicBackupPayload) -> FretLogicBackupPayload) {
        libraryWrites.withLock {
            if (!canWriteLibrary) throw IOException()
            installLibrary(store.updateLibrary(change))
        }
    }

    suspend fun importBackup(data: FretLogicBackupPayload, overwrite: Boolean) {
        updateLibrary { current -> if (overwrite) data else mergeLibraries(current, data) }
        if (TuningCatalog.findById(preferences.tuningId) == null) updatePreferences { it.copy(tuningId = "standard") }
    }

    fun exportBackup(): String {
        if (!canWriteLibrary) throw IOException()
        return FretLogicBackupCodec.encode(library.copy(exportedAtEpochMs = System.currentTimeMillis()))
    }

    private fun installLibrary(data: FretLogicBackupPayload) {
        ChordQualityRegistry.clearCustom()
        TuningCatalog.clearCustom()
        ScaleModeRegistry.clearCustomScales()
        data.customChordQualities.forEach(ChordQualityRegistry::registerCustom)
        data.customTunings.forEach(TuningCatalog::registerCustom)
        data.customScales.forEach(ScaleModeRegistry::registerCustomScale)
        if (session.chord.quality.isCustom) {
            val current = data.customChordQualities.firstOrNull { it.id == session.chord.quality.id }
            val restored = if (current != null) session.chord.copy(quality = current) else ChordParser.parse("C")!!
            if (restored != session.chord) session.showChord(restored)
        }
        library = data
    }
}
