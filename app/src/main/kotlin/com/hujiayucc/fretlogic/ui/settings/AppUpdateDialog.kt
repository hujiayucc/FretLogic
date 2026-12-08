package com.hujiayucc.fretlogic.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.hujiayucc.fretlogic.BuildConfig
import com.hujiayucc.fretlogic.R
import com.hujiayucc.fretlogic.application.AppContainer
import com.hujiayucc.fretlogic.data.AppUpdateCheckResult
import com.hujiayucc.fretlogic.data.AppUpdateChecker
import com.hujiayucc.fretlogic.data.AppUpdateEndpoints
import com.hujiayucc.fretlogic.data.UpdateSource
import com.hujiayucc.fretlogic.data.formatApkSize
import com.hujiayucc.fretlogic.data.formatPublishedTimestamp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal fun updateSourceLabelRes(source: UpdateSource): Int = when (source) {
    UpdateSource.WEBSITE -> R.string.update_source_website
    UpdateSource.GITHUB -> R.string.update_source_github
}

@Composable
internal fun updateSourceOptions(): List<String> =
    UpdateSource.entries.map { stringResource(updateSourceLabelRes(it)) }

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AppUpdateDialog(container: AppContainer, dismiss: () -> Unit) {
    val resources = LocalResources.current
    val localeTag = resources.configuration.locales[0]?.toLanguageTag().orEmpty()
    val checker = remember(localeTag) { AppUpdateChecker(preferredLocaleTag = localeTag) }
    val uriHandler = LocalUriHandler.current
    val selectedSource = container.preferences.updateSource
    var checkRequestId by rememberSaveable { mutableIntStateOf(0) }
    var checking by remember { mutableStateOf(true) }
    var result by remember { mutableStateOf<AppUpdateCheckResult?>(null) }
    var errorDetail by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(selectedSource, checkRequestId, localeTag) {
        checking = true
        result = null
        errorDetail = null
        try {
            result = withContext(Dispatchers.IO) { checker.checkForUpdate(selectedSource) }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            errorDetail = error.message?.takeIf(String::isNotBlank) ?: error::class.simpleName.orEmpty()
        } finally {
            checking = false
        }
    }

    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text(stringResource(R.string.update_dialog_title)) },
        text = {
            Column(
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = 440.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    stringResource(
                        R.string.update_current_version,
                        BuildConfig.VERSION_NAME,
                        BuildConfig.VERSION_CODE
                    ),
                    style = MaterialTheme.typography.bodyMedium
                )
                Text(
                    stringResource(R.string.label_update_source),
                    style = MaterialTheme.typography.labelLarge
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    UpdateSource.entries.forEach { source ->
                        val active = source == selectedSource
                        FilterChip(
                            selected = active,
                            onClick = {
                                if (source != selectedSource) {
                                    container.updatePreferences { p -> p.copy(updateSource = source) }
                                } else if (!checking) {
                                    checkRequestId++
                                }
                            },
                            label = { Text(stringResource(updateSourceLabelRes(source))) }
                        )
                    }
                }
                Text(
                    stringResource(R.string.update_privacy_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                HorizontalDivider()
                when {
                    checking -> {
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                        Text(
                            stringResource(
                                R.string.update_checking,
                                stringResource(updateSourceLabelRes(selectedSource))
                            ),
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                    errorDetail != null -> {
                        Text(
                            stringResource(R.string.update_failed),
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodyMedium
                        )
                        errorDetail?.takeIf(String::isNotBlank)?.let { detail ->
                            Text(
                                stringResource(R.string.update_failed_detail, detail),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    result != null -> {
                        val current = checkNotNull(result)
                        val info = current.info
                        val releaseLinkLabel = stringResource(
                            if (info.source == UpdateSource.WEBSITE) R.string.update_open_website
                            else R.string.update_open_github
                        )
                        val headline = if (current.updateAvailable) {
                            stringResource(R.string.update_available_title, info.versionName)
                        } else {
                            stringResource(R.string.update_up_to_date, BuildConfig.VERSION_NAME)
                        }
                        Text(
                            headline,
                            style = if (current.updateAvailable) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            stringResource(R.string.update_latest_tag, info.tag),
                            style = MaterialTheme.typography.bodySmall
                        )
                        formatPublishedTimestamp(info.publishedAt)?.let { published ->
                            Text(
                                stringResource(R.string.update_published_at, published),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (current.updateAvailable) {
                            current.preferredAsset?.let { asset ->
                                val sizeText = formatApkSize(asset.sizeBytes)
                                val meta = listOf(asset.arch, sizeText).filter { it.isNotEmpty() }.joinToString(" · ")
                                Text(
                                    stringResource(R.string.update_recommended_apk, asset.fileName, meta),
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                            info.releaseNotes?.let { notes ->
                                Text(
                                    stringResource(R.string.update_release_notes),
                                    style = MaterialTheme.typography.labelLarge
                                )
                                Text(
                                    notes,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 8,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                val ossUrl = current.preferredAsset?.ossUrl
                                val githubUrl = current.preferredAsset?.githubUrl
                                fun openUriSafely(url: String) {
                                    try { uriHandler.openUri(url) } catch (_: Exception) {}
                                }
                                if (ossUrl != null) {
                                    Button(onClick = { openUriSafely(ossUrl) }) {
                                        Text(stringResource(R.string.update_download_oss))
                                    }
                                    OutlinedButton(onClick = { openUriSafely(AppUpdateEndpoints.WEBSITE_HOME_URL) }) {
                                        Text(stringResource(R.string.update_open_website))
                                    }
                                    githubUrl?.let { ghApk ->
                                        TextButton(onClick = { openUriSafely(ghApk) }) {
                                            Text(stringResource(R.string.update_open_github))
                                        }
                                    }
                                } else if (githubUrl != null) {
                                    Button(onClick = { openUriSafely(githubUrl) }) {
                                        Text(stringResource(R.string.update_download_direct))
                                    }
                                    TextButton(onClick = { openUriSafely(info.releasePageUrl) }) {
                                        Text(releaseLinkLabel)
                                    }
                                } else {
                                    Button(onClick = { openUriSafely(info.releasePageUrl) }) {
                                        Text(releaseLinkLabel)
                                    }
                                }
                            }
                        } else {
                            TextButton(onClick = {
                                try { uriHandler.openUri(info.releasePageUrl) } catch (_: Exception) {}
                            }) {
                                Text(releaseLinkLabel)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { checkRequestId++ }, enabled = !checking) {
                Text(stringResource(R.string.update_check_again))
            }
        },
        dismissButton = {
            TextButton(onClick = dismiss) {
                Text(stringResource(R.string.label_close))
            }
        }
    )
}
