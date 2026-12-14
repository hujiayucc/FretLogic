package com.hujiayucc.fretlogic.ui.onboarding

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.hujiayucc.fretlogic.BuildConfig
import com.hujiayucc.fretlogic.R
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
internal data class AudioLicense(
    val name: String, val license: String, val asset: String, val version: String? = null
) {
    val title: String get() = when (version) {
        "onnxruntime" -> "$name ${BuildConfig.ONNXRUNTIME_VERSION}"
        "jump3r" -> "$name ${BuildConfig.JUMP3R_VERSION}"
        "libusb" -> "$name ${BuildConfig.LIBUSB_VERSION}"
        "libflac" -> "$name ${BuildConfig.LIBFLAC_VERSION}"
        else -> name
    }
}

private suspend fun <T> readAsset(context: Context, path: String, parse: (String) -> T): Result<T> =
    withContext(Dispatchers.IO) {
        try {
            Result.success(context.assets.open(path).bufferedReader().use { parse(it.readText().also { text -> require(text.isNotBlank()) }) })
        } catch (error: IOException) {
            Result.failure(error)
        } catch (error: IllegalArgumentException) {
            Result.failure(error)
        }
    }

@Composable
internal fun AudioLicensesButton() {
    var visible by rememberSaveable { mutableStateOf(false) }
    OutlinedButton(onClick = { visible = true }, modifier = Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.components_transcribe_licenses))
    }
    if (!visible) return
    val context = LocalContext.current
    val catalog by produceState<Result<List<AudioLicense>>?>(null, context) {
        value = readAsset(context, "audio_licenses.json") { Json.decodeFromString<List<AudioLicense>>(it).also { list -> require(list.isNotEmpty()) } }
    }
    val listScroll = rememberScrollState()
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    val entry = catalog?.getOrNull()?.firstOrNull { it.asset == selected }
    val body = key(entry?.asset) {
        produceState<Result<String>?>(null, context) {
            if (entry != null) value = readAsset(context, entry.asset) { it }
        }.value
    }
    fun back() {
        if (entry == null) visible = false else selected = null
    }
    AlertDialog(
        onDismissRequest = ::back,
        title = { Text(entry?.title ?: stringResource(R.string.components_transcribe_licenses_title)) },
        text = {
            val result = if (entry == null) catalog else body
            when {
                result == null -> Text(stringResource(R.string.label_loading))
                result.isFailure -> Text(stringResource(R.string.audio_license_error))
                entry == null -> Column(Modifier.fillMaxWidth().heightIn(max = 420.dp).verticalScroll(listScroll)) {
                    catalog?.getOrNull()?.forEach { item ->
                        ListItem(
                            supportingContent = { Text(item.license) },
                            modifier = Modifier.clickable { selected = item.asset }
                        ) { Text(item.title) }
                    }
                }
                else -> Column(Modifier.fillMaxWidth().heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                    Text(entry.license, style = MaterialTheme.typography.labelLarge)
                    SelectionContainer {
                        Text(body?.getOrNull().orEmpty(), style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        },
        dismissButton = {
            val text = body?.getOrNull()
            if (entry != null && text != null) TextButton(onClick = {
                context.getSystemService(ClipboardManager::class.java)
                    .setPrimaryClip(ClipData.newPlainText(entry.title, text))
            }) { Text(stringResource(R.string.label_copy)) }
        },
        confirmButton = {
            TextButton(onClick = ::back) {
                Text(stringResource(if (entry == null) R.string.label_done else R.string.audio_license_back))
            }
        }
    )
}
