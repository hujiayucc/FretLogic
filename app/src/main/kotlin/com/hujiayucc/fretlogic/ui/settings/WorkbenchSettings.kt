package com.hujiayucc.fretlogic.ui.settings

import com.hujiayucc.fretlogic.ui.shared.*
import com.hujiayucc.fretlogic.ui.onboarding.IntroductionReference
import com.hujiayucc.fretlogic.ui.navigation.*

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.hujiayucc.fretlogic.application.AppContainer
import com.hujiayucc.fretlogic.BuildConfig
import com.hujiayucc.fretlogic.R
import com.hujiayucc.fretlogic.core.audio.model.AudioQualityMode
import com.hujiayucc.fretlogic.core.audio.model.SoundBankPreset
import com.hujiayucc.fretlogic.core.theory.codec.FretLogicBackupCodec
import com.hujiayucc.fretlogic.core.theory.model.*
import com.hujiayucc.fretlogic.core.theory.registry.ChordQualityRegistry
import com.hujiayucc.fretlogic.core.theory.util.PitchSpelling
import com.hujiayucc.fretlogic.data.AppLanguage
import com.hujiayucc.fretlogic.data.BottomNavigationAppearance
import com.hujiayucc.fretlogic.data.BottomNavigationStyle
import com.hujiayucc.fretlogic.data.UpdateSource
import com.hujiayucc.fretlogic.ui.theme.*
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SettingsSheet(container: AppContainer, tuning: Tuning, applyLanguage: (String) -> Unit,
    customTuning: () -> Unit, backup: () -> Unit, manageLibrary: () -> Unit,
    openReference: (IntroductionReference) -> Unit, dismiss: () -> Unit) {
    val prefs = container.preferences
    var aiSettings by rememberSaveable { mutableStateOf(false) }
    var checkUpdates by rememberSaveable { mutableStateOf(false) }
    if (aiSettings) ScoreApiSettingsDialog(container) { aiSettings = false }
    if (checkUpdates) AppUpdateDialog(container) { checkUpdates = false }
    val language = currentAppLanguage(prefs.language)
    ModalBottomSheet(onDismissRequest = dismiss) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)
            .navigationBarsPadding(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(stringResource(R.string.label_settings), style = MaterialTheme.typography.titleLarge)
            LanguageSetting(language) { chosen ->
                applyLanguage(chosen.tag)
                container.updatePreferences { p -> p.copy(language = chosen) }
            }
            AppearanceSettings(prefs.theme, prefs.darkMode, { theme -> container.updatePreferences { it.copy(theme = theme) } },
                { mode -> container.updatePreferences { it.copy(darkMode = mode) } })
            NavigationSettings(
                prefs.bottomNavigationStyle,
                prefs.bottomNavigationAppearance,
                { style -> container.updatePreferences { it.copy(bottomNavigationStyle = style) } },
                { appearance -> container.updatePreferences { it.copy(bottomNavigationAppearance = appearance) } }
            )
            HorizontalDivider()
            val performance = listOf(R.string.label_auto, R.string.label_high_quality, R.string.label_power_saver).map { stringResource(it) }
            SettingMenu(R.string.label_performance_mode, performance, prefs.performance.ordinal) {
                container.updatePreferences { p -> p.copy(performance = PerformanceMode.entries[it]) }
            }
            SettingSwitch(R.string.label_glass_motion, prefs.glassMotion) { value -> container.updatePreferences { it.copy(glassMotion = value) } }
            SettingSwitch(R.string.label_left_handed, prefs.leftHanded) { value -> container.updatePreferences { it.copy(leftHanded = value) } }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.label_tuning), Modifier.weight(1f))
                TuningMenu(container, tuning) {
                    if (it == null) { dismiss(); customTuning() }
                    else {
                        container.audio.stop()
                        container.session.selectedVoicingFrets = null
                        container.updatePreferences { p -> p.copy(tuningId = it.id) }
                    }
                }
            }
            val qualityModes = AudioQualityMode.entries
            val qualityNames = qualityModes.map { mode ->
                when (mode) {
                    AudioQualityMode.AUTO -> stringResource(R.string.label_auto)
                    AudioQualityMode.ULTRA_96K_12V -> "96 kHz"
                    AudioQualityMode.HIGH_44K_12V -> "44.1 kHz"
                    AudioQualityMode.LOW_POWER_22K_6V -> "22.05 kHz"
                }
            }
            SettingMenu(R.string.label_audio_quality, qualityNames, qualityModes.indexOf(prefs.audioQuality)) { index ->
                container.updatePreferences { it.copy(audioQuality = qualityModes[index]) }
            }
            val instruments = SoundBankPreset.entries
            val names = instruments.map { instrument ->
                stringResource(when (instrument) {
                    SoundBankPreset.ACOUSTIC_STEEL -> R.string.sound_steel
                    SoundBankPreset.NYLON_CLASSICAL -> R.string.sound_nylon
                    SoundBankPreset.ELECTRIC_CLEAN -> R.string.sound_electric
                    SoundBankPreset.ELECTRIC_OVERDRIVE -> R.string.sound_distorted_electric
                    SoundBankPreset.FINGERSTYLE_BASS -> R.string.sound_bass
                })
            }
            SettingMenu(R.string.label_instrument, names, instruments.indexOf(prefs.soundBank)) { index ->
                container.updatePreferences { it.copy(soundBank = instruments[index]) }
            }
            SettingSwitch(R.string.label_metronome, prefs.metronome) { value -> container.updatePreferences { it.copy(metronome = value) } }
            SettingSwitch(R.string.label_prebeat, prefs.countIn) { value -> container.updatePreferences { it.copy(countIn = value) } }
            TextButton({ aiSettings = true }) { Text(stringResource(R.string.ai_settings)) }
            TextButton({ dismiss(); manageLibrary() }) { Text(stringResource(R.string.label_manage_library)) }
            TextButton({ dismiss(); backup() }) { Text(stringResource(R.string.label_backup)) }
            Text(stringResource(R.string.label_legend), style = MaterialTheme.typography.titleSmall)
            val legend = listOf(R.string.tone_root, R.string.tone_third, R.string.tone_fifth, R.string.tone_seventh, R.string.tone_tension)
            val tokens = LocalFretLogicTheme.current
            ChipRow {
                legend.forEachIndexed { index, name ->
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(if (index == 0) "◎" else if (index == 4) "◇" else "●", color = tokens.tone(ChordToneRole.entries[index]))
                        Text(stringResource(name), style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
            HorizontalDivider()
            SettingMenu(R.string.label_update_source, updateSourceOptions(), prefs.updateSource.ordinal) { index ->
                container.updatePreferences { p -> p.copy(updateSource = UpdateSource.entries[index]) }
            }
            TextButton({ checkUpdates = true }) {
                Text(stringResource(R.string.label_check_updates_version, BuildConfig.VERSION_NAME))
            }
            HorizontalDivider()
            val uriHandler = LocalUriHandler.current
            IntroductionReference.entries.forEach { reference ->
                TextButton({ dismiss(); openReference(reference) }) { Text(stringResource(reference.title)) }
            }
            TextButton({
                try { uriHandler.openUri("https://github.com/hujiayucc/FretLogic") } catch (_: Exception) {}
            }) { Text(stringResource(R.string.label_github_repo)) }
            Spacer(Modifier.height(12.dp))
        }
    }
}

internal fun appLanguageForTag(tag: String?): AppLanguage {
    val normalized = tag?.trim().orEmpty()
    if (normalized.isEmpty()) return AppLanguage.SYSTEM
    return AppLanguage.entries.firstOrNull { it.tag.isNotEmpty() && it.tag.equals(normalized, ignoreCase = true) }
        ?: when {
            normalized.startsWith("ja", ignoreCase = true) -> AppLanguage.JAPANESE
            normalized.startsWith("es", ignoreCase = true) -> AppLanguage.SPANISH
            normalized.startsWith("ko", ignoreCase = true) -> AppLanguage.KOREAN
            normalized.startsWith("zh-Hans", ignoreCase = true) ||
                normalized.startsWith("zh-CN", ignoreCase = true) ||
                normalized.startsWith("zh-SG", ignoreCase = true) -> AppLanguage.SIMPLIFIED_CHINESE
            normalized.startsWith("zh-Hant", ignoreCase = true) ||
                normalized.startsWith("zh-TW", ignoreCase = true) ||
                normalized.startsWith("zh-HK", ignoreCase = true) ||
                normalized.startsWith("zh-MO", ignoreCase = true) -> AppLanguage.TRADITIONAL_CHINESE
            normalized.startsWith("en", ignoreCase = true) -> AppLanguage.ENGLISH
            else -> AppLanguage.SYSTEM
        }
}

@Composable
internal fun currentAppLanguage(fallback: AppLanguage): AppLanguage {
    val context = LocalContext.current
    val tag = if (android.os.Build.VERSION.SDK_INT >= 33) {
        context.getSystemService(android.app.LocaleManager::class.java)?.applicationLocales?.get(0)?.toLanguageTag()
    } else fallback.tag
    return appLanguageForTag(tag)
}

@Composable
internal fun AppearanceSettings(
    theme: AppThemeStyle,
    darkMode: DarkModePreference,
    themeChanged: (AppThemeStyle) -> Unit,
    darkModeChanged: (DarkModePreference) -> Unit
) {
    val modes = listOf(R.string.label_system, R.string.label_dark, R.string.label_light).map { stringResource(it) }
    SettingMenu(R.string.label_appearance, modes, darkMode.ordinal) { darkModeChanged(DarkModePreference.entries[it]) }
    val themes = listOf(
        AppThemeStyle.LIQUID_GLASS to R.string.theme_glass,
        AppThemeStyle.CLASSIC_STUDIO to R.string.theme_classic,
        AppThemeStyle.CYBER_NEON to R.string.theme_neon,
        AppThemeStyle.INDUSTRIAL_MONO to R.string.theme_industrial,
        AppThemeStyle.DYNAMIC_MONET to R.string.theme_dynamic
    )
    val names = themes.map { (_, label) -> stringResource(label) }
    val selectedIndex = themes.indexOfFirst { (style, _) -> style == theme }
    SettingMenu(R.string.label_theme, names, selectedIndex) { themeChanged(themes[it].first) }
}

@Composable
internal fun NavigationSettings(
    style: BottomNavigationStyle,
    appearance: BottomNavigationAppearance,
    styleChanged: (BottomNavigationStyle) -> Unit,
    appearanceChanged: (BottomNavigationAppearance) -> Unit
) {
    val styles = BottomNavigationStyle.entries.map {
        stringResource(when (it) {
            BottomNavigationStyle.FIXED -> R.string.navigation_fixed
            BottomNavigationStyle.FLOATING -> R.string.navigation_floating
            BottomNavigationStyle.COMPACT -> R.string.navigation_compact
        })
    }
    val appearances = BottomNavigationAppearance.entries.map {
        stringResource(when (it) {
            BottomNavigationAppearance.DEFAULT -> R.string.navigation_appearance_default
            BottomNavigationAppearance.LIQUID_GLASS -> R.string.navigation_appearance_glass
            BottomNavigationAppearance.FLAT -> R.string.navigation_appearance_flat
            BottomNavigationAppearance.OUTLINE -> R.string.navigation_appearance_outline
            BottomNavigationAppearance.GAUSSIAN_BLUR -> R.string.navigation_appearance_gaussian_blur
        })
    }
    SettingMenu(R.string.label_bottom_navigation, styles, style.ordinal) {
        styleChanged(BottomNavigationStyle.entries[it])
    }
    SettingMenu(R.string.label_navigation_appearance, appearances, appearance.ordinal) {
        appearanceChanged(BottomNavigationAppearance.entries[it])
    }
    NavigationPreview(style, appearance)
}

@Composable
internal fun LanguageSetting(language: AppLanguage, languageChanged: (AppLanguage) -> Unit) {
    SettingMenu(R.string.label_language, languageOptions(), language.ordinal) { languageChanged(AppLanguage.entries[it]) }
}

internal fun languageLabelRes(language: AppLanguage): Int = when (language) {
    AppLanguage.SYSTEM -> R.string.label_system
    AppLanguage.ENGLISH -> R.string.language_en
    AppLanguage.SIMPLIFIED_CHINESE -> R.string.language_hans
    AppLanguage.TRADITIONAL_CHINESE -> R.string.language_hant
    AppLanguage.JAPANESE -> R.string.language_ja
    AppLanguage.SPANISH -> R.string.language_es
    AppLanguage.KOREAN -> R.string.language_ko
}

@Composable
internal fun languageOptions(): List<String> =
    AppLanguage.entries.map { stringResource(languageLabelRes(it)) }

@Composable
private fun SettingMenu(label: Int, values: List<String>, index: Int, change: (Int) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(label), Modifier.weight(1f))
        OptionMenu(values[index], values, onSelect = change)
    }
}

@Composable
private fun SettingSwitch(label: Int, checked: Boolean, change: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(label), Modifier.weight(1f))
        Switch(checked, change)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun BackupDialog(container: AppContainer, dismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val pendingHolder = rememberRetainedState<String?> { null }
    var pendingText by pendingHolder.state
    var status by rememberSaveable { mutableStateOf<Int?>(null) }
    var busy by remember { mutableStateOf(false) }
    val pending = remember(pendingText) { pendingText?.let { FretLogicBackupCodec.decode(it).getOrNull() } }
    val clipboard = context.getSystemService(ClipboardManager::class.java)
    val title = stringResource(R.string.label_backup)
    fun closeDialog() {
        pendingHolder.release()
        dismiss()
    }
    fun perform(
        errorLabel: Int = R.string.label_storage_failed,
        successLabel: Int? = R.string.label_done,
        action: suspend () -> Unit
    ) {
        busy = true
        scope.launch {
            try {
                action()
                status = successLabel
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                status = errorLabel
            } finally { busy = false }
        }
    }
    fun preview(raw: String) {
        require(raw.length <= 2_000_000)
        FretLogicBackupCodec.decode(raw).exceptionOrNull()?.let { throw it }
        pendingText = raw
    }
    val create = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri: Uri? ->
        if (uri != null) perform {
            val raw = container.exportBackup()
            withContext(Dispatchers.IO) {
                context.contentResolver.openOutputStream(uri, "wt")?.bufferedWriter()?.use { it.write(raw) }
                    ?: throw IOException()
            }
        }
    }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) perform(R.string.label_invalid_backup, successLabel = null) {
            val raw = withContext(Dispatchers.IO) {
                context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { reader ->
                    val chars = CharArray(8192)
                    val text = StringBuilder()
                    while (true) {
                        val count = reader.read(chars)
                        if (count < 0) break
                        if (text.length + count > 2_000_000) throw IOException()
                        text.append(chars, 0, count)
                    }
                    text.toString()
                } ?: throw IOException()
            }
            preview(raw)
        }
    }
    AlertDialog(onDismissRequest = { if (!busy) closeDialog() }, title = { Text(title) }, text = {
        Column(
            Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            if (pending != null) {
                Text(stringResource(R.string.label_import_confirm, pending.favoriteChords.size, pending.customTunings.size,
                    pending.customChordQualities.size, pending.customScales.size, pending.customProgressions.size))
                TextButton({
                    perform(R.string.label_invalid_backup) { container.importBackup(pending, false); pendingText = null }
                }, enabled = !busy) { Text(stringResource(R.string.label_merge)) }
                TextButton({
                    perform(R.string.label_invalid_backup) { container.importBackup(pending, true); pendingText = null }
                }, enabled = !busy) { Text(stringResource(R.string.label_overwrite)) }
            } else {
                TextButton({ create.launch("fretlogic-backup.json") }, enabled = !busy) { Text(stringResource(R.string.label_export)) }
                TextButton({ open.launch(arrayOf("application/json", "text/plain")) }, enabled = !busy) { Text(stringResource(R.string.label_import)) }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton({ perform { clipboard.setPrimaryClip(ClipData.newPlainText(title, container.exportBackup())) } },
                        enabled = !busy) { Text(stringResource(R.string.label_copy)) }
                    TextButton({
                        perform(R.string.label_invalid_backup, successLabel = null) {
                            preview(clipboard.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty())
                        }
                    }, enabled = !busy) { Text(stringResource(R.string.label_paste)) }
                    TextButton({
                        perform {
                            val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, container.exportBackup())
                            context.startActivity(Intent.createChooser(send, title))
                        }
                    }, enabled = !busy) { Text(stringResource(R.string.label_share)) }
                }
            }
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            status?.let { Text(stringResource(it)) }
        }
    }, confirmButton = { TextButton({ if (pending != null) pendingText = null else closeDialog() }, enabled = !busy) {
        Text(stringResource(if (pending != null) R.string.label_cancel else R.string.label_close))
    } })
}

private enum class CustomLibraryKind { TUNING, CHORD_QUALITY, SCALE, PROGRESSION }

private data class CustomLibraryEntry(
    val kind: CustomLibraryKind,
    val id: String,
    val displayName: String
)

@Composable
internal fun CustomLibraryDialog(container: AppContainer, dismiss: () -> Unit) {
    val library = container.library
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var pendingDelete by remember { mutableStateOf<CustomLibraryEntry?>(null) }
    var pendingRename by remember { mutableStateOf<CustomLibraryEntry?>(null) }
    val hasAny = library.customTunings.isNotEmpty() || library.customChordQualities.isNotEmpty() ||
        library.customScales.isNotEmpty() || library.customProgressions.isNotEmpty()

    fun mutate(block: suspend () -> Unit) {
        busy = true
        failed = false
        scope.launch {
            try {
                block()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                failed = true
            } finally {
                busy = false
            }
        }
    }

    AlertDialog(
        onDismissRequest = { if (!busy) dismiss() },
        title = { Text(stringResource(R.string.label_manage_library)) },
        text = {
            Column(
                Modifier.fillMaxWidth().heightIn(max = 460.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (!hasAny) {
                    Text(stringResource(R.string.library_empty), style = MaterialTheme.typography.bodyMedium)
                }
                if (library.customTunings.isNotEmpty()) {
                    Text(stringResource(R.string.library_section_tunings), style = MaterialTheme.typography.titleSmall)
                    library.customTunings.forEach { item ->
                        val label = item.customName ?: item.id
                        CustomLibraryRow(
                            label = label,
                            enabled = !busy,
                            onRename = { pendingRename = CustomLibraryEntry(CustomLibraryKind.TUNING, item.id, label) },
                            onDelete = { pendingDelete = CustomLibraryEntry(CustomLibraryKind.TUNING, item.id, label) }
                        )
                    }
                }
                if (library.customChordQualities.isNotEmpty()) {
                    Text(stringResource(R.string.library_section_chords), style = MaterialTheme.typography.titleSmall)
                    library.customChordQualities.forEach { item ->
                        CustomLibraryRow(
                            label = item.suffix,
                            enabled = !busy,
                            onRename = { pendingRename = CustomLibraryEntry(CustomLibraryKind.CHORD_QUALITY, item.id, item.suffix) },
                            onDelete = { pendingDelete = CustomLibraryEntry(CustomLibraryKind.CHORD_QUALITY, item.id, item.suffix) }
                        )
                    }
                }
                if (library.customScales.isNotEmpty()) {
                    Text(stringResource(R.string.library_section_scales), style = MaterialTheme.typography.titleSmall)
                    library.customScales.forEach { item ->
                        CustomLibraryRow(
                            label = item.name,
                            enabled = !busy,
                            onRename = { pendingRename = CustomLibraryEntry(CustomLibraryKind.SCALE, item.id, item.name) },
                            onDelete = { pendingDelete = CustomLibraryEntry(CustomLibraryKind.SCALE, item.id, item.name) }
                        )
                    }
                }
                if (library.customProgressions.isNotEmpty()) {
                    Text(stringResource(R.string.library_section_progressions), style = MaterialTheme.typography.titleSmall)
                    library.customProgressions.forEach { item ->
                        val label = item.customName ?: item.id
                        CustomLibraryRow(
                            label = label,
                            enabled = !busy,
                            onRename = { pendingRename = CustomLibraryEntry(CustomLibraryKind.PROGRESSION, item.id, label) },
                            onDelete = { pendingDelete = CustomLibraryEntry(CustomLibraryKind.PROGRESSION, item.id, label) }
                        )
                    }
                }
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (failed) Text(stringResource(R.string.label_storage_failed), color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = {
            TextButton(onClick = dismiss, enabled = !busy) { Text(stringResource(R.string.label_close)) }
        }
    )

    pendingDelete?.let { target ->
        AlertDialog(
            onDismissRequest = { if (!busy) pendingDelete = null },
            title = { Text(stringResource(R.string.label_delete)) },
            text = { Text(stringResource(R.string.library_delete_confirm, target.displayName)) },
            confirmButton = {
                TextButton(
                    enabled = !busy,
                    onClick = {
                        pendingDelete = null
                        mutate {
                            when (target.kind) {
                                CustomLibraryKind.TUNING -> {
                                    container.updateLibrary { data ->
                                        data.copy(customTunings = data.customTunings.filterNot { it.id == target.id })
                                    }
                                    if (container.preferences.tuningId == target.id) {
                                        container.audio.stop()
                                        container.session.selectedVoicingFrets = null
                                        container.updatePreferences { it.copy(tuningId = "standard") }
                                    }
                                }
                                CustomLibraryKind.CHORD_QUALITY -> {
                                    container.updateLibrary { data ->
                                        data.copy(customChordQualities = data.customChordQualities.filterNot { it.id == target.id })
                                    }
                                }
                                CustomLibraryKind.SCALE -> {
                                    container.updateLibrary { data ->
                                        data.copy(customScales = data.customScales.filterNot { it.id == target.id })
                                    }
                                }
                                CustomLibraryKind.PROGRESSION -> {
                                    container.updateLibrary { data ->
                                        data.copy(customProgressions = data.customProgressions.filterNot { it.id == target.id })
                                    }
                                }
                            }
                        }
                    }
                ) { Text(stringResource(R.string.label_delete), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton({ pendingDelete = null }, enabled = !busy) { Text(stringResource(R.string.label_cancel)) }
            }
        )
    }

    pendingRename?.let { target ->
        var draft by remember(target) { mutableStateOf(target.displayName) }
        val trimmed = draft.trim()
        val isValid = trimmed.isNotEmpty() && (target.kind != CustomLibraryKind.CHORD_QUALITY || (
            trimmed.matches(Regex("[A-Za-z0-9+(][A-Za-z0-9+#()_-]{0,19}")) &&
                !trimmed.startsWith("b") && !trimmed.startsWith("x") &&
                ChordQualityRegistry.findBySuffixOrAlias(trimmed)?.let { it.id == target.id } != false
        ))
        val fieldLabel = stringResource(
            if (target.kind == CustomLibraryKind.CHORD_QUALITY) R.string.label_suffix else R.string.label_name
        )
        AlertDialog(
            onDismissRequest = { if (!busy) pendingRename = null },
            title = { Text(stringResource(R.string.label_rename)) },
            text = {
                OutlinedTextField(
                    value = draft,
                    onValueChange = { draft = it },
                    label = { Text(fieldLabel) },
                    singleLine = true,
                    isError = draft.isNotBlank() && !isValid
                )
            },
            confirmButton = {
                TextButton(
                    enabled = isValid && !busy,
                    onClick = {
                        pendingRename = null
                        mutate {
                            when (target.kind) {
                                CustomLibraryKind.TUNING -> container.updateLibrary { data ->
                                    data.copy(customTunings = data.customTunings.map {
                                        if (it.id == target.id) it.copy(customName = trimmed) else it
                                    })
                                }
                                CustomLibraryKind.CHORD_QUALITY -> container.updateLibrary { data ->
                                    data.copy(customChordQualities = data.customChordQualities.map {
                                        if (it.id == target.id) it.copy(suffix = trimmed) else it
                                    })
                                }
                                CustomLibraryKind.SCALE -> container.updateLibrary { data ->
                                    data.copy(customScales = data.customScales.map {
                                        if (it.id == target.id) it.copy(name = trimmed) else it
                                    })
                                }
                                CustomLibraryKind.PROGRESSION -> {
                                    container.updateLibrary { data ->
                                        data.copy(customProgressions = data.customProgressions.map {
                                            if (it.id == target.id) it.copy(customName = trimmed) else it
                                        })
                                    }
                                    if (container.session.progression.id == target.id) {
                                        container.session.replaceProgression(container.session.progression.copy(customName = trimmed))
                                    }
                                }
                            }
                        }
                    }
                ) { Text(stringResource(R.string.label_save)) }
            },
            dismissButton = {
                TextButton({ pendingRename = null }, enabled = !busy) { Text(stringResource(R.string.label_cancel)) }
            }
        )
    }
}

@Composable
private fun CustomLibraryRow(
    label: String,
    enabled: Boolean,
    onRename: () -> Unit,
    onDelete: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(label, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        TextButton(onClick = onRename, enabled = enabled, contentPadding = PaddingValues(horizontal = 8.dp)) {
            Text(stringResource(R.string.label_rename))
        }
        TextButton(onClick = onDelete, enabled = enabled, contentPadding = PaddingValues(horizontal = 8.dp)) {
            Text(stringResource(R.string.label_delete), color = MaterialTheme.colorScheme.error)
        }
    }
}

@Composable
internal fun CustomTuningDialog(container: AppContainer, source: Tuning, dismiss: () -> Unit) {
    var name by rememberSaveable { mutableStateOf("") }
    var notes by rememberSaveable { mutableStateOf(source.openMidiNotes.toList()) }
    var failed by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    AlertDialog(onDismissRequest = { if (!saving) dismiss() }, title = { Text(stringResource(R.string.label_custom_tuning)) }, text = {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            OutlinedTextField(name, { name = it }, label = { Text(stringResource(R.string.label_name)) }, singleLine = true)
            notes.forEachIndexed { index, midi ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val note = PitchSpelling.canonicalMajorKeySpelling(PitchClass.of(midi)).displayName()
                    Text("${notes.size - index}   $note${midi / 12 - 1}", Modifier.weight(1f))
                    TextButton({ notes = notes.mapIndexed { i, value -> if (i == index) midi - 1 else value } }, enabled = midi > 12) { Text("−") }
                    TextButton({ notes = notes.mapIndexed { i, value -> if (i == index) midi + 1 else value } }, enabled = midi < 108) { Text("+") }
                }
            }
            if (failed) Text(stringResource(R.string.label_storage_failed))
        }
    }, confirmButton = {
        TextButton({
            saving = true
            val tuning = Tuning(UUID.randomUUID().toString(), customName = name.trim(), openMidiNotes = notes.toList())
            scope.launch {
                try {
                    container.updateLibrary { it.copy(customTunings = it.customTunings + tuning) }
                    container.audio.stop()
                    container.session.selectedVoicingFrets = null
                    container.updatePreferences { it.copy(tuningId = tuning.id) }
                    dismiss()
                } catch (_: IOException) { failed = true } catch (_: IllegalArgumentException) { failed = true } finally { saving = false }
            }
        }, enabled = name.isNotBlank() && !saving) { Text(stringResource(R.string.label_save)) }
    }, dismissButton = { TextButton(dismiss, enabled = !saving) { Text(stringResource(R.string.label_cancel)) } })
}

private val chromaticIntervals = listOf(
    Interval(0, 0, "1"), Interval(1, 1, "♭2"), Interval(2, 1, "2"), Interval(3, 2, "♭3"),
    Interval(4, 2, "3"), Interval(5, 3, "4"), Interval(6, 4, "♭5"), Interval(7, 4, "5"),
    Interval(8, 4, "♯5"), Interval(9, 5, "6"), Interval(10, 6, "♭7"), Interval(11, 6, "7")
)

@Composable
internal fun IntervalBuilder(container: AppContainer, forChord: Boolean, onScale: (String) -> Unit, dismiss: () -> Unit) {
    val pageActive = LocalWorkbenchPageActive.current
    var name by rememberSaveable { mutableStateOf("") }
    var flags by rememberSaveable { mutableStateOf(IntArray(12).also { it[0] = 1 }) }
    var saving by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val usableName = name.trim().isNotEmpty() && (!forChord ||
        (name.trim().matches(Regex("[A-Za-z0-9+(][A-Za-z0-9+#()_-]{0,19}")) &&
            ChordQualityRegistry.findBySuffixOrAlias(name.trim()) == null &&
            !name.trim().startsWith("b") && !name.trim().startsWith("x")))
    val field = stringResource(if (forChord) R.string.label_suffix else R.string.label_name)
    LaunchedEffect(pageActive) {
        if (!pageActive) dismiss()
    }
    if (pageActive) AlertDialog(onDismissRequest = { if (!saving) dismiss() },
        title = { Text(stringResource(if (forChord) R.string.label_custom_chord else R.string.label_custom_scale)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(name, { name = it }, label = { Text(field) }, singleLine = true,
                    isError = name.isNotBlank() && !usableName)
                for (interval in chromaticIntervals) {
                    val n = interval.semitones
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(interval.label, Modifier.weight(1f))
                        FilterChip(flags[n] == 1, { flags = flags.copyOf().also { it[n] = if (it[n] == 1) 0 else 1 } },
                            enabled = n != 0, label = { Text(stringResource(R.string.label_required)) })
                        if (forChord && n != 0) {
                            Spacer(Modifier.width(6.dp))
                            FilterChip(flags[n] == 2, { flags = flags.copyOf().also { it[n] = if (it[n] == 2) 0 else 2 } },
                                label = { Text(stringResource(R.string.label_optional)) })
                        }
                    }
                }
                if (failed) Text(stringResource(R.string.label_storage_failed))
            }
        }, confirmButton = {
            TextButton({
                saving = true
                scope.launch {
                    try {
                        val id = UUID.randomUUID().toString()
                        val required = chromaticIntervals.filter { flags[it.semitones] == 1 }
                        if (forChord) {
                            val quality = ChordQualitySpec(id, suffix = name.trim(), requiredIntervals = required,
                                optionalIntervals = chromaticIntervals.filter { flags[it.semitones] == 2 }, isCustom = true)
                            container.updateLibrary { it.copy(customChordQualities = it.customChordQualities + quality) }
                            container.session.showChord(container.session.chord.copy(quality = quality))
                        } else {
                            val scale = CustomScaleSpec(id, name.trim(), required)
                            container.updateLibrary { it.copy(customScales = it.customScales + scale) }
                            onScale(id)
                        }
                        dismiss()
                    } catch (_: IOException) { failed = true } catch (_: IllegalArgumentException) { failed = true } finally { saving = false }
                }
            }, enabled = usableName && flags.count { it == 1 } > 1 && !saving) { Text(stringResource(R.string.label_save)) }
        }, dismissButton = { TextButton(dismiss, enabled = !saving) { Text(stringResource(R.string.label_cancel)) } })
}
