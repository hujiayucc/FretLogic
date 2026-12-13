package com.hujiayucc.fretlogic.ui.transcribe

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.hujiayucc.fretlogic.R
import com.hujiayucc.fretlogic.core.transcribe.separate.SeparationMemoryRisk
import com.hujiayucc.fretlogic.core.transcribe.separate.StemModelDescriptor
import com.hujiayucc.fretlogic.transcribe.TranscribePipelineFactory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

internal class StemTransfer {
    var enabled by mutableStateOf(false)
    var job by mutableStateOf<Job?>(null)
    var installed by mutableStateOf(false)
}

@Composable
@OptIn(ExperimentalLayoutApi::class)
internal fun StemTransfer.ModelControls(busy: Boolean, reportError: (String?) -> Unit) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    val stemModelManager = remember(context) { TranscribePipelineFactory.createStemModelManager(context) }
    val memoryRisk = remember(context) {
        TranscribePipelineFactory.createSeparator(context).use { it.checkMemoryRisk() }
    }
    var stemModelRefreshKey by remember { mutableIntStateOf(0) }
    val hasModel = remember(stemModelRefreshKey) { stemModelManager.isDefaultModelInstalled() }
    androidx.compose.runtime.SideEffect { installed = hasModel }
    val stemSizeBytes = remember(stemModelRefreshKey) { stemModelManager.installedDefaultSizeBytes() }
    var showStemDownloadForm by remember { mutableStateOf(false) }
    var stemUrlText by remember { mutableStateOf("") }
    var stemShaText by remember { mutableStateOf("") }
    var stemTransferProgress by remember { mutableFloatStateOf(0f) }
    val modelFilePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null && job == null) {
            reportError(null)
            job = scope.launch {
                try {
                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                        requireNotNull(context.contentResolver.openInputStream(uri)).use { stream ->
                            stemModelManager.importLocalModel(stream)
                        }
                    }
                    stemModelRefreshKey++
                    this@ModelControls.enabled = true
                } catch (ce: CancellationException) {
                    throw ce
                } catch (t: Throwable) {
                    reportError(t.message ?: resources.getString(R.string.transcribe_error_generic))
                } finally {
                    job = null
                }
            }
        }
    }

    val isDownloadingStem = job != null
    HorizontalDivider()

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = stringResource(R.string.transcribe_stem_separation),
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.bodyMedium
        )
        Switch(
            checked = this@ModelControls.enabled,
            onCheckedChange = { this@ModelControls.enabled = it },
            enabled = !busy && installed
        )
    }
    if (this@ModelControls.enabled && memoryRisk == SeparationMemoryRisk.LOW_MEMORY_WARN) {
        Text(
            text = stringResource(R.string.transcribe_stem_low_memory_warn),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error
        )
    }
    Text(
        text = if (installed) {
            stringResource(R.string.transcribe_stem_installed, stemSizeBytes / (1024f * 1024f))
        } else {
            stringResource(R.string.transcribe_stem_missing)
        },
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        TextButton(
            enabled = !busy,
            onClick = { modelFilePicker.launch(arrayOf("*/*")) }
        ) {
            Text(stringResource(R.string.transcribe_stem_import))
        }
        TextButton(
            enabled = !busy,
            onClick = { showStemDownloadForm = !showStemDownloadForm }
        ) {
            Text(stringResource(R.string.transcribe_stem_download))
        }
        if (installed) {
            TextButton(
                enabled = !busy,
                onClick = {
                    job = scope.launch {
                        try {
                            stemModelManager.clearDefaultModel()
                            stemModelRefreshKey++
                            this@ModelControls.enabled = false
                        } finally {
                            job = null
                        }
                    }
                }
            ) {
                Text(
                    stringResource(R.string.transcribe_stem_clear),
                    color = MaterialTheme.colorScheme.error
                )
            }
        }
    }
    if (showStemDownloadForm) {
        Text(
            text = stringResource(R.string.transcribe_stem_presets),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            FilterChip(
                selected = stemUrlText.trim() == StemModelDescriptor.OFFICIAL_GITHUB_URL,
                onClick = {
                    stemUrlText = StemModelDescriptor.OFFICIAL_GITHUB_URL
                    stemShaText = StemModelDescriptor.OFFICIAL_MODEL_SHA256
                },
                enabled = !busy,
                label = { Text(stringResource(R.string.transcribe_stem_preset_github)) }
            )
            FilterChip(
                selected = stemUrlText.trim() == StemModelDescriptor.OFFICIAL_OSS_URL,
                onClick = {
                    stemUrlText = StemModelDescriptor.OFFICIAL_OSS_URL
                    stemShaText = StemModelDescriptor.OFFICIAL_MODEL_SHA256
                },
                enabled = !busy,
                label = { Text(stringResource(R.string.transcribe_stem_preset_oss)) }
            )
        }
        OutlinedTextField(
            value = stemUrlText,
            onValueChange = { stemUrlText = it },
            enabled = !busy,
            singleLine = true,
            label = { Text(stringResource(R.string.transcribe_stem_download_url_hint)) },
            modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
            value = stemShaText,
            onValueChange = { stemShaText = it },
            enabled = !busy,
            singleLine = true,
            label = { Text(stringResource(R.string.transcribe_stem_sha256_hint)) },
            modifier = Modifier.fillMaxWidth()
        )
        TextButton(
            enabled = !busy && stemUrlText.trim().startsWith("https://"),
            onClick = {
                reportError(null)
                stemTransferProgress = 0f
                val trimmedSha = stemShaText.trim()
                val desc = StemModelDescriptor(
                    downloadUrl = stemUrlText.trim(),
                    expectedSha256 = trimmedSha,
                    expectedBytes = if (trimmedSha.equals(StemModelDescriptor.OFFICIAL_MODEL_SHA256, ignoreCase = true)) {
                        StemModelDescriptor.OFFICIAL_MODEL_BYTES
                    } else {
                        0L
                    }
                )
                job = scope.launch {
                    try {
                        stemModelManager.downloadAndVerify(desc) { downloaded, total ->
                            stemTransferProgress = if (total > 0L) {
                                (downloaded.toFloat() / total.toFloat()).coerceIn(0f, 1f)
                            } else 0f
                        }
                        stemModelRefreshKey++
                        showStemDownloadForm = false
                        this@ModelControls.enabled = true
                    } catch (ce: CancellationException) {
                        throw ce
                    } catch (t: Throwable) {
                        reportError(t.message ?: resources.getString(R.string.transcribe_error_generic))
                    } finally {
                        job = null
                    }
                }
            }
        ) {
            Text(stringResource(R.string.transcribe_stem_download))
        }
    }
    if (isDownloadingStem) {
        LinearProgressIndicator(
            progress = { stemTransferProgress.coerceIn(0f, 1f) },
            modifier = Modifier.fillMaxWidth()
        )
        Text(
            text = stringResource(
                R.string.transcribe_stem_downloading,
                (stemTransferProgress * 100).toInt()
            ),
            style = MaterialTheme.typography.bodySmall
        )
    }
}
