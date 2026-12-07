package com.hujiayucc.fretlogic.application

import android.app.Application
import android.content.Context
import androidx.core.content.edit
import com.hujiayucc.fretlogic.R
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.hujiayucc.fretlogic.core.audio.engine.AndroidGuitarAudioEngine
import com.hujiayucc.fretlogic.core.theory.codec.FretLogicBackupCodec
import com.hujiayucc.fretlogic.core.theory.engine.ChordParser
import com.hujiayucc.fretlogic.core.theory.model.*
import com.hujiayucc.fretlogic.core.theory.codec.TablatureScore
import com.hujiayucc.fretlogic.core.theory.registry.ChordQualityRegistry
import com.hujiayucc.fretlogic.core.theory.registry.ScaleModeRegistry
import com.hujiayucc.fretlogic.core.theory.registry.TuningCatalog
import com.hujiayucc.fretlogic.data.WorkbenchPreferences
import com.hujiayucc.fretlogic.data.AppLanguage
import com.hujiayucc.fretlogic.data.BottomNavigationAppearance
import com.hujiayucc.fretlogic.data.BottomNavigationStyle
import com.hujiayucc.fretlogic.data.WorkbenchStore
import com.hujiayucc.fretlogic.data.currentPrivacyNoticeVersion
import com.hujiayucc.fretlogic.data.mergeLibraries
import com.hujiayucc.fretlogic.debug.DebugLaunchConfig
import com.hujiayucc.fretlogic.workbench.WorkbenchSession
import com.hujiayucc.fretlogic.ui.theme.AppThemeStyle
import com.hujiayucc.fretlogic.ui.theme.DarkModePreference
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.IOException

/**
 * Process-level dependency container holding long-lived singletons
 * so audio playback and editing states survive locale-triggered Activity recreation.
 */
class AppContainer(val application: Application) {
    val audio by lazy { AndroidGuitarAudioEngine(application) }
    internal var appliedDebugConfig: DebugLaunchConfig? = null
    internal val scoreApiStore = com.hujiayucc.fretlogic.core.score.ScoreApiConfigStore(application)
    internal val scoreConverter = com.hujiayucc.fretlogic.core.score.ScoreConverter(scoreApiStore::read)
    private val store = WorkbenchStore(application)
    private val startupThemePrefs = application.getSharedPreferences("workbench_startup_theme", Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val preferencesWrites = Mutex()
    private val libraryWrites = Mutex()
    var preferences by mutableStateOf(loadStartupPreferences())
        private set
    var library by mutableStateOf(FretLogicBackupPayload(exportedAtEpochMs = 0))
        private set
    var ready by mutableStateOf(false)
        private set
    var storageError by mutableStateOf(false)
    internal val session = WorkbenchSession()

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
    }

    init {
        scope.launch {
            try {
                val stored = store.state.first()
                preferences = stored.preferences
                saveStartupThemeSnapshot(stored.preferences)
                installLibrary(stored.library)
                if (stored.corrupted) storageError = true
            } catch (_: IllegalArgumentException) {
                storageError = true
            } catch (_: Exception) {
                storageError = true
            } finally {
                ready = true
            }
        }
    }

    fun updatePreferences(change: (WorkbenchPreferences) -> WorkbenchPreferences) {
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
        libraryWrites.withLock { installLibrary(store.updateLibrary(change)) }
    }

    suspend fun importBackup(data: FretLogicBackupPayload, overwrite: Boolean) {
        updateLibrary { current -> if (overwrite) data else mergeLibraries(current, data) }
        if (TuningCatalog.findById(preferences.tuningId) == null) updatePreferences { it.copy(tuningId = "standard") }
    }

    fun exportBackup(): String = FretLogicBackupCodec.encode(library.copy(exportedAtEpochMs = System.currentTimeMillis()))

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
