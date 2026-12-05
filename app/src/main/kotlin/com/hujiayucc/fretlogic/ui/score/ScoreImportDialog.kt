package com.hujiayucc.fretlogic.ui.score
import com.hujiayucc.fretlogic.ui.shared.*
import com.hujiayucc.fretlogic.ui.navigation.*
import com.hujiayucc.fretlogic.ui.components.*
import com.hujiayucc.fretlogic.ui.score.recognition.*
import com.hujiayucc.fretlogic.ui.settings.ScoreApiSettingsDialog

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Rect
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.google.android.gms.tasks.Task
import com.google.mlkit.common.MlKit
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.hujiayucc.fretlogic.data.ScoreImportMode
import com.hujiayucc.fretlogic.application.AppContainer
import com.hujiayucc.fretlogic.core.score.ConvertedScore
import com.hujiayucc.fretlogic.core.score.MissingScoreApiConfig
import com.hujiayucc.fretlogic.core.score.ScoreConverter
import com.hujiayucc.fretlogic.core.score.ScoreHttpException
import com.hujiayucc.fretlogic.core.score.ScoreIssue
import com.hujiayucc.fretlogic.core.score.ScoreStage
import com.hujiayucc.fretlogic.core.score.ScoreSource
import com.hujiayucc.fretlogic.core.score.scorePageJpeg
import com.hujiayucc.fretlogic.core.score.R as ScoreR
import kotlinx.coroutines.Job
import com.hujiayucc.fretlogic.R
import com.hujiayucc.fretlogic.core.theory.codec.ChordSheetImportPreview
import com.hujiayucc.fretlogic.core.theory.codec.ChordSheetTextImporter
import com.hujiayucc.fretlogic.core.theory.codec.ImportedScoreDocument
import com.hujiayucc.fretlogic.core.theory.codec.ScoreDocumentCodec
import com.hujiayucc.fretlogic.core.theory.codec.ScorePageCandidateInput
import com.hujiayucc.fretlogic.core.theory.codec.ScorePageLineToken
import com.hujiayucc.fretlogic.core.theory.codec.ScorePageOrdering
import com.hujiayucc.fretlogic.core.theory.codec.TablatureChordHint
import com.hujiayucc.fretlogic.core.theory.codec.TablatureImageImporter
import com.hujiayucc.fretlogic.core.theory.codec.TablatureImportPreview
import com.hujiayucc.fretlogic.core.theory.codec.TablatureMeasureHint
import com.hujiayucc.fretlogic.core.theory.codec.TablatureNoteEvent
import com.hujiayucc.fretlogic.core.theory.codec.TablatureOcrToken
import com.hujiayucc.fretlogic.core.theory.codec.TablatureScore
import com.hujiayucc.fretlogic.core.theory.codec.TablatureScoreEvent
import com.hujiayucc.fretlogic.core.theory.codec.TablatureStaffSystem
import com.hujiayucc.fretlogic.core.theory.codec.TablatureTechniqueHint
import com.hujiayucc.fretlogic.core.theory.engine.ChordParser
import com.hujiayucc.fretlogic.core.theory.model.Progression
import com.hujiayucc.fretlogic.core.theory.model.ScaleMode
import com.hujiayucc.fretlogic.core.theory.model.TuningPresetId
import com.hujiayucc.fretlogic.core.theory.registry.TuningCatalog
import java.io.IOException
import java.text.Normalizer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext

private const val maxScoreTextLength = 200_000
private const val maxScoreFileBytes = 1_000_000

private object ScoreRecognitionRuntime {
    @Volatile
    private var initialized = false

    @Synchronized
    fun initialize(context: Context) {
        if (initialized) return
        MlKit.initialize(context.applicationContext)
        initialized = true
    }
}

private data class BeforeScoreRepair(
    val text: String,
    val tab: TablatureImportPreview?,
    val events: List<TablatureScoreEvent>,
    val reviewStructure: Boolean
)

private class ScoreImportRetainedState {
    val sourceText = mutableStateOf("")
    val draft = mutableStateOf("")
    val beforeRepair = mutableStateOf<BeforeScoreRepair?>(null)
    val tablaturePreview = mutableStateOf<TablatureImportPreview?>(null)
    val tablatureEvents = mutableStateOf<List<TablatureScoreEvent>>(emptyList())
}

private val uriListSaver = listSaver<List<Uri>, String>(
    save = { uris -> uris.map(Uri::toString) },
    restore = { strings -> strings.map(Uri::parse) }
)

private val intListSaver = listSaver<List<Int>, Int>(
    save = { it },
    restore = { it }
)

@Composable
internal fun ScoreImportDialog(
    container: AppContainer,
    dismiss: () -> Unit,
    import: (Progression) -> Unit,
    importTab: (TablatureScore) -> Unit,
    converter: ScoreConverter = container.scoreConverter
) {
    val context = LocalContext.current
    val session = container.session
    val customQualities = container.library.customChordQualities
    val pageActive = LocalWorkbenchPageActive.current
    val scope = rememberCoroutineScope()
    val retainedHolder = rememberRetainedState { ScoreImportRetainedState() }
    val retained = retainedHolder.value
    var sourceText by retained.sourceText
    var draft by retained.draft
    val importMode = container.preferences.scoreImportMode
    val direct = importMode == ScoreImportMode.TRANSCRIBE
    val repairing = importMode == ScoreImportMode.REPAIR
    var beforeRepair by retained.beforeRepair
    var changedPositions by rememberSaveable(stateSaver = intListSaver) { mutableStateOf<List<Int>>(emptyList()) }
    var converted by rememberSaveable { mutableStateOf(false) }
    val needsConversion = direct && !converted
    val needsRepair = repairing && !converted
    var keyIndex by rememberSaveable { mutableIntStateOf(keyRoots.indexOf(session.keyRoot).coerceAtLeast(0)) }
    var modeIndex by rememberSaveable { mutableIntStateOf(session.mode.ordinal) }
    var imageUris by rememberSaveable(stateSaver = uriListSaver) { mutableStateOf<List<Uri>>(emptyList()) }
    var imageSelection by rememberSaveable { mutableIntStateOf(0) }
    var importedPageCount by rememberSaveable { mutableIntStateOf(1) }
    var processing by remember { mutableStateOf(false) }
    var error by rememberSaveable { mutableIntStateOf(0) }
    var tablaturePreview by retained.tablaturePreview
    var tablatureEvents by retained.tablatureEvents
    fun closeDialog() {
        retainedHolder.release()
        dismiss()
    }
    val reviewedTab = remember(tablaturePreview, tablatureEvents) {
        tablaturePreview?.score?.withEditedEvents(tablatureEvents)?.getOrNull()
    }
    val keyRoot = keyRoots[keyIndex.coerceIn(keyRoots.indices)]
    val mode = ScaleMode.entries[modeIndex.coerceIn(ScaleMode.entries.indices)]
    val chordText = draft
    val preview = if (needsConversion || chordText.isBlank() || tablaturePreview != null) null
    else key(chordText, keyRoot, mode, customQualities) {
        val parsed by produceState<ChordSheetImportPreview?>(null) {
            value = withContext(Dispatchers.Default) {
                when {
                    ScoreDocumentCodec.looksLikeScoreJson(chordText) -> {
                        val doc = ScoreDocumentCodec.decode(chordText, customQualities).getOrNull()
                        (doc as? ImportedScoreDocument.ChordSheet)?.let {
                            ChordSheetImportPreview(it.progression, it.progression.bars.size, 0, false)
                        }
                    }
                    ChordSheetTextImporter.looksLikeSingleNoteTab(chordText) -> null
                    else -> ChordSheetTextImporter.parse(chordText, keyRoot, mode, customQualities).getOrNull()
                }
            }
        }
        parsed
    }
    var conversion by remember { mutableStateOf<Job?>(null) }
    var stream by remember { mutableStateOf(ScoreStreamOutput()) }
    var aiSettings by rememberSaveable { mutableStateOf(false) }
    var issue by remember { mutableStateOf<ScoreIssue?>(null) }
    val busy = processing || conversion != null

    fun resetPreview() {
        converted = false
        beforeRepair = null
        changedPositions = emptyList()
        draft = sourceText
        tablaturePreview = null
        tablatureEvents = emptyList()
        importedPageCount = 1
        error = 0
        issue = null
        stream = ScoreStreamOutput()
    }

    fun showTab(tab: TablatureImportPreview) {
        tablaturePreview = tab
        tablatureEvents = tab.score.events.flatMap { event -> event.notes.map { event.copy(notes = listOf(it)) } }
    }

    fun setMode(next: ScoreImportMode) {
        if (next == importMode) return
        if (next == ScoreImportMode.TRANSCRIBE) resetPreview()
        else {
            // Local recognition and repair share an editable draft, including any manual changes.
            converted = false
            beforeRepair = null
            changedPositions = emptyList()
            issue = null
            error = 0
        }
        container.updatePreferences { it.copy(scoreImportMode = next) }
    }

    val canImport = if (tablaturePreview != null) reviewedTab != null && tablatureEvents.isNotEmpty() else preview != null
    fun commitDraft() {
        if (tablaturePreview != null) importTab(reviewedTab ?: return)
        else import(preview?.progression ?: return)
        closeDialog()
    }

    fun startConversion() {
        val uris = imageUris
        val tab = tablaturePreview
        val baseline = if (repairing) BeforeScoreRepair(draft, tab, tablatureEvents, preview?.requiresStructureReview == true) else null
        error = 0
        issue = null
        val output = ScoreStreamOutput()
        stream = output
        val job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                val result = if (baseline != null) {
                    val input = if (tab != null) {
                        ConvertedScore.Tab(tab.copy(score = requireNotNull(reviewedTab)))
                    } else {
                        val bars = requireNotNull(preview).progression.bars
                        val symbols = bars.map { it.chord.displayName() }
                        val ends = if ('\u000c' in draft) withContext(Dispatchers.Default) {
                            draft.split('\u000c').map { page ->
                                ChordSheetTextImporter.parse(page, keyRoot, mode, customQualities)
                                    .getOrNull()?.progression?.bars?.size ?: 0
                            }.runningFold(0, Int::plus).drop(1).filter { it > 0 }.distinct()
                                .takeIf { it.lastOrNull() == symbols.size }.orEmpty()
                        } else emptyList()
                        ConvertedScore.Chords(symbols, ends)
                    }
                    val repaired = converter.repair(input, customQualities, output::update, output::append, output::retry)
                    beforeRepair = baseline
                    changedPositions = repaired.changedPositions
                    repaired.score.takeIf { repaired.changedPositions.isNotEmpty() }
                } else {
                    val source = if (uris.isEmpty()) ScoreSource.Text(sourceText)
                        else ScoreSource.Images(uris.size) { index -> scorePageJpeg(context, uris[index]) }
                    converter.convert(source, container.preferences.bpm, "${keyRoot.displayName()} ${mode.name}",
                        customQualities, output::update, output::append, output::retry)
                }
                when (result) {
                    is ConvertedScore.Tab -> showTab(result.preview)
                    is ConvertedScore.Chords -> {
                        var start = 0
                        draft = result.pageEnds.ifEmpty { listOf(result.symbols.size) }.joinToString("\n\u000c\n") { end ->
                            result.symbols.subList(start, end).joinToString(" | ").also { start = end }
                        }
                    }
                    null -> Unit // The service found no changes. Preserve the user's text and annotations.
                }
                if (direct) importedPageCount = uris.size.coerceAtLeast(1)
                converted = true
                stream = ScoreStreamOutput()
            } catch (failure: Exception) {
                ensureActive()
                issue = when (failure) {
                    is CancellationException -> throw failure
                    is MissingScoreApiConfig -> ScoreIssue(ScoreR.string.ai_missing)
                    is ScoreHttpException -> ScoreIssue(ScoreR.string.ai_http_error, failure.status)
                    is ScoreIssue -> failure
                    is java.net.SocketTimeoutException -> ScoreIssue(ScoreR.string.ai_issue_timeout)
                    is IOException -> ScoreIssue(if (output.stage == ScoreStage.PREPARE) ScoreR.string.ai_issue_input else ScoreR.string.ai_issue_network)
                    else -> ScoreIssue(when (output.stage) {
                        ScoreStage.PREPARE -> ScoreR.string.ai_issue_input
                        ScoreStage.RECEIVE, ScoreStage.CONTINUE -> ScoreR.string.ai_issue_protocol
                        else -> R.string.ai_failed
                    })
                }
            } finally {
                if (conversion === coroutineContext[Job]) conversion = null
            }
        }
        conversion = job
        job.start()
    }

    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()) { uris ->
        if (uris.isNotEmpty()) {
            sourceText = ""
            resetPreview()
            imageUris = uris
            imageSelection++
        }
    }
    val textPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            processing = true
            try {
                val text = readScoreText(context, uri)
                require(text.length <= maxScoreTextLength)
                imageUris = emptyList()
                sourceText = text
                resetPreview()
                if (ScoreDocumentCodec.looksLikeScoreJson(text)) {
                    val decoded = ScoreDocumentCodec.decode(text, customQualities).getOrNull()
                    when (decoded) {
                        is ImportedScoreDocument.Tablature -> showTab(decoded.preview)
                        is ImportedScoreDocument.ChordSheet -> Unit
                        null -> error = R.string.score_import_json_read_failed
                    }
                } else if (!direct && ChordSheetTextImporter.looksLikeSingleNoteTab(text)) {
                    error = R.string.score_import_single_note_unsupported
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                error = R.string.score_import_read_failed
            } finally {
                processing = false
            }
        }
    }

    LaunchedEffect(imageUris, direct, imageSelection) {
        if (direct || imageUris.isEmpty() || tablaturePreview != null || draft.isNotBlank()) return@LaunchedEffect
        processing = true
        try {
            val recognition = recognizeScoreImages(context, imageUris, container.preferences.bpm)
            importedPageCount = recognition.pageCount
            if (recognition.tablature != null) showTab(recognition.tablature)
            else if (recognition.text.isBlank()) error = R.string.score_import_no_text
            else {
                draft = recognition.text.take(maxScoreTextLength)
                if (ChordSheetTextImporter.looksLikeSingleNoteTab(draft)) error = R.string.score_import_tab_unreadable
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            error = R.string.score_import_ocr_failed
        } finally {
            processing = false
        }
    }
    LaunchedEffect(pageActive) {
        if (!pageActive) closeDialog()
    }

    if (pageActive && aiSettings) ScoreApiSettingsDialog(container) { aiSettings = false }
    if (pageActive) {
        AlertDialog(
            onDismissRequest = { if (!busy) closeDialog() },
            title = { Text(stringResource(R.string.score_import_title)) },
            text = {
                Column(
                    Modifier.fillMaxWidth().heightIn(max = 520.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (conversion != null || issue != null) {
                        ScoreStreamPreview(stream, receiving = conversion != null, issue = issue, repairing = repairing)
                    }
                    if (conversion == null) {
                        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            for (option in ScoreImportMode.entries) {
                                val label = when (option) {
                                    ScoreImportMode.LOCAL -> R.string.score_mode_local
                                    ScoreImportMode.TRANSCRIBE -> R.string.ai_transcribe
                                    ScoreImportMode.REPAIR -> R.string.ai_repair
                                }
                                FilterChip(selected = importMode == option, onClick = { setMode(option) },
                                    enabled = !busy, label = { Text(stringResource(label)) })
                            }
                        }
                        if (importMode == ScoreImportMode.LOCAL) Text(stringResource(R.string.score_import_supported))
                        else {
                            Text(stringResource(if (repairing) R.string.ai_repair_disclosure else R.string.ai_disclosure),
                                style = MaterialTheme.typography.bodySmall)
                            TextButton({ aiSettings = true }, enabled = !busy) {
                                Text(stringResource(R.string.ai_settings))
                            }
                        }
                        if (converted && direct) Text(stringResource(R.string.ai_applied))
                        if (needsRepair && canImport) TextButton(::commitDraft, enabled = !busy) {
                            Text(stringResource(R.string.ai_import_draft))
                        }
                        if (converted && repairing) {
                            if (changedPositions.isEmpty()) Text(stringResource(R.string.ai_repair_no_changes))
                            else {
                                val positions = changedPositions.joinToString(", ", limit = 16, truncated = "…")
                                Text(stringResource(if (tablaturePreview != null) R.string.ai_repaired_measures else R.string.ai_repaired_chords, positions))
                                TextButton({
                                    beforeRepair?.let { original ->
                                        draft = original.text
                                        tablaturePreview = original.tab
                                        tablatureEvents = original.events
                                    }
                                    beforeRepair = null
                                    changedPositions = emptyList()
                                    converted = false
                                }) { Text(stringResource(R.string.ai_restore_draft)) }
                            }
                        }
                        if (direct && imageUris.isNotEmpty() && !converted) {
                            Text(stringResource(R.string.ai_selected_images, imageUris.size))
                        }
                        if (direct && (converted || imageUris.isNotEmpty())) {
                            TextButton({
                                if (!converted) imageUris = emptyList()
                                resetPreview()
                            }, enabled = !busy) {
                                Text(stringResource(if (converted) R.string.ai_restore else R.string.ai_use_text))
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton({ imagePicker.launch("image/*") }, enabled = !busy) {
                                Text(stringResource(R.string.score_import_image))
                            }
                            OutlinedButton({
                                textPicker.launch(arrayOf("text/plain", "text/*", "application/json"))
                            }, enabled = !busy) {
                                Text(stringResource(R.string.score_import_text_file))
                            }
                        }
                        val tab = tablaturePreview
                        if (tab == null && (!needsConversion || imageUris.isEmpty())) {
                            if (importedPageCount > 1 && draft.isNotBlank()) {
                                Text(
                                    stringResource(R.string.score_import_pages_merged, importedPageCount),
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                            Text(stringResource(R.string.score_import_key))
                            Row(
                                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                keyRoots.forEachIndexed { index, root ->
                                    FilterChip(
                                        selected = keyIndex == index,
                                        onClick = { keyIndex = index },
                                        label = { Text(root.displayName()) }
                                    )
                                }
                            }
                            val modes = modeLabels.map { stringResource(it) }
                            OptionMenu(modes[modeIndex], modes) { modeIndex = it }
                            OutlinedTextField(
                                value = if (needsConversion) sourceText else draft,
                                onValueChange = { value ->
                                    draft = value.take(maxScoreTextLength)
                                    if (!converted && imageUris.isEmpty()) sourceText = draft
                                    issue = null
                                    error = 0
                                    tablaturePreview = null
                                    tablatureEvents = emptyList()
                                },
                                modifier = Modifier.fillMaxWidth().heightIn(min = 132.dp),
                                enabled = !busy,
                                label = { Text(stringResource(if (needsConversion) R.string.ai_source_text else R.string.score_import_draft)) },
                                placeholder = { if (!needsConversion) Text(stringResource(R.string.score_import_placeholder)) },
                                supportingText = { if (!needsConversion) Text(stringResource(R.string.score_import_review)) }
                            )
                        } else if (tab != null) {
                            val original = tab.score
                            val noteCount = tablatureEvents.sumOf { it.notes.size }
                            Text(stringResource(
                                R.string.score_import_tab_summary,
                                original.measureCount,
                                noteCount,
                                original.bpm,
                                tab.ignoredNumbers
                            ))
                            if (importedPageCount > 1) {
                                Text(
                                    stringResource(R.string.score_import_pages_merged, importedPageCount),
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                            Text(stringResource(R.string.score_import_tab_review))
                            val measuresWithNotes = tablatureEvents.mapTo(hashSetOf()) { it.measure }
                            val unrecognized = (1..original.measureCount).filter {
                                it !in measuresWithNotes && it !in tab.confirmedRestMeasures
                            }
                            if (unrecognized.isNotEmpty()) {
                                Text(
                                    stringResource(R.string.score_import_tab_empty_measures, unrecognized.joinToString(", ")),
                                    color = MaterialTheme.colorScheme.error
                                )
                            }
                            TablatureEventEditor(
                                events = tablatureEvents,
                                score = original,
                                maximumFret = (container.preferences.soundBank.maxPlayableFret - container.preferences.capo)
                                    .coerceAtLeast(0),
                                onEventChanged = { index, event ->
                                    tablatureEvents = tablatureEvents.toMutableList().also { it[index] = event }
                                },
                                onNoteAdded = { tablatureEvents = tablatureEvents + it },
                                onNoteRemoved = { index ->
                                    tablatureEvents = tablatureEvents.toMutableList().also { it.removeAt(index) }
                                },
                                onNoteDurationChanged = { index, _, durationTicks ->
                                    tablatureEvents = tablatureEvents.toMutableList().also { events ->
                                        val event = events[index]
                                        val note = event.notes.single()
                                        events[index] = event.copy(notes = listOf(note.copy(durationTicks = durationTicks)))
                                    }
                                }
                            )
                            if (tablatureEvents.isEmpty()) {
                                Text(stringResource(R.string.score_import_tab_empty), color = MaterialTheme.colorScheme.error)
                            } else if (reviewedTab == null) {
                                Text(stringResource(R.string.score_import_tab_conflict), color = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                    if (error != 0) {
                        Text(stringResource(error), color = MaterialTheme.colorScheme.error)
                    }
                    if (conversion == null && tablaturePreview == null) preview?.let {
                        ScoreImportPreview(it)
                        if (beforeRepair?.reviewStructure == true && !it.requiresStructureReview) {
                            Text(stringResource(R.string.score_import_repeat_review))
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (needsConversion || needsRepair) startConversion() else commitDraft()
                    },
                    enabled = !busy && if (needsConversion) imageUris.isNotEmpty() || sourceText.isNotBlank() else canImport
                ) {
                    Text(stringResource(when {
                        needsConversion -> R.string.ai_review
                        needsRepair -> R.string.ai_repair_review
                        tablaturePreview != null -> R.string.score_import_add_tab
                        else -> R.string.score_import_add
                    }))
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    if (conversion != null) {
                        conversion?.cancel()
                        conversion = null
                        issue = ScoreIssue(ScoreR.string.ai_cancelled)
                    } else closeDialog()
                }, enabled = !processing) {
                    Text(stringResource(if (conversion != null) R.string.ai_cancel else R.string.label_cancel))
                }
            }
        )
    }
}

@Composable
private fun ScoreImportPreview(preview: ChordSheetImportPreview) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(stringResource(R.string.score_import_preview, preview.progression.bars.size, preview.ignoredLines))
        LazyRow(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            itemsIndexed(preview.progression.bars) { index, bar ->
                FilterChip(
                    selected = false,
                    onClick = {},
                    label = { Text("${index + 1} · ${bar.chord.displayName()}") }
                )
            }
        }
        if (preview.requiresStructureReview) Text(stringResource(R.string.score_import_repeat_review))
        Text(stringResource(R.string.score_import_timing_note))
    }
}

@Composable
internal fun TablatureEventEditor(
    events: List<TablatureScoreEvent>,
    score: TablatureScore,
    maximumFret: Int = 24,
    onEventChanged: (Int, TablatureScoreEvent) -> Unit,
    onNoteAdded: (TablatureScoreEvent) -> Unit,
    onNoteRemoved: (Int) -> Unit,
    onNoteDurationChanged: (Int, Int, Int) -> Unit = { _, _, _ -> },
    initialMeasure: Int = 1
) {
    var measure by remember(score, initialMeasure) {
        mutableIntStateOf(initialMeasure.coerceIn(1, score.measureCount))
    }
    val measures = (1..score.measureCount).map { stringResource(R.string.score_import_tab_measure, it) }
    val beatTickOptions = (0 until score.measureTicks).map { tick -> score.beatPositionLabel(tick) }
    val strings = remember { (1..6).map(Int::toString) }
    val chordReferenceOption = stringResource(R.string.score_chord_reference_x)
    val frets = remember(maximumFret, chordReferenceOption) {
        (0..maximumFret).map(Int::toString) + chordReferenceOption
    }
    val techniques = tablatureTechniqueOptions()
    val techniqueOptions = techniques.map { it.second }
    val notesInMeasure = events.withIndex().filter { it.value.measure == measure }
    val occupied = notesInMeasure.mapTo(hashSetOf()) { (_, event) ->
        event.startTick * 6 + event.notes.single().stringNumber - 1
    }
    val conflictKeys = notesInMeasure
        .groupBy { (_, event) -> event.startTick to event.notes.single().stringNumber }
        .filterValues { it.size > 1 }
        .keys
    val free = (0 until score.measureTicks * 6).firstOrNull { it !in occupied }
    val removeNote = stringResource(R.string.score_import_tab_remove_note)
    val beatLabelPrefix = stringResource(R.string.score_import_tab_beat)
    val stringLabelPrefix = stringResource(R.string.score_import_tab_string)
    val fretLabelPrefix = stringResource(R.string.score_import_tab_fret)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OptionMenu(measures[measure - 1], measures) { measure = it + 1 }
        notesInMeasure.forEach { (index, event) ->
            key(index) {
                val note = event.notes.single()
                val durationOptions = tablatureDurationOptions(score, event.startTick)
                val fretLabel = if (note.chordReference) chordReferenceOption else note.fret.toString()
                val noteDuration = note.durationTicks ?: event.durationTicks
                val durationLabel = durationOptions.firstOrNull { it.first == noteDuration }?.second
                    ?: stringResource(R.string.score_note_duration_ticks, noteDuration)
                val hasConflict = (event.startTick to note.stringNumber) in conflictKeys
                val rowBorderColor = if (hasConflict) {
                    MaterialTheme.colorScheme.error
                } else {
                    MaterialTheme.colorScheme.outlineVariant
                }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, rowBorderColor, RoundedCornerShape(8.dp))
                        .padding(horizontal = 6.dp, vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        OptionMenu(
                            "$beatLabelPrefix ${score.beatPositionLabel(event.startTick.coerceIn(0, score.measureTicks - 1))}",
                            beatTickOptions,
                            Modifier.weight(1f)
                        ) { newTick ->
                            val clampedDuration = note.durationTicks?.coerceAtMost(score.measureTicks - newTick)
                            onEventChanged(
                                index,
                                event.copy(
                                    startTick = newTick,
                                    notes = listOf(note.copy(durationTicks = clampedDuration))
                                )
                            )
                        }
                        OptionMenu(durationLabel, durationOptions.map { it.second }, Modifier.weight(1.2f)) { option ->
                            onNoteDurationChanged(index, event.startTick, durationOptions[option].first)
                        }
                        TextButton(
                            onClick = { onNoteRemoved(index) },
                            modifier = Modifier.semantics { contentDescription = removeNote },
                            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                        ) { Text("−", color = MaterialTheme.colorScheme.error) }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        OptionMenu("$stringLabelPrefix ${note.stringNumber}", strings, Modifier.weight(0.85f)) {
                            onEventChanged(index, event.copy(notes = listOf(note.copy(stringNumber = it + 1))))
                        }
                        OptionMenu("$fretLabelPrefix $fretLabel", frets, Modifier.weight(1f)) {
                            val updatedNote = if (it > maximumFret) {
                                note.copy(fret = 0, chordReference = true)
                            } else {
                                note.copy(fret = it, chordReference = false)
                            }
                            onEventChanged(index, event.copy(notes = listOf(updatedNote)))
                        }
                        val selected = techniques.firstOrNull { it.first == note.art }?.second ?: note.art
                        OptionMenu(selected, techniqueOptions, Modifier.weight(1.4f)) {
                            onEventChanged(index, event.copy(notes = listOf(note.copy(art = techniques[it].first))))
                        }
                    }
                }
            }
        }
        TextButton(
            enabled = free != null,
            onClick = {
                free?.let { position ->
                    val startTick = position / 6
                    onNoteAdded(TablatureScoreEvent(
                        measure, startTick, 1, "PICK",
                        listOf(TablatureNoteEvent(
                            stringNumber = position % 6 + 1,
                            fret = 0,
                            durationTicks = minOf(score.ticksPerBeat, score.measureTicks - startTick).coerceAtLeast(1)
                        ))
                    ))
                }
            }
        ) { Text(stringResource(R.string.score_import_tab_add_note)) }
    }
}

@Composable
internal fun tablatureDurationOptions(score: TablatureScore, startTick: Int = 0): List<Pair<Int, String>> {
    val candidates = buildList {
        val quarter = score.ticksPerBeat
        add(4 * quarter to stringResource(R.string.score_note_duration_whole))
        add(3 * quarter to stringResource(R.string.score_note_duration_dotted_half))
        add(2 * quarter to stringResource(R.string.score_note_duration_half))
        if (quarter % 2 == 0) add(3 * quarter / 2 to stringResource(R.string.score_note_duration_dotted_quarter))
        add(quarter to stringResource(R.string.score_note_duration_quarter))
        if (quarter % 2 == 0) add(3 * quarter / 4 to stringResource(R.string.score_note_duration_dotted_eighth))
        if (quarter % 2 == 0) add(quarter / 2 to stringResource(R.string.score_note_duration_eighth))
        if (quarter % 4 == 0) add(quarter / 4 to stringResource(R.string.score_note_duration_sixteenth))
    }
    val remainingTicks = score.measureTicks - startTick
    return candidates
        .filter { (ticks, _) -> ticks in 1..remainingTicks }
        .distinctBy { it.first }
        .sortedByDescending { it.first }
}

@Composable
internal fun tablatureTechniqueOptions(): List<Pair<String, String>> = listOf(
    "PICK" to stringResource(R.string.score_import_art_pick),
    "STRUM_DOWN" to stringResource(R.string.technique_strum_down),
    "STRUM_UP" to stringResource(R.string.technique_strum_up),
    "ARP_ROLL" to stringResource(R.string.score_art_roll_up),
    "ARP_DOWN" to stringResource(R.string.score_art_roll_down),
    "HAMMER" to stringResource(R.string.score_import_art_hammer),
    "PULL" to stringResource(R.string.score_import_art_pull),
    "SLIDE" to stringResource(R.string.score_import_art_slide),
    "SLIDE_IN" to stringResource(R.string.score_import_art_slide_in),
    "SLIDE_OUT" to stringResource(R.string.score_import_art_slide_out),
    "VIBRATO" to stringResource(R.string.score_import_art_vibrato),
    "BEND_UP" to stringResource(R.string.score_import_art_bend),
    "BEND_QUARTER" to stringResource(R.string.score_import_art_bend_quarter),
    "BEND_HALF_UP" to stringResource(R.string.score_import_art_bend_half),
    "BEND_UP_REL" to stringResource(R.string.score_import_art_bend_rel),
    "BEND_HOLD_UP" to stringResource(R.string.score_import_art_bend_hold),
    "PREBEND_REL" to stringResource(R.string.score_import_art_prebend_rel),
    "VIB_BEND_TAIL" to stringResource(R.string.score_import_art_vib_bend_tail),
    "TAP" to stringResource(R.string.score_import_art_tap),
    "TRILL" to stringResource(R.string.score_import_art_trill),
    "HARMONIC" to stringResource(R.string.score_import_art_harmonic),
    "PALM_MUTE" to stringResource(R.string.score_import_art_palm_mute),
    "LET_RING" to stringResource(R.string.score_import_art_let_ring),
    "DEAD_NOTE" to stringResource(R.string.score_import_art_dead)
)

private suspend fun readScoreText(context: Context, uri: Uri): String = withContext(Dispatchers.IO) {
    context.contentResolver.openInputStream(uri)?.use { input ->
        val output = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            if (output.size() + count > maxScoreFileBytes) throw IOException("Score file is too large")
            output.write(buffer, 0, count)
        }
        output.toString(Charsets.UTF_8.name())
    } ?: throw IOException("Unable to read selected score")
}

internal suspend fun recognizeScoreImage(
    context: Context,
    uri: Uri,
    preferredBpm: Int = 96
): ScoreImageRecognitionResult = recognizeScoreImages(context, listOf(uri), preferredBpm)

internal suspend fun recognizeScoreImages(
    context: Context,
    uris: List<Uri>,
    preferredBpm: Int = 96
): ScoreImageRecognitionResult = recognizeScoreSources(
    context = context,
    count = uris.size,
    preferredBpm = preferredBpm,
    loadImage = { index -> InputImage.fromFilePath(context, uris[index]) }
)

internal suspend fun recognizeScoreBitmap(context: Context, bitmap: Bitmap): String =
    recognizeScoreBitmapResult(context, bitmap).text

internal suspend fun recognizeScoreBitmapResult(
    context: Context,
    bitmap: Bitmap,
    preferredBpm: Int = 96
): ScoreImageRecognitionResult = recognizeScoreBitmapsResult(context, listOf(bitmap), preferredBpm)

internal suspend fun recognizeScoreBitmapsResult(
    context: Context,
    bitmaps: List<Bitmap>,
    preferredBpm: Int = 96
): ScoreImageRecognitionResult = recognizeScoreSources(
    context = context,
    count = bitmaps.size,
    preferredBpm = preferredBpm,
    loadImage = { index -> InputImage.fromBitmap(bitmaps[index], 0) }
)

private suspend fun recognizeScoreSources(
    context: Context,
    count: Int,
    preferredBpm: Int,
    loadImage: (Int) -> InputImage
): ScoreImageRecognitionResult = withContext(Dispatchers.IO) {
    require(count > 0) { "At least one score image is required" }
    ScoreRecognitionRuntime.initialize(context)
    val latin = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    try {
        if (count == 1) {
            val image = loadImage(0)
            val bitmap = image.bitmapInternal
            val layout = bitmap?.let(TablatureStaffDetector::detectWithLayout)
                ?: DetectedStaffLayout(emptyList(), emptyList())
            val recognized = latin.process(image).awaitResult()
            val width = (bitmap?.width ?: image.width).toFloat()
            val height = (bitmap?.height ?: image.height).toFloat()
            val key = ScorePageOrdering.extractPageKey(
                ScorePageCandidateInput(
                    originalIndex = 0,
                    pageWidth = width,
                    pageHeight = height,
                    staffSystems = layout.systems,
                    wholePageText = recognized.text,
                    lineTokens = ocrLines(recognized)
                )
            )
            return@withContext ScoreImageRecognitionResult(
                text = recognized.text,
                tablature = parseTabCandidate(
                    recognized = recognized,
                    bitmap = bitmap,
                    recognizer = latin,
                    staffLayout = layout,
                    preferredBpm = preferredBpm,
                    isLastPage = true
                )?.preview,
                pageCount = 1,
                pageNumbers = listOf(key.pageNumber)
            )
        }

        // Pass 1 (low-memory): collect whole-page OCR, staff layout, and margin OCR without retaining all Bitmaps
        data class ScannedScorePage(
            val layout: DetectedStaffLayout,
            val recognized: Text,
            val candidate: ScorePageCandidateInput
        )

        val scanned = (0 until count).map { index ->
            val image = loadImage(index)
            val bitmap = image.bitmapInternal
            val layout = bitmap?.let(TablatureStaffDetector::detectWithLayout)
                ?: DetectedStaffLayout(emptyList(), emptyList())
            val recognized = latin.process(image).awaitResult()
            val marginLines = bitmap?.let { recognizeMarginLineTokens(it, layout.systems, latin) }.orEmpty()
            val candidate = ScorePageCandidateInput(
                originalIndex = index,
                pageWidth = (bitmap?.width ?: image.width).toFloat(),
                pageHeight = (bitmap?.height ?: image.height).toFloat(),
                staffSystems = layout.systems,
                wholePageText = recognized.text,
                lineTokens = ocrLines(recognized),
                marginLineTokens = marginLines
            )
            ScannedScorePage(layout, recognized, candidate)
        }

        val orderedPairs = ScorePageOrdering.sortPages(scanned.map { it.candidate })
        val orderedPages = orderedPairs.map { (cand, key) -> scanned[cand.originalIndex] to key }
        val sharedBpm = orderedPages.firstNotNullOfOrNull { (page, _) -> detectedTempo(page.recognized.text) } ?: preferredBpm
        val sharedTimeSig = orderedPages.firstNotNullOfOrNull { (page, _) -> detectedTimeSignatureOrNull(page.recognized.text) } ?: (4 to 4)

        val parsedTabs = mutableListOf<TablatureImportPreview>()
        var carryChord: TablatureChordHint? = null
        orderedPages.forEachIndexed { pageIndex, (page, _) ->
            if (page.layout.systems.isEmpty()) return@forEachIndexed
            val reload = loadImage(page.candidate.originalIndex)
            val parsed = parseTabCandidate(
                recognized = page.recognized,
                bitmap = reload.bitmapInternal,
                recognizer = latin,
                staffLayout = page.layout,
                preferredBpm = sharedBpm,
                fallbackTimeSignature = sharedTimeSig,
                initialChord = carryChord,
                isLastPage = pageIndex == orderedPages.lastIndex
            )
            if (parsed != null) {
                parsedTabs += parsed.preview
                if (parsed.lastChord != null) carryChord = parsed.lastChord
            }
        }

        val mergedTab = parsedTabs.takeIf { it.isNotEmpty() }?.let {
            TablatureImageImporter.mergePages(it).getOrNull()
        }
        ScoreImageRecognitionResult(
            text = orderedPages.joinToString("\n\u000c\n") { (page, _) -> page.recognized.text },
            tablature = mergedTab,
            pageCount = orderedPages.size,
            pageNumbers = orderedPages.map { (_, key) -> key.pageNumber }
        )
    } finally {
        latin.close()
    }
}

internal data class ScoreImageRecognitionResult(
    val text: String,
    val tablature: TablatureImportPreview?,
    val pageCount: Int = 1,
    val pageNumbers: List<Int?> = emptyList()
)

private data class AnalyzedScoreLayout(
    val headerTokens: List<TablatureOcrToken>,
    val rawHeaderTokens: List<TablatureOcrToken>,
    val measureResults: List<AnalyzedMeasureResult>,
    val measureBoundsByNumber: Map<Int, Triple<TablatureStaffSystem, Float, Float>>
)

private data class ParsedTabPage(
    val preview: TablatureImportPreview,
    val lastChord: TablatureChordHint?
)

private suspend fun parseTabCandidate(
    recognized: Text,
    bitmap: Bitmap?,
    recognizer: TextRecognizer,
    staffLayout: DetectedStaffLayout,
    preferredBpm: Int,
    fallbackTimeSignature: Pair<Int, Int> = 4 to 4,
    initialChord: TablatureChordHint? = null,
    isLastPage: Boolean = false
): ParsedTabPage? {
    val staffSystems = staffLayout.systems
    if (staffSystems.isEmpty()) return null
    val bpm = detectedTempo(recognized.text) ?: preferredBpm
    val time = detectedTimeSignatureOrNull(recognized.text) ?: fallbackTimeSignature
    val wholePageTokens = tablatureTokens(recognized, staffSystems)
    val initialChords = initialChord?.let { listOf(it.copy(measure = 1, x = -1000f)) }.orEmpty()

    fun parse(
        tokens: List<TablatureOcrToken>,
        measureHints: List<TablatureMeasureHint> = emptyList(),
        techniqueHints: List<TablatureTechniqueHint> = emptyList(),
        chords: List<TablatureChordHint> = initialChords
    ) = TablatureImageImporter.parse(
        tokens = tokens,
        systems = staffSystems,
        bpm = bpm,
        timeSignatureNumerator = time.first,
        beatUnit = time.second,
        ticksPerBeat = 8,
        measureHints = measureHints,
        techniqueHints = techniqueHints,
        chords = chords
    ).getOrNull()

    if (bitmap == null) {
        return parse(wholePageTokens)?.let { ParsedTabPage(it, initialChord) }
    }

    val luma = TablatureStaffDetector.bitmapToLuma(bitmap)
    val analyzed = analyzeSystemsAndHeaders(bitmap, recognizer, staffLayout, luma)
    val chordDiagrams = analyzed.measureResults.flatMap { it.chordDiagrams }
    val chordHints = initialChords + resolveChordHints(bitmap, chordDiagrams, recognized, analyzed.rawHeaderTokens, recognizer)
    val vibrato = TablaturePixelAnalyzer.detectVibratoMarkers(luma, bitmap.width, bitmap.height, staffSystems, chordDiagrams)
    val noteTokens = recognizeSegmentedNoteTokens(
        bitmap = bitmap,
        recognizer = recognizer,
        measureResults = analyzed.measureResults,
        measureBoundsByNumber = analyzed.measureBoundsByNumber,
        wholePageTokens = wholePageTokens,
        vibrato = vibrato
    )
    val inlineTechniqueWords = wholePageTokens.filter { token ->
        token.text.any(Char::isLetter) && isHeaderTechniqueToken(token.text) &&
            analyzed.headerTokens.none { existing ->
                kotlin.math.abs(existing.left - token.left) < 12f &&
                    kotlin.math.abs(existing.top - token.top) < 12f
            }
    }

    val structuredTokens = noteTokens + analyzed.headerTokens + inlineTechniqueWords + vibrato
    val lastMeasure = analyzed.measureResults.lastOrNull()?.measure
    val measureHints = analyzed.measureResults.map { result ->
        val isTerminalBlankMeasure = isLastPage && result.measure == lastMeasure &&
            result.noteSlots.isEmpty() && result.techniqueHints.isEmpty() && result.chordDiagrams.isEmpty()
        if (isTerminalBlankMeasure) result.measureHint.copy(isConfirmedRest = true) else result.measureHint
    }
    val techniqueHints = analyzed.measureResults.flatMap { it.techniqueHints }

    val preview = parse(structuredTokens, measureHints, techniqueHints, chordHints)
        ?: parse(wholePageTokens + analyzed.headerTokens + vibrato, measureHints, techniqueHints, chordHints)
    return preview?.let { ParsedTabPage(it, chordHints.lastOrNull()) }
}

private suspend fun resolveChordHints(
    sourceBitmap: Bitmap,
    diagrams: List<AnalyzedChordDiagram>,
    recognized: Text,
    rawHeaderTokens: List<TablatureOcrToken>,
    recognizer: TextRecognizer
): List<TablatureChordHint> {
    if (diagrams.isEmpty()) return emptyList()
    val fretSlots = diagrams.mapNotNull { it.baseFretSlot }
    val fretBySlot = HashMap<AnalyzedNoteSlot, Int>()
    val wholePageDigits = ocrElements(recognized).filter { it.text.toIntOrNull() in 1..20 }

    for (batch in fretSlots.chunked(48)) {
        val sheet = SegmentedDigitsSheet(batch)
        try {
            val result = recognizer.process(InputImage.fromBitmap(sheet.bitmap, 0)).awaitResult()
            val (mapped, missed) = sheet.mapRecognizedElements(ocrSymbolsForSheet(result))
            mapped.forEach { tok ->
                val v = tok.text.toIntOrNull()?.takeIf { it in 1..20 } ?: return@forEach
                val owner = batch.minByOrNull { s ->
                    kotlin.math.abs((s.origLeft + s.origRight) / 2f - (tok.left + tok.right) / 2f) +
                        kotlin.math.abs((s.origTop + s.origBottom) / 2f - (tok.top + tok.bottom) / 2f)
                }
                if (owner != null) fretBySlot[owner] = v
            }
            for (slot in missed) {
                val rec = recoverMissedSlotToken(slot, recognizer, wholePageDigits)?.text?.toIntOrNull()
                if (rec != null && rec in 1..20) fretBySlot[slot] = rec
            }
        } finally {
            sheet.bitmap.recycle()
        }
    }

    val allLabels = (ocrElements(recognized) + rawHeaderTokens).distinctBy {
        "${it.text}@${it.left.toInt()},${it.top.toInt()}"
    }
    val initialLabels = HashMap<AnalyzedChordDiagram, String>()
    for (diagram in diagrams) {
        val width = (diagram.boxRight - diagram.boxLeft).coerceAtLeast(20f)
        val nearby = allLabels.filter { tok ->
            val cx = (tok.left + tok.right) / 2f
            val cy = (tok.top + tok.bottom) / 2f
            cx in (diagram.boxLeft - width * 0.45f)..(diagram.boxRight + width * 0.45f) &&
                cy in diagram.labelTop..(diagram.boxTop - 2f)
        }
        val combined = nearby
            .groupBy { tok -> ((tok.top + tok.bottom) / 2f / 12f).toInt() }
            .maxByOrNull { (_, rowTokens) -> rowTokens.maxOf { (it.top + it.bottom) / 2f } }
            ?.value
            ?.sortedBy { it.left }
            ?.joinToString("") { it.text.trim() }
            ?.let { raw -> Normalizer.normalize(raw, Normalizer.Form.NFKC) }
            ?.takeIf { it.any(Char::isLetter) }
        if (combined != null) initialLabels[diagram] = combined
    }

    val missingLabelDiagrams = diagrams.filter { it !in initialLabels }
    for (batch in missingLabelDiagrams.chunked(16)) {
        val sheet = SegmentedChordLabelsSheet(sourceBitmap, batch)
        try {
            val result = recognizer.process(InputImage.fromBitmap(sheet.bitmap, 0)).awaitResult()
            initialLabels.putAll(sheet.mapLabelsByDiagram(ocrElements(result)))
        } finally {
            sheet.bitmap.recycle()
        }
    }

    val openMidi = TuningCatalog.get(TuningPresetId.STANDARD).openMidiNotes
    val parenFretRegex = Regex("\\((\\d{1,2})\\)")
    val leadAccidentalRegex = Regex("^([#♯♭b])([A-Ga-g])(.*)$")
    val sharpOcrPrefixRegex = Regex("^([iIHtl1|])([GCFADgcfad])(.*)$")
    val resolvedShapeCache = HashMap<List<Int?>, Int>()

    return diagrams.map { diagram ->
        val combinedLabel = initialLabels[diagram]
        val labelFret = combinedLabel?.let { parenFretRegex.find(it)?.groupValues?.getOrNull(1)?.toIntOrNull() }
            ?.takeIf { it in 1..20 }
        val slotFret = diagram.baseFretSlot?.let { fretBySlot[it] }?.takeIf { it in 1..20 }

        val inferredBarreFret = if (labelFret == null && slotFret == null &&
            diagram.relativeFrets.any { it == 1 } && combinedLabel != null
        ) {
            val cleaned = parenFretRegex.replace(combinedLabel, "").trim()
            val normalizedChord = when {
                leadAccidentalRegex.matches(cleaned) -> leadAccidentalRegex.replace(cleaned) { m ->
                    "${m.groupValues[2]}${m.groupValues[1]}${m.groupValues[3]}"
                }
                diagram.baseFretSlot != null && sharpOcrPrefixRegex.matches(cleaned) ->
                    sharpOcrPrefixRegex.replace(cleaned) { m -> "${m.groupValues[2]}#${m.groupValues[3]}" }
                else -> cleaned
            }
            val rootSpec = ChordParser.parse(normalizedChord)?.root ?: ChordParser.parseNote(normalizedChord)?.first
            val rootStringIdx = diagram.relativeFrets.indexOfFirst { it == 1 }
            if (rootSpec != null && rootStringIdx in 0..1) {
                val rootPc = rootSpec.pitchClass.value
                val openPc = ((openMidi[rootStringIdx] % 12) + 12) % 12
                val delta = (rootPc - openPc + 12) % 12
                if (delta == 0) 12 else delta
            } else null
        } else null

        val cachedUnnumberedBarre = if (labelFret == null && slotFret == null && inferredBarreFret == null &&
            diagram.baseFretSlot == null && diagram.relativeFrets.none { it == 0 } && diagram.relativeFrets.any { it == 1 }
        ) {
            resolvedShapeCache[diagram.relativeFrets]
        } else null

        val baseFret = labelFret ?: slotFret ?: inferredBarreFret ?: cachedUnnumberedBarre ?: 1
        if (diagram.baseFretSlot == null && (labelFret != null || inferredBarreFret != null)) {
            resolvedShapeCache.putIfAbsent(diagram.relativeFrets, baseFret)
        }
        val mappedFrets = diagram.relativeFrets.map { rel ->
            when (rel) {
                null -> null
                0 -> 0
                else -> (baseFret + rel - 1).coerceIn(1, 24)
            }
        }
        TablatureChordHint(
            measure = diagram.measure,
            x = diagram.startX,
            name = combinedLabel,
            stringFrets = mappedFrets
        )
    }
}

private suspend fun analyzeSystemsAndHeaders(
    bitmap: Bitmap,
    recognizer: TextRecognizer,
    staffLayout: DetectedStaffLayout,
    luma: IntArray
): AnalyzedScoreLayout {
    val headerTokens = mutableListOf<TablatureOcrToken>()
    val rawHeaderTokens = mutableListOf<TablatureOcrToken>()
    val measureResults = mutableListOf<AnalyzedMeasureResult>()
    val measureBoundsByNumber = HashMap<Int, Triple<TablatureStaffSystem, Float, Float>>()
    var measureNumber = 0

    staffLayout.systems.forEachIndexed { sIdx, system ->
        val ceilingY = staffLayout.headerCeilingsY.getOrElse(sIdx) { 0f }
        val header = TablatureHeaderImage(bitmap, system, ceilingY)
        try {
            val result = recognizer.process(InputImage.fromBitmap(header.bitmap, 0)).awaitResult()
            val located = ocrElements(result).map(header::locate)
            rawHeaderTokens += located
            headerTokens += located.filter { isHeaderTechniqueToken(it.text) }
        } finally {
            header.bitmap.recycle()
        }
        val bounds = system.measureBoundariesX.zipWithNext()
        bounds.forEachIndexed { bIdx, (left, right) ->
            measureNumber++
            measureBoundsByNumber[measureNumber] = Triple(system, left, right)
            measureResults += TablaturePixelAnalyzer.analyzeMeasure(
                luma = luma,
                width = bitmap.width,
                height = bitmap.height,
                system = system,
                measureNumber = measureNumber,
                leftBoundary = left,
                rightBoundary = right,
                isFirstInSystem = bIdx == 0,
                isLastInSystem = bIdx == bounds.lastIndex,
                headerCeilingY = ceilingY
            )
        }
    }

    val microHeaderSlots = measureResults.flatMap { it.headerSlots }
    val microHeaderTokens = mutableListOf<TablatureOcrToken>()
    for (batch in microHeaderSlots.chunked(32)) {
        val sheet = SegmentedHeaderSheet(batch)
        try {
            val result = recognizer.process(InputImage.fromBitmap(sheet.bitmap, 0)).awaitResult()
            microHeaderTokens += sheet.mapRecognizedElements(ocrElements(result))
                .filter { isHeaderTechniqueToken(it.text) }
        } finally {
            sheet.bitmap.recycle()
        }
    }
    microHeaderTokens.forEach { micro ->
        val microCx = (micro.left + micro.right) / 2f
        val overlaps = headerTokens.any { existing ->
            val existCx = (existing.left + existing.right) / 2f
            kotlin.math.abs(existCx - microCx) <= 12f && kotlin.math.abs(existing.top - micro.top) <= 14f
        }
        if (!overlaps) headerTokens += micro
    }
    return AnalyzedScoreLayout(headerTokens, rawHeaderTokens, measureResults, measureBoundsByNumber)
}

private suspend fun recognizeSegmentedNoteTokens(
    bitmap: Bitmap,
    recognizer: TextRecognizer,
    measureResults: List<AnalyzedMeasureResult>,
    measureBoundsByNumber: Map<Int, Triple<TablatureStaffSystem, Float, Float>>,
    wholePageTokens: List<TablatureOcrToken>,
    vibrato: List<TablatureOcrToken>
): List<TablatureOcrToken> {
    val allSlots = measureResults.flatMap { it.noteSlots }
    val (preclassifiedSlots, ocrSlots) = allSlots.partition { it.preclassifiedText != null }
    val mappedFretTokens = mutableListOf<TablatureOcrToken>()
    preclassifiedSlots.forEach { slot ->
        mappedFretTokens += TablatureOcrToken(
            text = slot.preclassifiedText!!,
            left = slot.origLeft,
            top = slot.origTop,
            right = slot.origRight,
            bottom = slot.origBottom
        )
    }
    val missedSlots = mutableListOf<AnalyzedNoteSlot>()

    for (batch in ocrSlots.chunked(48)) {
        val sheet = SegmentedDigitsSheet(batch)
        try {
            val result = recognizer.process(InputImage.fromBitmap(sheet.bitmap, 0)).awaitResult()
            val (mapped, missed) = sheet.mapRecognizedElements(ocrSymbolsForSheet(result))
            mappedFretTokens += mapped
            missedSlots += missed
        } finally {
            sheet.bitmap.recycle()
        }
    }

    val wholePageDigits = wholePageTokens.filter { it.text.toIntOrNull() in 0..24 }
    for (slot in missedSlots) {
        recoverMissedSlotToken(slot, recognizer, wholePageDigits)?.let { mappedFretTokens += it }
    }

    val tokensByMeasure = HashMap<Int, MutableList<TablatureOcrToken>>()
    mappedFretTokens.forEach { tok ->
        val cx = (tok.left + tok.right) / 2f
        val cy = (tok.top + tok.bottom) / 2f
        val ownerMeasure = measureBoundsByNumber.entries.firstOrNull { (_, entry) ->
            val (sys, left, right) = entry
            val spacing = (sys.stringLineY.last() - sys.stringLineY.first()) / 5f
            cx >= left && cx <= right &&
                cy >= sys.stringLineY.first() - spacing && cy <= sys.stringLineY.last() + spacing
        }?.key
        if (ownerMeasure != null) {
            tokensByMeasure.getOrPut(ownerMeasure) { mutableListOf() }.add(tok)
        }
    }

    val fallbackTokens = mutableListOf<TablatureOcrToken>()
    for (res in measureResults) {
        if (tokensByMeasure[res.measure].orEmpty().isNotEmpty() || res.measureHint.isConfirmedRest) continue
        val (system, left, right) = measureBoundsByNumber[res.measure] ?: continue
        fallbackTokens += recoverEmptyMeasureTokens(bitmap, recognizer, system, left, right, vibrato)
    }
    return mappedFretTokens + fallbackTokens
}

private suspend fun recoverMissedSlotToken(
    slot: AnalyzedNoteSlot,
    recognizer: TextRecognizer,
    wholePageDigits: List<TablatureOcrToken>
): TablatureOcrToken? {
    suspend fun recognizeIsolated(smooth: Boolean): String? {
        val isolated = SegmentedDigitsSheet.buildIsolatedSlotBitmap(slot, smooth = smooth)
        return try {
            val result = recognizer.process(InputImage.fromBitmap(isolated, 0)).awaitResult()
            SegmentedDigitsSheet.normalizeDigitText(result.text).toIntOrNull()?.takeIf { it in 0..24 }?.toString()
        } finally {
            isolated.recycle()
        }
    }
    suspend fun recognizeAnchored(): String? {
        val (anchored, slotLeft, slotRight) = SegmentedDigitsSheet.buildAnchoredSlotBitmap(slot)
        return try {
            val result = recognizer.process(InputImage.fromBitmap(anchored, 0)).awaitResult()
            val inside = ocrSymbolsForSheet(result).filter { tok ->
                val cx = (tok.left + tok.right) / 2f
                cx in (slotLeft - 6f)..(slotRight + 6f)
            }.joinToString("") { it.text }
            SegmentedDigitsSheet.normalizeDigitText(inside).toIntOrNull()?.takeIf { it in 0..24 }?.toString()
        } finally {
            anchored.recycle()
        }
    }
    val fret = recognizeIsolated(smooth = false)
        ?: recognizeAnchored()
        ?: recognizeIsolated(smooth = true)
        ?: wholePageDigits.firstOrNull { digit ->
        val dCx = (digit.left + digit.right) / 2f
        val dCy = (digit.top + digit.bottom) / 2f
        val sCx = (slot.origLeft + slot.origRight) / 2f
        val sCy = (slot.origTop + slot.origBottom) / 2f
        val spanW = maxOf(10f, (slot.origRight - slot.origLeft) * 0.85f)
        val spanH = maxOf(10f, (slot.origBottom - slot.origTop) * 0.85f)
        kotlin.math.abs(dCx - sCx) <= spanW && kotlin.math.abs(dCy - sCy) <= spanH
    }?.text
    return fret?.let {
        TablatureOcrToken(it, slot.origLeft, slot.origTop, slot.origRight, slot.origBottom)
    }
}

private suspend fun recoverEmptyMeasureTokens(
    bitmap: Bitmap,
    recognizer: TextRecognizer,
    system: TablatureStaffSystem,
    left: Float,
    right: Float,
    vibrato: List<TablatureOcrToken>
): List<TablatureOcrToken> {
    val crop = TablatureMeasureImage(bitmap, system, left, right)
    try {
        val retry = recognizer.process(InputImage.fromBitmap(crop.bitmap, 0)).awaitResult()
        val recovered = ocrElements(retry).mapNotNull(crop::locate).mapNotNull(::normalizeRecoveredFret)
            .toMutableList()
        if (recovered.size > 1) {
            for (string in system.stringLineY.indices) {
                val row = crop.isolateString(string)
                try {
                    val result = recognizer.process(InputImage.fromBitmap(row, 0)).awaitResult()
                    val extra = ocrElements(result).mapNotNull { crop.locateString(it, string) }
                        .mapNotNull(::normalizeRecoveredFret)
                    recovered += extra.filter { candidate ->
                        recovered.none { it.top == candidate.top &&
                            it.left < candidate.right && it.right > candidate.left }
                    }
                } finally {
                    row.recycle()
                }
            }
        }
        return if (recovered.isNotEmpty()) recovered else recoverVibratoNote(recognizer, bitmap, system, left, right, vibrato)
    } finally {
        crop.bitmap.recycle()
    }
}

private suspend fun recoverVibratoNote(
    recognizer: TextRecognizer,
    bitmap: Bitmap,
    system: TablatureStaffSystem,
    left: Float,
    right: Float,
    vibrato: List<TablatureOcrToken>
): List<TablatureOcrToken> = buildList {
    val spacing = (system.stringLineY.last() - system.stringLineY.first()) / 5f
    val top = system.stringLineY.first()
    val marker = vibrato.firstOrNull { it.left in left..right && it.top in (top - 5f * spacing)..top }
        ?: return@buildList
    for (y in system.stringLineY) {
        val digit = vibratoDigitImage(bitmap, marker.left, y, spacing)
        try {
            val result = recognizer.process(InputImage.fromBitmap(digit, 0)).awaitResult()
            val text = Normalizer.normalize(result.text.trim(), Normalizer.Form.NFKC)
                .trim('(', ')', ' ', '[', ']')
            if (text.toIntOrNull() in 0..24) {
                add(TablatureOcrToken(text, marker.left - 1, y - 1, marker.left + 1, y + 1))
            }
        } finally {
            digit.recycle()
        }
    }
}

private fun normalizeRecoveredFret(token: TablatureOcrToken): TablatureOcrToken? {
    val text = Normalizer.normalize(token.text, Normalizer.Form.NFKC)
    return token.copy(text = text).takeIf { text.any(Char::isDigit) }
}

private suspend fun recognizeMarginLineTokens(
    bitmap: Bitmap,
    systems: List<TablatureStaffSystem>,
    recognizer: TextRecognizer
): List<ScorePageLineToken> {
    if (bitmap.width < 120 || bitmap.height < 120) return emptyList()
    val bands = buildList {
        val topH = (bitmap.height * 0.13f).toInt().coerceIn(32, bitmap.height)
        add(0 to topH)
        val staffBot = systems.lastOrNull()?.let { sys ->
            val sp = ((sys.stringLineY.last() - sys.stringLineY.first()) / 5f).coerceAtLeast(8f)
            (sys.stringLineY.last() + sp * 1.4f).toInt()
        }
        val botStart = maxOf((bitmap.height * 0.80f).toInt(), staffBot ?: (bitmap.height * 0.84f).toInt())
            .coerceIn(0, bitmap.height - 24)
        add(botStart to bitmap.height)
    }
    val out = mutableListOf<ScorePageLineToken>()
    val scale = 2
    for ((y0, y1) in bands) {
        val bandH = y1 - y0
        if (bandH <= 8) continue
        val strip = Bitmap.createBitmap(bitmap.width * scale, bandH * scale, Bitmap.Config.ARGB_8888)
        try {
            Canvas(strip).apply {
                drawColor(Color.WHITE)
                drawBitmap(
                    bitmap,
                    Rect(0, y0, bitmap.width, y1),
                    Rect(0, 0, strip.width, strip.height),
                    null
                )
            }
            val result = recognizer.process(InputImage.fromBitmap(strip, 0)).awaitResult()
            out += ocrLines(result).map { line ->
                line.copy(
                    left = line.left / scale,
                    top = y0 + line.top / scale,
                    right = line.right / scale,
                    bottom = y0 + line.bottom / scale
                )
            }
        } finally {
            strip.recycle()
        }
    }
    return out
}

private fun ocrLines(recognized: Text): List<ScorePageLineToken> =
    recognized.textBlocks.flatMap { block ->
        block.lines.mapNotNull { line ->
            val box = line.boundingBox ?: return@mapNotNull null
            ScorePageLineToken(
                text = line.text,
                left = box.left.toFloat(),
                top = box.top.toFloat(),
                right = box.right.toFloat(),
                bottom = box.bottom.toFloat(),
                elementCount = line.elements.size.coerceAtLeast(1)
            )
        }
    }

private fun isHeaderTechniqueToken(raw: String): Boolean {
    val norm = Normalizer.normalize(raw.trim(), Normalizer.Form.NFKC)
    if (norm.isEmpty()) return false
    if (norm == "1/2" || norm == "1/4") return true
    return norm.none(Char::isDigit)
}

private fun ocrSymbolsForSheet(recognized: Text): List<TablatureOcrToken> =
    recognized.textBlocks.flatMap { block ->
        block.lines.flatMap { line ->
            line.elements.flatMap { element ->
                val syms = element.symbols
                if (syms.isEmpty()) {
                    listOfNotNull(element.boundingBox?.let { box ->
                        TablatureOcrToken(
                            element.text, box.left.toFloat(), box.top.toFloat(),
                            box.right.toFloat(), box.bottom.toFloat()
                        )
                    })
                } else {
                    syms.mapNotNull { sym ->
                        val box = sym.boundingBox ?: return@mapNotNull null
                        TablatureOcrToken(
                            sym.text, box.left.toFloat(), box.top.toFloat(),
                            box.right.toFloat(), box.bottom.toFloat()
                        )
                    }
                }
            }
        }
    }.sortedBy { it.left }

private fun ocrElements(recognized: Text): List<TablatureOcrToken> =
    recognized.textBlocks.flatMap { block ->
        block.lines.flatMap { line ->
            line.elements.mapNotNull { element ->
                val box = element.boundingBox ?: return@mapNotNull null
                TablatureOcrToken(
                    element.text, box.left.toFloat(), box.top.toFloat(),
                    box.right.toFloat(), box.bottom.toFloat()
                )
            }
        }
    }

private fun tablatureTokens(
    recognized: Text,
    systems: List<TablatureStaffSystem>
): List<TablatureOcrToken> {
    val elements = recognized.textBlocks.flatMap { it.lines }.flatMap { it.elements }
    val rawTokens = elements.flatMapIndexed { elementIndex, element ->
        element.symbols.mapIndexedNotNull { index, symbol ->
            val box = symbol.boundingBox ?: return@mapIndexedNotNull null
            val token = TablatureOcrToken(symbol.text, box.left.toFloat(), box.top.toFloat(),
                box.right.toFloat(), box.bottom.toFloat())
            LocatedSymbol(token, elementIndex, index)
        }
    }
    val numericSymbols = rawTokens.filter { it.token.text.matches(singleDigit) }
    val mergedNumbers = mutableListOf<TablatureOcrToken>()
    systems.forEach { system ->
        val spacing = system.stringLineY.zipWithNext { upper, lower -> lower - upper }
            .filter { it > 0f }
            .average()
            .toFloat()
        system.stringLineY.forEach { lineY ->
            val row = numericSymbols.filter { token ->
                kotlin.math.abs((token.token.top + token.token.bottom) / 2f - lineY) <= spacing * 0.48f
            }.sortedBy { it.token.left }
            var index = 0
            while (index < row.size) {
                val symbol = row[index++]
                val current = symbol.token
                val following = row.getOrNull(index)
                if (following != null) {
                    val next = following.token
                    val gap = next.left - current.right
                    val sameElement = following.elementIndex == symbol.elementIndex
                    val consecutive = sameElement && following.symbolIndex == symbol.symbolIndex + 1
                    val maximumGap = spacing * if (consecutive) 0.42f else 0.15f
                    val canJoin = !sameElement || consecutive
                    val combined = current.text + next.text
                    val sameHeight = kotlin.math.abs(next.top + next.bottom - current.top - current.bottom) <= spacing * 0.5f
                    if (canJoin && gap in -spacing * 0.2f..maximumGap && sameHeight && combined.toIntOrNull() in 10..24) {
                        mergedNumbers += current.copy(
                            text = combined,
                            right = next.right,
                            top = minOf(current.top, next.top),
                            bottom = maxOf(current.bottom, next.bottom)
                        )
                        index++
                        continue
                    }
                }
                mergedNumbers += current
            }
        }
    }
    val fallbackElements = elements.filter { it.symbols.isEmpty() }.mapNotNull { element ->
        val box = element.boundingBox ?: return@mapNotNull null
        TablatureOcrToken(element.text, box.left.toFloat(), box.top.toFloat(), box.right.toFloat(), box.bottom.toFloat())
    }
    val techniqueWords = ocrElements(recognized).filter { token -> !token.text.any(Char::isDigit) }
    val inlineMarks = rawTokens.map { it.token }.filter { it.text == "/" || it.text == "~" }
    return (fallbackElements + mergedNumbers + techniqueWords + inlineMarks).distinct()
}

private val singleDigit = Regex("[0-9]")

private data class LocatedSymbol(val token: TablatureOcrToken, val elementIndex: Int, val symbolIndex: Int)

private fun detectedTempo(text: String): Int? =
    Regex("(?:=|♩)\\s*(\\d{2,3})").find(text)?.groupValues?.getOrNull(1)?.toIntOrNull()
        ?.takeIf { it in 40..240 }

private fun detectedTimeSignatureOrNull(text: String): Pair<Int, Int>? {
    val match = Regex("(?<!\\d)([1-9]|1[0-6])\\s*/\\s*(2|4|8|16)(?!\\d)").find(text)
    return match?.groupValues?.getOrNull(1)?.toIntOrNull()?.let { numerator ->
        match.groupValues.getOrNull(2)?.toIntOrNull()?.let { denominator -> numerator to denominator }
    }
}

private fun detectedTimeSignature(text: String): Pair<Int, Int> =
    detectedTimeSignatureOrNull(text) ?: (4 to 4)

private suspend fun <T> Task<T>.awaitResult(): T =
    suspendCancellableCoroutine { continuation ->
        addOnSuccessListener { value ->
            if (continuation.isActive) continuation.resumeWith(Result.success(value))
        }
        addOnFailureListener { failure ->
            if (continuation.isActive) continuation.resumeWith(Result.failure(failure))
        }
        addOnCanceledListener {
            if (continuation.isActive) continuation.cancel()
        }
    }
