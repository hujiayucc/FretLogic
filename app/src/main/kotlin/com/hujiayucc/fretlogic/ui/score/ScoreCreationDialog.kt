package com.hujiayucc.fretlogic.ui.score

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import com.hujiayucc.fretlogic.ui.settings.ScoreApiSettings
import com.hujiayucc.fretlogic.ui.shared.LocalWorkbenchPageActive
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.hujiayucc.fretlogic.R
import com.hujiayucc.fretlogic.application.AppContainer
import com.hujiayucc.fretlogic.core.score.ConvertedScore
import com.hujiayucc.fretlogic.core.score.MissingScoreApiConfig
import com.hujiayucc.fretlogic.core.score.R as ScoreR
import com.hujiayucc.fretlogic.core.score.ScoreHttpException
import com.hujiayucc.fretlogic.core.score.ScoreFailureDiagnostic
import com.hujiayucc.fretlogic.core.score.ScoreIssue
import com.hujiayucc.fretlogic.core.score.ScoreCheckpoint
import com.hujiayucc.fretlogic.core.score.ScoreCheckpointOperation
import com.hujiayucc.fretlogic.core.score.ScoreCheckpointConfigurationChanged
import com.hujiayucc.fretlogic.core.score.ScoreCheckpointInputUnavailable
import com.hujiayucc.fretlogic.core.score.scoreFailureDiagnostic
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.SocketTimeoutException

@Composable
internal fun ScoreCreationDialog(
    container: AppContainer,
    defaultBpm: Int,
    key: String,
    onCreated: (com.hujiayucc.fretlogic.core.theory.codec.TablatureScore) -> Unit,
    dismiss: () -> Unit
) {
    val pageActive = LocalWorkbenchPageActive.current
    val scope = rememberCoroutineScope()
    val output = remember { ScoreStreamOutput() }
    var prompt by rememberSaveable { mutableStateOf("") }
    var generation by remember { mutableStateOf<Job?>(null) }
    var issue by remember { mutableStateOf<ScoreIssue?>(null) }
    var diagnostic by remember { mutableStateOf<ScoreFailureDiagnostic?>(null) }
    var pendingCheckpoint by remember { mutableStateOf<ScoreCheckpoint?>(null) }
    var checkpointCompatible by remember { mutableStateOf(false) }
    var checkpointRefresh by remember { mutableIntStateOf(0) }
    var aiSettings by rememberSaveable { mutableStateOf(false) }
    val busy = generation != null

    LaunchedEffect(generation, issue?.reason, checkpointRefresh) {
        val checkpoint = withContext(Dispatchers.IO) {
            container.scoreConverter.pendingCheckpoints()
                .firstOrNull { it.operation == ScoreCheckpointOperation.CREATE }
        }
        pendingCheckpoint = checkpoint
        checkpointCompatible = checkpoint?.let {
            withContext(Dispatchers.IO) { container.scoreConverter.canResume(it) }
        } ?: false
    }

    LaunchedEffect(pageActive) {
        if (!pageActive) dismiss()
    }

    fun startCreation() {
        if (busy || prompt.isBlank()) return
        issue = null
        diagnostic = null
        val requestText = prompt.trim()
        generation = scope.launch {
            try {
                val result = container.scoreConverter.createTablature(
                    prompt = requestText,
                    defaultBpm = defaultBpm,
                    key = key,
                    qualities = container.library.customChordQualities,
                    onStage = output::update,
                    onOutput = output::append,
                    onRetry = output::retry
                )
                val tab = result.preview.score
                onCreated(tab)
                dismiss()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                val mappedIssue = when (failure) {
                    is MissingScoreApiConfig -> ScoreIssue(ScoreR.string.ai_missing)
                    is ScoreHttpException -> ScoreIssue(ScoreR.string.ai_http_error, failure.status)
                    is ScoreIssue -> failure
                    is SocketTimeoutException -> ScoreIssue(ScoreR.string.ai_issue_timeout)
                    is IOException -> ScoreIssue(ScoreR.string.ai_issue_network)
                    else -> ScoreIssue(R.string.ai_failed)
                }
                issue = mappedIssue
                val protocol = runCatching { container.scoreApiStore.read()?.resolvedProtocol() }.getOrNull()
                diagnostic = scoreFailureDiagnostic(failure, output.snapshot().stage, protocol)
            } finally {
                generation = null
            }
        }
    }

    fun resumeCreation(checkpoint: ScoreCheckpoint) {
        if (busy || !checkpointCompatible) return
        issue = null
        diagnostic = null
        generation = scope.launch {
            try {
                val result = container.scoreConverter.resumeCreation(
                    checkpoint.id, output::update, output::append, output::retry
                )
                onCreated(result.preview.score)
                checkpointRefresh++
                dismiss()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                val mappedIssue = when (failure) {
                    is ScoreCheckpointConfigurationChanged -> ScoreIssue(R.string.ai_checkpoint_config_changed)
                    is ScoreCheckpointInputUnavailable -> ScoreIssue(R.string.ai_checkpoint_unavailable)
                    is MissingScoreApiConfig -> ScoreIssue(ScoreR.string.ai_missing)
                    is ScoreHttpException -> ScoreIssue(ScoreR.string.ai_http_error, failure.status)
                    is ScoreIssue -> failure
                    is SocketTimeoutException -> ScoreIssue(ScoreR.string.ai_issue_timeout)
                    is IOException -> ScoreIssue(ScoreR.string.ai_issue_network)
                    else -> ScoreIssue(R.string.ai_failed)
                }
                issue = mappedIssue
                val protocol = runCatching { container.scoreApiStore.read()?.resolvedProtocol() }.getOrNull()
                diagnostic = scoreFailureDiagnostic(failure, output.snapshot().stage, protocol)
            } finally {
                generation = null
                checkpointRefresh++
            }
        }
    }

    if (pageActive) AlertDialog(
        modifier = Modifier.imePadding(),
        properties = DialogProperties(decorFitsSystemWindows = false),
        onDismissRequest = { if (!busy && !aiSettings) dismiss() },
        title = { Text(stringResource(R.string.ai_create_title)) },
        text = {
            Column(
                Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(stringResource(R.string.ai_create_disclosure), style = MaterialTheme.typography.bodySmall)
                pendingCheckpoint?.let { checkpoint ->
                    Text(stringResource(R.string.ai_checkpoint_create), style = MaterialTheme.typography.titleSmall)
                    Text(
                        stringResource(R.string.ai_saved_progress, checkpoint.completedPageJson.count { it.isNotBlank() },
                            checkpoint.pageCount, checkpoint.partialResponse.length),
                        style = MaterialTheme.typography.bodySmall
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(
                            onClick = { resumeCreation(checkpoint) },
                            enabled = !busy && !aiSettings && checkpointCompatible
                        ) { Text(stringResource(R.string.ai_checkpoint_resume)) }
                        TextButton(
                            onClick = {
                                scope.launch(Dispatchers.IO) {
                                    container.scoreConverter.discardCheckpoint(checkpoint.id)
                                    checkpointRefresh++
                                }
                            },
                            enabled = !busy
                        ) { Text(stringResource(R.string.ai_checkpoint_discard)) }
                    }
                    if (!checkpointCompatible) {
                        Text(stringResource(R.string.ai_checkpoint_config_changed),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error)
                    }
                }
                ScoreApiSettings(container, aiSettings, enabled = !busy) { expanded ->
                    aiSettings = expanded
                    if (!expanded) checkpointRefresh++
                }
                OutlinedTextField(
                    value = prompt,
                    onValueChange = { prompt = it },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !busy,
                    minLines = 3,
                    maxLines = 6,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    label = { Text(stringResource(R.string.ai_create_prompt)) }
                )
                if (busy || issue != null) {
                    ScoreStreamPreview(
                        output,
                        receiving = busy,
                        issue = issue,
                        repairing = false,
                        diagnostic = diagnostic
                    )
                }
            }
        },
        confirmButton = {
            if (!aiSettings) TextButton(::startCreation, enabled = !busy && prompt.isNotBlank()) {
                Text(stringResource(R.string.ai_create_button))
            }
        },
        dismissButton = {
            if (!aiSettings) TextButton({
                if (busy) {
                    generation?.cancel()
                    issue = ScoreIssue(ScoreR.string.ai_cancelled)
                } else dismiss()
            }) {
                Text(stringResource(if (busy) R.string.ai_cancel else R.string.label_cancel))
            }
        }
    )
}
