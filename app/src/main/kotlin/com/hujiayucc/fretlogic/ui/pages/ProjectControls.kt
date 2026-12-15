package com.hujiayucc.fretlogic.ui.pages

import android.content.Intent
import android.media.MediaMetadataRetriever
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.*
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import com.hujiayucc.fretlogic.R
import com.hujiayucc.fretlogic.application.AppContainer
import androidx.compose.runtime.saveable.rememberSaveable
import com.hujiayucc.fretlogic.workbench.*
import java.io.File
import kotlinx.coroutines.*

internal class ProjectControls(
    val open: () -> Unit, val save: () -> Unit, val replace: (Replacement) -> Unit,
    val status: @Composable () -> Unit
)

@Composable
internal fun rememberProjectControls(
    container: AppContainer, editor: ScoreEditorViewModel, exports: ScoreExportViewModel, input: () -> ExportInput,
    active: Boolean, reset: () -> Unit, consumeTranscription: (java.util.UUID) -> Unit
): ProjectControls {
    val context = LocalContext.current
    val resources by rememberUpdatedState(LocalResources.current)
    val resolver = context.contentResolver
    val scope = rememberCoroutineScope()
    val store = container.autosave
    val status by store.status.collectAsState()
    val state by editor.state.collectAsState()
    val doc = state.document
    val pending = exports.pending
    val options = exports.phase == ExportPhase.OPTIONS
    var clip by rememberSaveable { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    fun runIo(error: Int, task: suspend () -> Unit) {
        if (busy) return
        busy = true
        scope.launch {
            try { task() }
            catch (e: CancellationException) { throw e }
            catch (e: MissingChord) {
                Toast.makeText(context, resources.getString(R.string.project_missing_chord, e.symbol.take(64)), Toast.LENGTH_LONG).show()
            }
            catch (_: Exception) { Toast.makeText(context, error, Toast.LENGTH_LONG).show() }
            finally { busy = false }
        }
    }
    fun apply(next: Replacement) {
        reset()
        if (next.imported != null) editor.importDocument(next.imported, container)
        else {
            editor.replace(next.document)
            next.metadata?.let { editor.linkDraft(container, it, next.config) }
        }
        next.transcriptionId?.let(consumeTranscription)
    }
    fun replace(next: Replacement) {
        if (editor.doc.content == ScoreContent.Blank) apply(next) else exports.stage(next)
    }
    fun cancelReplacement() = exports.stage(null)
    LaunchedEffect(active, exports.savedForReplacement) {
        val saved = exports.savedForReplacement ?: return@LaunchedEffect
        if (active) {
            if (saved.revision == state.revision && saved.doc.copy(startBar = doc.startBar) == doc) {
                exports.takeReplacement()?.let(::apply)
            } else exports.stage(exports.pending)
        }
    }
    val picker = rememberLauncherForActivityResult(OpenDocument()) { uri ->
        if (uri != null) runIo(R.string.project_invalid) {
            val next = withContext(Dispatchers.IO) {
                requireNotNull(resolver.openInputStream(uri)).use { ScoreProject.read(context, it, container.library.customChordQualities) }
            }
            val staged = next.draft?.raw?.takeIf { it.sourceUri.isNotBlank() }?.let {
                File(context.noBackupFilesDir, "score-work/clip-${it.cacheId}.wav")
            }
            replace(Replacement(next, stagedClip = staged))
        }
    }
    val source = rememberLauncherForActivityResult(OpenDocument()) { uri ->
        if (uri != null) runIo(R.string.project_invalid) {
            val draft = requireNotNull(doc.draft)
            withContext(Dispatchers.IO) {
                val reader = MediaMetadataRetriever()
                try {
                    reader.setDataSource(context, uri)
                    val length = requireNotNull(reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)).toLong()
                    require(length + 150 >= (draft.originalStart + draft.raw.durationSec) * 1000)
                    require(reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO) == "yes")
                } finally { reader.release() }
                resolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            if (editor.doc.draft === draft) editor.relink(uri.toString())
        }
    }
    val damaged = rememberLauncherForActivityResult(CreateDocument("application/json")) { uri ->
        if (uri != null) runIo(R.string.score_export_failed) {
            withContext(Dispatchers.IO) {
                requireNotNull(resolver.openOutputStream(uri, "wt")).use { out ->
                    File(context.noBackupFilesDir, "score-work/current.json").inputStream().use { it.copyTo(out) }
                }
            }
        }
    }
    fun saveProject() {
        clip = false
        exports.start(input(), ExportKind.PROJECT, editor.state.value.audioAvailability == AudioAvailability.AVAILABLE)
    }
    if (active) {
        if (status == SaveStatus.RESTORE || status == SaveStatus.DAMAGED) {
            val broken = status == SaveStatus.DAMAGED
            AlertDialog(onDismissRequest = {},
                text = { Text(stringResource(if (broken) R.string.project_damaged else R.string.project_resume)) },
                confirmButton = { TextButton({
                    if (broken) damaged.launch("recovery.json") else store.restore()
                }) { Text(stringResource(if (broken) R.string.recovery_export else R.string.project_continue)) } },
                dismissButton = { TextButton(store::discard) { Text(stringResource(R.string.project_discard)) } })
        }
        if (options) AlertDialog(onDismissRequest = { exports.cancel() },
            text = { Row { Checkbox(clip, { clip = it }); Text(stringResource(R.string.project_clip)) } },
            confirmButton = { TextButton({ exports.confirm(clip) }) {
                Text(stringResource(R.string.project_save))
            } }, dismissButton = { TextButton({ exports.cancel() }) { Text(stringResource(R.string.label_cancel)) } })
        else if (pending != null && !busy && !exports.busy && exports.savedForReplacement == null) AlertDialog(onDismissRequest = ::cancelReplacement,
            text = { Text(stringResource(R.string.project_replace)) },
            confirmButton = { TextButton(::saveProject) { Text(stringResource(R.string.project_save)) } },
            dismissButton = { Column {
                TextButton({ exports.takeReplacement()?.let(::apply) }) { Text(stringResource(R.string.project_discard)) }
                TextButton(::cancelReplacement) { Text(stringResource(R.string.label_cancel)) }
            } })
        if (busy || status == SaveStatus.LOADING) AlertDialog(onDismissRequest = {},
            confirmButton = {}, text = { LinearProgressIndicator() })
    }
    return ProjectControls({ picker.launch(arrayOf("*/*")) }, ::saveProject, ::replace) {
        val label = when (status) {
            SaveStatus.PENDING -> R.string.project_pending
            SaveStatus.SAVED -> R.string.project_done
            SaveStatus.FAILED -> R.string.project_failed
            else -> null
        }
        if (label != null) Text(stringResource(label), style = MaterialTheme.typography.labelSmall)
        if (state.missingRaw) Text(stringResource(R.string.project_raw_missing))
        if (state.audioAvailability == AudioAvailability.UNAVAILABLE) {
            Text(stringResource(R.string.project_audio_unavailable))
            TextButton(editor::retrySource) { Text(stringResource(R.string.recovery_retry)) }
        }
        if (doc.draft != null && state.audioAvailability in setOf(AudioAvailability.UNAVAILABLE, AudioAvailability.UNLINKED)) TextButton({ source.launch(arrayOf("audio/*")) }) {
            Text(stringResource(R.string.project_relink))
        }
    }
}
