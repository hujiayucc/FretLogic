package com.hujiayucc.fretlogic.ui.score

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import com.hujiayucc.fretlogic.ui.settings.ScoreApiSettingsDialog
import com.hujiayucc.fretlogic.ui.shared.LocalWorkbenchPageActive
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import com.hujiayucc.fretlogic.R
import com.hujiayucc.fretlogic.application.AppContainer
import com.hujiayucc.fretlogic.core.score.ConvertedScore
import com.hujiayucc.fretlogic.core.score.MissingScoreApiConfig
import com.hujiayucc.fretlogic.core.score.R as ScoreR
import com.hujiayucc.fretlogic.core.score.ScoreHttpException
import com.hujiayucc.fretlogic.core.score.ScoreIssue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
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
    var aiSettings by rememberSaveable { mutableStateOf(false) }
    val busy = generation != null

    LaunchedEffect(pageActive) {
        if (!pageActive) dismiss()
    }

    fun startCreation() {
        if (busy || prompt.isBlank()) return
        issue = null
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
                val tab = (result as ConvertedScore.Tab).preview.score
                onCreated(tab)
                dismiss()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                issue = when (failure) {
                    is MissingScoreApiConfig -> ScoreIssue(ScoreR.string.ai_missing)
                    is ScoreHttpException -> ScoreIssue(ScoreR.string.ai_http_error, failure.status)
                    is ScoreIssue -> failure
                    is SocketTimeoutException -> ScoreIssue(ScoreR.string.ai_issue_timeout)
                    is IOException -> ScoreIssue(ScoreR.string.ai_issue_network)
                    else -> ScoreIssue(R.string.ai_failed)
                }
            } finally {
                generation = null
            }
        }
    }

    if (pageActive && aiSettings) ScoreApiSettingsDialog(container) { aiSettings = false }
    if (pageActive) AlertDialog(
        onDismissRequest = { if (!busy) dismiss() },
        title = { Text(stringResource(R.string.ai_create_title)) },
        text = {
            Column(
                Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(stringResource(R.string.ai_create_disclosure), style = MaterialTheme.typography.bodySmall)
                TextButton({ aiSettings = true }, enabled = !busy) {
                    Text(stringResource(R.string.ai_settings))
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
                    ScoreStreamPreview(output, receiving = busy, issue = issue, repairing = false)
                }
            }
        },
        confirmButton = {
            TextButton(::startCreation, enabled = !busy && prompt.isNotBlank()) {
                Text(stringResource(R.string.ai_create_button))
            }
        },
        dismissButton = {
            TextButton({ if (busy) generation?.cancel() else dismiss() }) {
                Text(stringResource(if (busy) R.string.ai_cancel else R.string.label_cancel))
            }
        }
    )
}
