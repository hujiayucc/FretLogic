package com.hujiayucc.fretlogic.ui.onboarding
import com.hujiayucc.fretlogic.ui.components.themeOutlinedActionButtonColors
import com.hujiayucc.fretlogic.ui.shared.*
import com.hujiayucc.fretlogic.ui.components.*
import com.hujiayucc.fretlogic.ui.settings.*

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.hujiayucc.fretlogic.application.AppContainer
import com.hujiayucc.fretlogic.R
import com.hujiayucc.fretlogic.core.audio.model.StrumMode
import com.hujiayucc.fretlogic.core.theory.engine.ChordParser
import com.hujiayucc.fretlogic.core.theory.engine.VoicingGenerator
import com.hujiayucc.fretlogic.data.AppLanguage
import com.hujiayucc.fretlogic.ui.components.ChordDiagramCanvas
import com.hujiayucc.fretlogic.ui.components.FretLabel
import com.hujiayucc.fretlogic.ui.theme.FretLogicTheme
import com.hujiayucc.fretlogic.ui.theme.GlassSurface
import com.hujiayucc.fretlogic.ui.theme.LiquidGlassBackdrop
import java.io.IOException
import kotlinx.coroutines.launch

internal enum class IntroductionReference(val title: Int) {
    GUIDE(R.string.intro_guide),
    TUTORIAL(R.string.intro_tutorial),
    TERMS(R.string.intro_terms),
    PRIVACY(R.string.intro_privacy),
    COLLECTION(R.string.privacy_collection),
    SHARING(R.string.privacy_sharing),
    COMPONENTS(R.string.privacy_components)
}

private val privacyLists = listOf(
    IntroductionReference.COLLECTION,
    IntroductionReference.SHARING,
    IntroductionReference.COMPONENTS
)

private val introductionTitles = listOf(
    R.string.app_name, R.string.intro_guide, R.string.intro_tutorial,
    R.string.intro_personalize, R.string.intro_agreements
)

@Composable
internal fun FirstRunIntroduction(
    container: AppContainer,
    applyLanguage: (String) -> Unit,
    systemBars: @Composable (Boolean) -> Unit
) {
    val preferences = container.preferences
    var language by rememberSaveable { mutableStateOf(preferences.language) }
    var theme by rememberSaveable { mutableStateOf(preferences.theme) }
    var darkMode by rememberSaveable { mutableStateOf(preferences.darkMode) }
    var navigationStyle by rememberSaveable { mutableStateOf(preferences.bottomNavigationStyle) }
    var navigationAppearance by rememberSaveable { mutableStateOf(preferences.bottomNavigationAppearance) }
    var step by rememberSaveable {
        mutableIntStateOf(if (preferences.completedIntroduction) introductionTitles.lastIndex else 0)
    }
    var accepted by rememberSaveable { mutableStateOf(false) }
    var reference by rememberSaveable { mutableStateOf<IntroductionReference?>(null) }
    var saving by remember { mutableStateOf(false) }
    var saveFailed by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val lastStep = introductionTitles.lastIndex
    val selectLanguage: (AppLanguage) -> Unit = { chosen ->
        language = chosen
        applyLanguage(chosen.tag)
    }
    LaunchedEffect(Unit) { applyLanguage(language.tag) }

    fun goBack() {
        if (step == 2) container.audio.stop()
        step--
    }
    BackHandler(step > 0 || saving) { if (!saving) goBack() }
    FretLogicTheme(theme, darkMode, preferences.performance, preferences.glassMotion) { tokens ->
        systemBars(tokens.isDarkChrome)
        Box(Modifier.fillMaxSize()) {
            LiquidGlassBackdrop(Modifier.matchParentSize())
            Column(
                Modifier.align(Alignment.TopCenter).widthIn(max = 540.dp).fillMaxWidth()
                    .fillMaxHeight().windowInsetsPadding(
                        WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)
                    ).padding(horizontal = 24.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.intro_progress, step + 1, introductionTitles.size),
                        modifier = Modifier.weight(1f), color = tokens.textSecondary,
                        style = MaterialTheme.typography.labelMedium)
                    if (step > 0 && !saving) {
                        OptionMenu(stringResource(R.string.label_language), languageOptions()) { index ->
                            selectLanguage(AppLanguage.entries[index])
                        }
                    }
                }
                LinearProgressIndicator(
                    progress = { (step + 1f) / introductionTitles.size },
                    modifier = Modifier.fillMaxWidth(),
                    color = tokens.accentColor
                )
                key(step) {
                    Column(
                        Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Text(stringResource(introductionTitles[step]), style = MaterialTheme.typography.headlineMedium)
                        when (step) {
                            0 -> {
                                LanguageSetting(language, selectLanguage)
                                Text(stringResource(R.string.intro_welcome), color = tokens.textSecondary)
                                GuideSections()
                            }
                            1 -> GuideSections(includeInstructions = true)
                            2 -> ChordTutorial(container, preferences.leftHanded)
                            3 -> {
                                AppearanceSettings(theme, darkMode, { theme = it }, { darkMode = it })
                                NavigationSettings(
                                    navigationStyle, navigationAppearance,
                                    { navigationStyle = it }, { navigationAppearance = it }
                                )
                            }
                            4 -> {
                                Text(stringResource(R.string.intro_review))
                                listOf(IntroductionReference.TERMS, IntroductionReference.PRIVACY).forEach { item ->
                                    OutlinedButton({ reference = item }, Modifier.fillMaxWidth()) { Text(stringResource(item.title)) }
                                }
                                Row(
                                    Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(
                                        value = accepted, role = Role.Checkbox, enabled = !saving, onValueChange = { accepted = it }
                                    ),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Checkbox(accepted, onCheckedChange = null, enabled = !saving)
                                    Text(stringResource(R.string.intro_accept_terms))
                                }
                                if (saveFailed) Text(stringResource(R.string.label_storage_failed), color = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                }
                Row(
                    Modifier.fillMaxWidth().navigationBarsPadding(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (step > 0) TextButton(::goBack, enabled = !saving) {
                        Text(stringResource(R.string.intro_previous))
                    } else Spacer(Modifier.width(1.dp))
                    Button(
                        onClick = {
                            if (step < lastStep) {
                                if (step == 2) container.audio.stop()
                                step++
                            } else {
                                saving = true
                                saveFailed = false
                                scope.launch {
                                    try {
                                        container.completeIntroduction(
                                            language, theme, darkMode, navigationStyle, navigationAppearance
                                        )
                                    } catch (_: IOException) {
                                        saveFailed = true
                                    } catch (_: IllegalArgumentException) {
                                        saveFailed = true
                                    } finally {
                                        saving = false
                                    }
                                }
                            }
                        },
                        enabled = !saving && (step < lastStep || accepted)
                    ) {
                        Text(stringResource(when {
                            saving -> R.string.label_loading
                            step == lastStep -> R.string.intro_enter
                            else -> R.string.intro_next
                        }))
                    }
                }
            }
        }
        reference?.let { IntroductionDocument(it, container) { reference = null } }
    }
}

@Composable
private fun GuideSections(includeInstructions: Boolean = false) {
    val titles = listOf(R.string.tab_chords, R.string.tab_harmony, R.string.tab_transpose, R.string.tab_lab, R.string.tab_scores)
    val summaries = if (includeInstructions) listOf(
        R.string.intro_chords_how, R.string.intro_harmony_how, R.string.intro_transpose_how, R.string.intro_lab_how, R.string.scores_help
    ) else listOf(R.string.intro_chords_summary, R.string.intro_harmony_summary, R.string.intro_transpose_summary, R.string.intro_lab_summary, R.string.scores_help)
    titles.forEachIndexed { i, title -> ReferenceSection(title, summaries[i]) }
    if (includeInstructions) ReferenceSection(R.string.label_tuning, R.string.intro_tuning_how)
}

@Composable
private fun ReferenceSection(title: Int, content: Int) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(stringResource(title), style = MaterialTheme.typography.titleMedium)
        Text(stringResource(content), style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun ChordTutorial(container: AppContainer, leftHanded: Boolean) {
    val voicing = remember { VoicingGenerator.generate(checkNotNull(ChordParser.parse("C")), limit = 1).first() }
    Text(stringResource(R.string.intro_tutorial_instruction))
    GlassSurface(Modifier.fillMaxWidth(), canvas = true) {
        ChordDiagramCanvas(
            voicing, leftHanded, FretLabel.FINGER,
            stringResource(R.string.intro_demo_description), emptySet(),
            { string -> string.midiNote?.let { container.audio.playWrittenNote(it, voicing.tuning) } },
            Modifier.fillMaxWidth().height(245.dp)
        )
    }
    OutlinedButton(
        { container.audio.playVoicing(voicing, StrumMode.DOWN) },
        colors = themeOutlinedActionButtonColors(
            com.hujiayucc.fretlogic.core.theory.model.ChordToneRole.ROOT
        )
    ) {
        Text(stringResource(R.string.intro_play_demo))
    }
    Text(stringResource(R.string.intro_tutorial_legend), style = MaterialTheme.typography.bodyMedium)
}

@Composable
internal fun IntroductionDocument(reference: IntroductionReference, container: AppContainer, close: () -> Unit) {
    var appendix by rememberSaveable(reference) { mutableStateOf<IntroductionReference?>(null) }
    val document = appendix ?: reference
    val dismiss = { if (appendix != null) appendix = null else close() }
    Dialog(onDismissRequest = dismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            Modifier.padding(16.dp).widthIn(max = 560.dp).fillMaxWidth().fillMaxHeight(0.87f),
            shape = MaterialTheme.shapes.medium
        ) {
            Column(Modifier.padding(horizontal = 20.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(document.title), style = MaterialTheme.typography.headlineSmall)
                HorizontalDivider()
                val documentModifier = Modifier.weight(1f).fillMaxWidth()
                key(document) {
                    Column(documentModifier.verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        when (document) {
                            IntroductionReference.GUIDE -> GuideSections(includeInstructions = true)
                            IntroductionReference.TUTORIAL -> ChordTutorial(container, container.preferences.leftHanded)
                            IntroductionReference.TERMS -> {
                                Text(stringResource(R.string.terms_metadata))
                                Text(stringResource(R.string.terms_opening))
                                ReferenceSection(R.string.intro_terms_use, R.string.intro_terms_use_body)
                                ReferenceSection(R.string.terms_requirements, R.string.terms_requirements_body)
                                ReferenceSection(R.string.intro_terms_accuracy, R.string.intro_terms_accuracy_body)
                                ReferenceSection(R.string.intro_terms_files, R.string.intro_terms_files_body)
                                ReferenceSection(R.string.legal_contact, R.string.legal_contact_body)
                            }
                            IntroductionReference.PRIVACY -> {
                                Text(stringResource(R.string.privacy_metadata))
                                privacyLists.forEach { item ->
                                    OutlinedButton({ appendix = item }, Modifier.fillMaxWidth()) { Text(stringResource(item.title)) }
                                }
                                ReferenceSection(R.string.intro_privacy_local, R.string.intro_privacy_local_body)
                                ReferenceSection(R.string.ai_settings, R.string.ai_privacy)
                                ReferenceSection(R.string.privacy_consent, R.string.privacy_consent_body)
                                ReferenceSection(R.string.intro_privacy_export, R.string.intro_privacy_export_body)
                                ReferenceSection(R.string.intro_privacy_control, R.string.intro_privacy_control_body)
                                ReferenceSection(R.string.legal_contact, R.string.legal_contact_body)
                            }
                            IntroductionReference.COLLECTION -> {
                                ReferenceSection(R.string.collection_settings, R.string.collection_settings_body)
                                ReferenceSection(R.string.collection_library, R.string.collection_library_body)
                                ReferenceSection(R.string.ai_settings, R.string.ai_privacy)
                                ReferenceSection(R.string.collection_import, R.string.collection_import_body)
                            }
                            IntroductionReference.SHARING -> {
                                Text(stringResource(R.string.sharing_intro))
                                ReferenceSection(R.string.ai_settings, R.string.ai_privacy)
                                ReferenceSection(R.string.sharing_targets, R.string.sharing_targets_body)
                                ReferenceSection(R.string.sharing_backup, R.string.sharing_backup_body)
                                ReferenceSection(R.string.sharing_clipboard, R.string.sharing_clipboard_body)
                            }
                            IntroductionReference.COMPONENTS -> {
                                Text(stringResource(R.string.components_intro))
                                ReferenceSection(R.string.components_androidx, R.string.components_androidx_body)
                                ReferenceSection(R.string.components_datastore, R.string.components_datastore_body)
                                ReferenceSection(R.string.components_kotlin, R.string.components_kotlin_body)
                                ReferenceSection(R.string.score_import_component, R.string.score_import_component_body)
                                ReferenceSection(R.string.components_transcribe, R.string.components_transcribe_body)
                                AudioLicensesButton()
                                ReferenceSection(R.string.components_android, R.string.components_android_body)
                            }
                        }
                    }
                }
                TextButton(dismiss, Modifier.align(Alignment.End)) {
                    Text(stringResource(if (appendix != null) R.string.intro_previous else R.string.label_done))
                }
            }
        }
    }
}

@Composable
private fun AudioLicensesButton() {
    val context = LocalContext.current
    var showLicenses by remember { mutableStateOf(false) }
    OutlinedButton(onClick = { showLicenses = true }, modifier = Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.components_transcribe_licenses))
    }
    if (showLicenses) {
        val licenseText = remember(context) {
            val entries = listOf(
                "Spotify Basic Pitch (Apache-2.0)" to "models/BASIC_PITCH_LICENSE.txt",
                "ONNX Runtime (MIT)" to "licenses/ONNXRUNTIME_LICENSE.txt",
                "SpeexDSP (BSD-3-Clause)" to "licenses/SPEEXDSP_LICENSE.txt",
                "Jump3r / LAME (LGPL-2.1+)" to "licenses/JUMP3R_LICENSE.txt"
            )
            entries.joinToString("\n\n==============================\n\n") { (title, assetPath) ->
                val body = runCatching {
                    context.assets.open(assetPath).bufferedReader().use { it.readText().trim() }
                }.getOrElse { "(Unavailable: $assetPath)" }
                "=== $title ===\n\n$body"
            }
        }
        AlertDialog(
            onDismissRequest = { showLicenses = false },
            title = { Text(stringResource(R.string.components_transcribe_licenses_title)) },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 420.dp)
                        .verticalScroll(rememberScrollState())
                ) {
                    Text(
                        text = licenseText,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { showLicenses = false }) {
                    Text(stringResource(R.string.label_done))
                }
            }
        )
    }
}
