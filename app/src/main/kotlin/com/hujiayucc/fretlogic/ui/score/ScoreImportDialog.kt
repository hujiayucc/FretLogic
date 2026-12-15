package com.hujiayucc.fretlogic.ui.score

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.hujiayucc.fretlogic.R
import com.hujiayucc.fretlogic.ui.shared.instrumentFretLimits
import com.hujiayucc.fretlogic.application.AppContainer
import com.hujiayucc.fretlogic.core.score.ConvertedScore
import com.hujiayucc.fretlogic.core.score.MissingScoreApiConfig
import com.hujiayucc.fretlogic.core.score.R as ScoreR
import com.hujiayucc.fretlogic.core.score.ScoreConverter
import com.hujiayucc.fretlogic.core.score.ScoreCheckpoint
import com.hujiayucc.fretlogic.core.score.ScoreCheckpointOperation
import com.hujiayucc.fretlogic.core.score.ScoreCheckpointConfigurationChanged
import com.hujiayucc.fretlogic.core.score.ScoreCheckpointInputUnavailable
import com.hujiayucc.fretlogic.core.score.ScoreFailureDiagnostic
import com.hujiayucc.fretlogic.core.score.ScoreHttpException
import com.hujiayucc.fretlogic.core.score.ScoreIssue
import com.hujiayucc.fretlogic.core.score.ScoreSource
import com.hujiayucc.fretlogic.core.score.ScoreStage
import com.hujiayucc.fretlogic.core.score.scoreFailureDiagnostic
import com.hujiayucc.fretlogic.core.score.prepareScorePage
import com.hujiayucc.fretlogic.core.theory.codec.ChordSheetImportPreview
import com.hujiayucc.fretlogic.core.theory.codec.ChordSheetTextImporter
import com.hujiayucc.fretlogic.core.theory.codec.ImportedScoreDocument
import com.hujiayucc.fretlogic.core.theory.codec.ScoreDocumentCodec
import com.hujiayucc.fretlogic.core.theory.codec.ScoreInstrument
import com.hujiayucc.fretlogic.core.theory.codec.TablatureImportPreview
import com.hujiayucc.fretlogic.core.theory.codec.TablatureScore
import com.hujiayucc.fretlogic.core.theory.codec.TablatureScoreEvent
import com.hujiayucc.fretlogic.core.theory.codec.TablaturePosition
import com.hujiayucc.fretlogic.core.theory.model.Progression
import com.hujiayucc.fretlogic.core.theory.model.ScaleMode
import com.hujiayucc.fretlogic.data.ScoreImportMode
import com.hujiayucc.fretlogic.ui.settings.ScoreApiSettings
import com.hujiayucc.fretlogic.ui.shared.LocalWorkbenchPageActive
import com.hujiayucc.fretlogic.ui.shared.OptionMenu
import com.hujiayucc.fretlogic.ui.shared.keyRoots
import com.hujiayucc.fretlogic.ui.shared.modeLabels
import com.hujiayucc.fretlogic.ui.shared.rememberRetainedState
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val maxScoreTextLength = 200_000

private data class BeforeScoreRepair(
    val text: String,
    val tab: TablatureImportPreview?,
    val events: List<TablatureScoreEvent>,
    val reviewStructure: Boolean
)

private class ScoreImportRetainedState {
    val document = mutableStateOf<ImportedScoreDocument?>(null)
    val convertedPreview = mutableStateOf<ChordSheetImportPreview?>(null)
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
    converter: ScoreConverter = container.scoreConverter,
    onImportDocument: ((ImportedScoreDocument) -> Unit)? = null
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
    val needsConversion = direct && !converted && retained.document.value == null
    val needsRepair = repairing && !converted
    var keyIndex by rememberSaveable { mutableIntStateOf(keyRoots.indexOf(session.keyRoot).coerceAtLeast(0)) }
    var modeIndex by rememberSaveable { mutableIntStateOf(session.mode.ordinal) }
    var imageUris by rememberSaveable(stateSaver = uriListSaver) { mutableStateOf<List<Uri>>(emptyList()) }
    var imageSelection by rememberSaveable { mutableIntStateOf(0) }
    var includeRepairImages by remember(imageSelection, importMode) { mutableStateOf(false) }
    var importedPageCount by rememberSaveable { mutableIntStateOf(1) }
    var processing by remember { mutableStateOf(false) }
    var error by rememberSaveable { mutableIntStateOf(0) }
    var tablaturePreview by retained.tablaturePreview
    var tablatureEvents by retained.tablatureEvents
    var importedDocument by retained.document
    var convertedPreview by retained.convertedPreview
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
    val parsedPreview = if (needsConversion || chordText.isBlank() || tablaturePreview != null) null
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
    val preview = convertedPreview ?: parsedPreview
    var conversion by remember { mutableStateOf<Job?>(null) }
    var stream by remember { mutableStateOf(ScoreStreamOutput()) }
    var aiSettings by rememberSaveable { mutableStateOf(false) }
    var issue by remember { mutableStateOf<ScoreIssue?>(null) }
    var diagnostic by remember { mutableStateOf<ScoreFailureDiagnostic?>(null) }
    var checkpointList by remember { mutableStateOf<List<ScoreCheckpoint>>(emptyList()) }
    var checkpointCompatibility by remember { mutableStateOf<Map<String, Boolean>>(emptyMap()) }
    var checkpointRefresh by remember { mutableIntStateOf(0) }
    val busy = processing || conversion != null

    LaunchedEffect(conversion, issue?.reason, checkpointRefresh) {
        try {
            val saved = withContext(Dispatchers.IO) {
                converter.pendingCheckpoints().filter {
                    it.operation == ScoreCheckpointOperation.TRANSCRIBE ||
                        it.operation == ScoreCheckpointOperation.REPAIR
                }
            }
            val compatible = withContext(Dispatchers.IO) {
                saved.associate { it.id to converter.canResume(it) }
            }
            checkpointList = saved
            checkpointCompatibility = compatible
        } catch (_: Exception) {
            checkpointList = emptyList()
            checkpointCompatibility = emptyMap()
        }
    }

    fun resetPreview() {
        converted = false
        beforeRepair = null
        changedPositions = emptyList()
        draft = sourceText
        tablaturePreview = null
        tablatureEvents = emptyList()
        importedDocument = null
        convertedPreview = null
        importedPageCount = 1
        error = 0
        issue = null
        diagnostic = null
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
            diagnostic = null
            error = 0
        }
        container.updatePreferences { it.copy(scoreImportMode = next) }
    }

    val canImport = if (tablaturePreview != null) reviewedTab != null && (tablatureEvents.isNotEmpty() || importedDocument is ImportedScoreDocument.Tablature) else preview != null
    fun commitDraft() {
        val document = importedDocument
        if (tablaturePreview != null) {
            val score = reviewedTab ?: return
            if (document is ImportedScoreDocument.Tablature && onImportDocument != null) {
                val preview = tablaturePreview ?: document.preview
                onImportDocument(document.copy(score = score, preview = preview.copy(score = score)))
            } else importTab(score)
        } else {
            val progression = preview?.progression ?: return
            if (document is ImportedScoreDocument.ChordSheet && onImportDocument != null) {
                onImportDocument(document.copy(progression = progression))
            } else import(progression)
        }
        closeDialog()
    }

    suspend fun acceptConvertedResult(result: ConvertedScore?) {
        when (result) {
            is ConvertedScore.Tab -> {
                showTab(result.preview)
                importedDocument = ImportedScoreDocument.Tablature(
                    result.preview.score,
                    result.preview,
                    instrument = result.instrument
                )
            }
            is ConvertedScore.Chords -> {
                var start = 0
                val generatedDraft = result.pageEnds.ifEmpty { listOf(result.symbols.size) }.joinToString("\n\u000c\n") { end ->
                    result.symbols.subList(start, end).joinToString(" | ").also { start = end }
                }
                draft = generatedDraft
                result.progression?.let { progression ->
                    importedDocument = ImportedScoreDocument.ChordSheet(
                        progression,
                        result.bpm ?: container.preferences.bpm,
                        result.instrument
                    )
                }
                convertedPreview = result.progression?.let {
                    ChordSheetImportPreview(it, it.bars.size, 0, false)
                } ?: withContext(Dispatchers.Default) {
                    ChordSheetTextImporter.parse(generatedDraft, keyRoot, mode, customQualities).getOrNull()
                }
            }
            null -> Unit
        }
    }

    fun startConversion() {
        val uris = imageUris
        val sendReferences = repairing && includeRepairImages && uris.isNotEmpty()
        val tab = tablaturePreview
        val baseline = if (repairing) BeforeScoreRepair(draft, tab, tablatureEvents, preview?.requiresStructureReview == true) else null
        error = 0
        issue = null
        diagnostic = null
        val output = ScoreStreamOutput()
        stream = output
        val job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                val result = if (baseline != null) {
                    val input = if (tab != null) {
                        ConvertedScore.Tab(
                            tab.copy(score = requireNotNull(reviewedTab)),
                            importedDocument?.instrument ?: ScoreInstrument()
                        )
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
                    val references = if (sendReferences) ScoreSource.Images.prepared(uris.size) { index ->
                        prepareScorePage(context, uris[index])
                    } else null
                    val repaired = converter.repair(
                        input, customQualities, output::update, output::append, output::retry,
                        referenceImages = references
                    )
                    beforeRepair = baseline
                    changedPositions = repaired.changedPositions
                    repaired.score.takeIf { repaired.changedPositions.isNotEmpty() }
                } else {
                    val source = if (uris.isEmpty()) ScoreSource.Text(sourceText)
                        else ScoreSource.Images.prepared(uris.size) { index -> prepareScorePage(context, uris[index]) }
                    converter.convert(source, container.preferences.bpm, "${keyRoot.displayName()} ${mode.name}",
                        customQualities, output::update, output::append, output::retry)
                }
                acceptConvertedResult(result)
                if (direct) importedPageCount = uris.size.coerceAtLeast(1)
                converted = true
                stream = ScoreStreamOutput()
            } catch (failure: Exception) {
                ensureActive()
                val mappedIssue = when (failure) {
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
                issue = mappedIssue
                val protocol = runCatching { container.scoreApiStore.read()?.resolvedProtocol() }.getOrNull()
                diagnostic = scoreFailureDiagnostic(failure, output.stage, protocol)
            } finally {
                if (conversion === coroutineContext[Job]) conversion = null
            }
        }
        conversion = job
        job.start()
    }

    fun resumeCheckpoint(checkpoint: ScoreCheckpoint) {
        if (busy || checkpointCompatibility[checkpoint.id] != true) return
        val targetMode = when (checkpoint.operation) {
            ScoreCheckpointOperation.TRANSCRIBE -> ScoreImportMode.TRANSCRIBE
            ScoreCheckpointOperation.REPAIR -> ScoreImportMode.REPAIR
            ScoreCheckpointOperation.CREATE -> return
        }
        if (targetMode != importMode) setMode(targetMode)
        imageUris = emptyList()
        includeRepairImages = false
        converted = false
        beforeRepair = null
        changedPositions = emptyList()
        tablaturePreview = null
        tablatureEvents = emptyList()
        importedDocument = null
        convertedPreview = null
        error = 0
        issue = null
        diagnostic = null
        val output = ScoreStreamOutput()
        stream = output
        val job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                when (checkpoint.operation) {
                    ScoreCheckpointOperation.TRANSCRIBE -> {
                        val result = converter.resumeConversion(
                            checkpoint.id, output::update, output::append, output::retry
                        )
                        acceptConvertedResult(result)
                        importedPageCount = checkpoint.pageCount
                    }
                    ScoreCheckpointOperation.REPAIR -> {
                        val repaired = converter.resumeRepair(
                            checkpoint.id, output::update, output::append, output::retry
                        )
                        val original = repaired.originalScore ?: throw ScoreCheckpointInputUnavailable()
                        when (original) {
                            is ConvertedScore.Tab -> {
                                val baseline = original.preview.score.withEditedEvents(original.preview.score.events)
                                    .getOrThrow()
                                val preview = original.preview.copy(score = baseline)
                                beforeRepair = BeforeScoreRepair(
                                    draft, preview,
                                    preview.score.events.flatMap { event -> event.notes.map { event.copy(notes = listOf(it)) } },
                                    false
                                )
                                importedDocument = ImportedScoreDocument.Tablature(
                                    preview.score, preview, instrument = original.instrument
                                )
                                showTab(preview)
                            }
                            is ConvertedScore.Chords -> {
                                var start = 0
                                val baselineText = original.pageEnds.ifEmpty { listOf(original.symbols.size) }
                                    .joinToString("\n\u000c\n") { end ->
                                        original.symbols.subList(start, end).joinToString(" | ").also { start = end }
                                    }
                                beforeRepair = BeforeScoreRepair(baselineText, null, emptyList(), false)
                                draft = baselineText
                                importedDocument = null
                                convertedPreview = original.progression?.let {
                                    ChordSheetImportPreview(it, it.bars.size, 0, false)
                                } ?: withContext(Dispatchers.Default) {
                                    ChordSheetTextImporter.parse(baselineText, keyRoot, mode, customQualities).getOrNull()
                                }
                                original.progression?.let {
                                    importedDocument = ImportedScoreDocument.ChordSheet(it, original.bpm ?: container.preferences.bpm,
                                        original.instrument)
                                }
                            }
                        }
                        changedPositions = repaired.changedPositions
                        if (repaired.changedPositions.isNotEmpty()) acceptConvertedResult(repaired.score)
                    }
                    ScoreCheckpointOperation.CREATE -> Unit
                }
                converted = true
                checkpointRefresh++
                stream = ScoreStreamOutput()
            } catch (failure: Exception) {
                ensureActive()
                val mappedIssue = when (failure) {
                    is CancellationException -> throw failure
                    is ScoreCheckpointConfigurationChanged -> ScoreIssue(R.string.ai_checkpoint_config_changed)
                    is ScoreCheckpointInputUnavailable -> ScoreIssue(R.string.ai_checkpoint_unavailable)
                    is MissingScoreApiConfig -> ScoreIssue(ScoreR.string.ai_missing)
                    is ScoreHttpException -> ScoreIssue(ScoreR.string.ai_http_error, failure.status)
                    is ScoreIssue -> failure
                    is java.net.SocketTimeoutException -> ScoreIssue(ScoreR.string.ai_issue_timeout)
                    is IOException -> ScoreIssue(ScoreR.string.ai_issue_network)
                    else -> ScoreIssue(R.string.ai_failed)
                }
                issue = mappedIssue
                val protocol = runCatching { container.scoreApiStore.read()?.resolvedProtocol() }.getOrNull()
                diagnostic = scoreFailureDiagnostic(failure, output.snapshot().stage, protocol)
                checkpointRefresh++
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
                val (isScore, parsed) = withContext(Dispatchers.Default) {
                    val isScore = ScoreDocumentCodec.looksLikeScoreJson(text)
                    isScore to if (isScore) ScoreDocumentCodec.decode(text, customQualities).getOrNull() else null
                }
                require(isScore || text.length <= maxScoreTextLength)
                imageUris = emptyList()
                sourceText = text
                resetPreview()
                if (isScore) {
                    val decoded = parsed
                    importedDocument = decoded
                    when (decoded) {
                        is ImportedScoreDocument.Tablature -> {
                            showTab(decoded.preview)
                        }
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

    if (pageActive) {
        AlertDialog(
            modifier = Modifier.imePadding(),
            properties = DialogProperties(decorFitsSystemWindows = false),
            onDismissRequest = { if (!busy && !aiSettings) closeDialog() },
            title = { Text(stringResource(R.string.score_import_title)) },
            text = {
                Column(
                    Modifier.fillMaxWidth().heightIn(max = 520.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (conversion != null || issue != null) {
                        ScoreStreamPreview(
                            stream,
                            receiving = conversion != null,
                            issue = issue,
                            repairing = repairing,
                            diagnostic = diagnostic
                        )
                    }
                    if (conversion == null) {
                        checkpointList.forEach { checkpoint ->
                            val compatible = checkpointCompatibility[checkpoint.id] == true
                            val label = when (checkpoint.operation) {
                                ScoreCheckpointOperation.TRANSCRIBE -> R.string.ai_checkpoint_transcribe
                                ScoreCheckpointOperation.REPAIR -> R.string.ai_checkpoint_repair
                                ScoreCheckpointOperation.CREATE -> R.string.ai_checkpoint_create
                            }
                            Column(
                                Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Text(stringResource(label), style = MaterialTheme.typography.titleSmall)
                                if (checkpoint.operation == ScoreCheckpointOperation.REPAIR && checkpoint.imageAssetCount > 0) {
                                    Text(stringResource(R.string.ai_repair_images_notice), style = MaterialTheme.typography.bodySmall)
                                }
                                Text(
                                    stringResource(R.string.ai_saved_progress, checkpoint.savedPageCount,
                                        checkpoint.pageCount, checkpoint.currentReplyLength),
                                    style = MaterialTheme.typography.bodySmall
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    TextButton(
                                        onClick = { resumeCheckpoint(checkpoint) },
                                        enabled = !busy && !aiSettings && compatible
                                    ) { Text(stringResource(R.string.ai_checkpoint_resume)) }
                                    TextButton(
                                        onClick = {
                                            scope.launch(Dispatchers.IO) {
                                                converter.discardCheckpoint(checkpoint.id)
                                                checkpointRefresh++
                                            }
                                        },
                                        enabled = !busy
                                    ) { Text(stringResource(R.string.ai_checkpoint_discard)) }
                                }
                                if (!compatible) {
                                    Text(
                                        stringResource(R.string.ai_checkpoint_config_changed),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.error
                                    )
                                }
                            }
                        }
                        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            for (option in ScoreImportMode.entries) {
                                val label = when (option) {
                                    ScoreImportMode.LOCAL -> R.string.score_mode_local
                                    ScoreImportMode.TRANSCRIBE -> R.string.ai_transcribe
                                    ScoreImportMode.REPAIR -> R.string.ai_repair
                                }
                                FilterChip(selected = importMode == option, onClick = { setMode(option) },
                                    enabled = !busy && !aiSettings, label = { Text(stringResource(label)) })
                            }
                        }
                        if (importMode == ScoreImportMode.LOCAL) Text(stringResource(R.string.score_import_supported))
                        else {
                            Text(stringResource(if (repairing) R.string.ai_repair_disclosure else R.string.ai_disclosure),
                                style = MaterialTheme.typography.bodySmall)
                            if (needsRepair && imageUris.isNotEmpty()) {
                                FilterChip(
                                    selected = includeRepairImages,
                                    onClick = { includeRepairImages = !includeRepairImages },
                                    enabled = !busy,
                                    label = { Text(stringResource(R.string.ai_repair_images)) }
                                )
                                if (includeRepairImages) {
                                    Text(stringResource(R.string.ai_repair_images_notice), style = MaterialTheme.typography.bodySmall)
                                }
                            }
                            ScoreApiSettings(container, aiSettings, enabled = !busy) { expanded ->
                                aiSettings = expanded
                                if (!expanded) checkpointRefresh++
                            }
                        }
                        if (converted && direct) Text(stringResource(R.string.ai_applied))
                        if (needsRepair && canImport) TextButton(::commitDraft, enabled = !busy && !aiSettings) {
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
                                        convertedPreview = null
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
                                    pluralStringResource(R.plurals.score_import_pages_merged, importedPageCount, importedPageCount),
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
                                    importedDocument = null
                                    convertedPreview = null
                                    draft = value.take(maxScoreTextLength)
                                    if (!converted && imageUris.isEmpty()) sourceText = draft
                                    issue = null
                                    diagnostic = null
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
                                    pluralStringResource(R.plurals.score_import_pages_merged, importedPageCount, importedPageCount),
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
                                measureFretLimits = original.instrumentFretLimits(importedDocument?.instrument?.capo ?: container.preferences.capo),
                                maximumFret = (container.preferences.soundBank.maxPlayableFret - (importedDocument?.instrument?.capo ?: container.preferences.capo))
                                    .coerceAtLeast(0),
                                onEventChanged = { index, event ->
                                    fun TablatureScoreEvent.at() = TablaturePosition(measure, startTick, notes.single().stringNumber)
                                    val before = tablatureEvents[index]
                                    val previous = before.at()
                                    val next = event.at()
                                    val oldArt = before.notes.single().art
                                    val newArt = event.notes.single().art
                                    if ((previous != next || oldArt != newArt) && original.techniqueSpans.isNotEmpty()) {
                                        val spans = original.techniqueSpans.mapNotNull { span ->
                                            when {
                                                span.end == previous && oldArt != newArt -> null
                                                span.start == previous.copy(stringNumber = null) && span.art == oldArt ->
                                                    if (oldArt == newArt) span.copy(start = next.copy(stringNumber = null)) else null
                                                else -> span.remap { if (it == previous) next else it }
                                            }
                                        }
                                        tablaturePreview = tab.copy(score = original.copy(techniqueSpans = spans))
                                    }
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
                if (!aiSettings) TextButton(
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
                if (!aiSettings) TextButton(onClick = {
                    if (conversion != null) {
                        conversion?.cancel()
                        issue = ScoreIssue(ScoreR.string.ai_cancelled)
                        diagnostic = null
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
