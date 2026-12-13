package com.hujiayucc.fretlogic.ui.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.hujiayucc.fretlogic.R
import com.hujiayucc.fretlogic.application.AppContainer
import com.hujiayucc.fretlogic.core.theory.codec.FretLogicBackupCodec
import com.hujiayucc.fretlogic.core.theory.model.FretLogicBackupPayload
import com.hujiayucc.fretlogic.data.StorageHealth
import com.hujiayucc.fretlogic.data.StoragePart
import java.io.IOException
import kotlinx.coroutines.*

@Composable
internal fun StorageRecoveryDialog(container: AppContainer, part: StoragePart, dismiss: (() -> Unit)?) {
    val library = part == StoragePart.LIBRARY
    val health = if (library) container.libraryHealth else container.settingsHealth
    val resolver = LocalContext.current.contentResolver
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<Int?>(null) }
    var confirm by remember { mutableStateOf(false) }
    var replacement by remember { mutableStateOf<FretLogicBackupPayload?>(null) }
    fun perform(error: Int = R.string.label_storage_failed, action: suspend () -> Unit) {
        if (busy) return
        busy = true
        status = null
        scope.launch {
            try {
                action()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                status = error
            } finally {
                busy = false
            }
        }
    }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        if (uri != null) perform {
            withContext(Dispatchers.IO) {
                val raw = container.rawStorage(part)
                requireNotNull(resolver.openOutputStream(uri, "wt")).use { it.write(raw.toByteArray()) }
            }
            status = R.string.label_done
        }
    }
    val restore = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) perform(R.string.label_invalid_backup) {
            val text = readBackupText(resolver, uri)
            replacement = withContext(Dispatchers.Default) { FretLogicBackupCodec.decode(text).getOrThrow() }
            confirm = true
        }
    }
    fun cancel() {
        if (!busy) {
            if (confirm) {
                confirm = false
                replacement = null
                status = null
            } else dismiss?.invoke()
        }
    }
    AlertDialog(
        onDismissRequest = ::cancel,
        title = { Text(stringResource(if (library) R.string.recovery_library else R.string.recovery_settings)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (confirm) {
                    replacement?.let {
                        Text(stringResource(R.string.label_import_confirm, it.favoriteChords.size, it.customTunings.size,
                            it.customChordQualities.size, it.customScales.size, it.customProgressions.size))
                    }
                    Text(stringResource(R.string.recovery_confirm))
                } else {
                    Text(stringResource(when (health) {
                        StorageHealth.INCOMPATIBLE -> R.string.recovery_version
                        StorageHealth.UNAVAILABLE -> R.string.label_storage_failed
                        else -> R.string.recovery_readonly
                    }))
                    TextButton({ perform { container.reloadStorage() } }, enabled = !busy) {
                        Text(stringResource(R.string.recovery_retry))
                    }
                    if (health == StorageHealth.DAMAGED || health == StorageHealth.INCOMPATIBLE) {
                        TextButton({ save.launch("fretlogic-${part.name.lowercase()}-original.json") }, enabled = !busy) {
                            Text(stringResource(R.string.recovery_export))
                        }
                        if (library) TextButton({ restore.launch(arrayOf("application/json", "text/plain")) }, enabled = !busy) {
                            Text(stringResource(R.string.label_import))
                        }
                        TextButton({ confirm = true }, enabled = !busy) { Text(stringResource(R.string.recovery_reset)) }
                    }
                }
                status?.let { Text(stringResource(it)) }
                if (busy) LinearProgressIndicator()
            }
        },
        confirmButton = {
            if (confirm) TextButton({
                perform {
                    container.recover(part, replacement)
                    dismiss?.invoke()
                }
            }, enabled = !busy) {
                Text(stringResource(if (replacement == null) R.string.recovery_reset else R.string.label_overwrite))
            }
        },
        dismissButton = {
            if (confirm || dismiss != null) TextButton(::cancel, enabled = !busy) {
                Text(stringResource(if (confirm) R.string.label_cancel else R.string.label_close))
            }
        }
    )
}

internal suspend fun readBackupText(resolver: android.content.ContentResolver, uri: android.net.Uri): String {
    return withContext(Dispatchers.IO) {
        resolver.openInputStream(uri)?.bufferedReader()?.use { reader ->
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
}
