package com.hujiayucc.fretlogic.ui.settings

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.PopupProperties
import androidx.compose.ui.zIndex
import com.hujiayucc.fretlogic.R
import com.hujiayucc.fretlogic.application.AppContainer
import com.hujiayucc.fretlogic.core.score.ScoreApiConfig
import com.hujiayucc.fretlogic.core.score.ScoreApiPreset
import com.hujiayucc.fretlogic.core.score.fetchScoreModels
import com.hujiayucc.fretlogic.ui.theme.AppThemeStyle
import com.hujiayucc.fretlogic.ui.theme.LocalFretLogicTheme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

@Composable
@OptIn(ExperimentalMaterial3Api::class)
internal fun ScoreApiSettingsDialog(container: AppContainer, dismiss: () -> Unit) {
    val store = container.scoreApiStore
    val scope = rememberCoroutineScope()
    var base by remember { mutableStateOf("") }
    val keyState = rememberTextFieldState()
    var key by remember { mutableStateOf("") }
    var model by remember { mutableStateOf("") }
    var effort by remember { mutableStateOf("") }
    var apiProtocol by remember { mutableStateOf(ScoreApiConfig.PROTOCOL_AUTO) }
    var hasSavedConfig by remember { mutableStateOf(false) }
    var hasSavedKey by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(true) }
    var fetchingModels by remember { mutableStateOf(false) }
    var modelMenuOpen by remember { mutableStateOf(false) }
    var modelsLoaded by remember { mutableStateOf(false) }
    var models by remember { mutableStateOf(emptyList<String>()) }
    var modelError by remember { mutableStateOf(false) }
    LaunchedEffect(keyState) {
        snapshotFlow { keyState.text.toString() }.collect { currentKey ->
            if (key != currentKey) {
                key = currentKey
                models = emptyList()
                modelsLoaded = false
                modelMenuOpen = false
            }
        }
    }
    var error by remember { mutableStateOf(false) }
    val theme = LocalFretLogicTheme.current
    val effortGradient = effortGradientColors(
        theme.style,
        theme.isDarkChrome,
        MaterialTheme.colorScheme.primaryContainer,
        MaterialTheme.colorScheme.primary
    )
    LaunchedEffect(store) {
        try {
            withContext(Dispatchers.IO) { store.read() }?.let {
                hasSavedConfig = true
                hasSavedKey = it.apiKey.isNotEmpty()
                base = it.baseUrl
                model = it.model
                effort = it.effort
                apiProtocol = it.apiProtocol
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            error = true
        } finally {
            busy = false
        }
    }
    val config = ScoreApiConfig(base.trim(), key.trim(), model.trim(), effort, apiProtocol)
    val valid = runCatching { config.endpoint() }.isSuccess
    val previewEndpoint = remember(base, model, apiProtocol) {
        if (base.isBlank()) null
        else runCatching {
            ScoreApiConfig(
                baseUrl = base.trim(),
                apiKey = "",
                model = model.trim().ifBlank { "model" },
                apiProtocol = apiProtocol
            ).endpoint().toString()
        }.getOrNull()
    }
    fun persist(clear: Boolean) {
        busy = true
        scope.launch {
            try {
                withContext(Dispatchers.IO) { if (clear) store.clear() else store.save(config) }
                dismiss()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                error = true
            } finally {
                busy = false
            }
        }
    }
    fun loadModels() {
        fetchingModels = true
        modelError = false
        modelMenuOpen = false
        scope.launch {
            try {
                val requestBase = base.trim()
                val requestKey = key.trim().ifEmpty {
                    withContext(Dispatchers.IO) { store.read()?.apiKey.orEmpty() }
                }
                models = withContext(Dispatchers.IO) { fetchScoreModels(requestBase, requestKey, apiProtocol) }
                modelsLoaded = true
                modelMenuOpen = models.isNotEmpty()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                modelError = true
                modelsLoaded = false
            } finally {
                fetchingModels = false
            }
        }
    }
    AlertDialog(onDismissRequest = { if (!busy) dismiss() },
        title = { Text(stringResource(R.string.ai_settings)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.ai_protocol))
                Text(stringResource(R.string.ai_endpoint_help), style = MaterialTheme.typography.bodySmall)
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(stringResource(R.string.ai_presets), style = MaterialTheme.typography.labelMedium)
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        ScoreApiConfig.presets.forEach { preset ->
                            val selected = base.trim().trimEnd('/').equals(preset.baseUrl.trimEnd('/'), ignoreCase = true) &&
                                apiProtocol == preset.apiProtocol
                            FilterChip(
                                selected = selected,
                                onClick = {
                                    val previousSuggested = ScoreApiConfig.presets.any { it.suggestedModel == model.trim() }
                                    base = preset.baseUrl
                                    apiProtocol = preset.apiProtocol
                                    if (model.isBlank() || previousSuggested) model = preset.suggestedModel
                                    models = emptyList()
                                    modelsLoaded = false
                                    modelMenuOpen = false
                                    modelError = false
                                },
                                enabled = !busy && !fetchingModels,
                                label = { Text(presetLabel(preset), maxLines = 1) }
                            )
                        }
                    }
                }
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(stringResource(R.string.ai_protocol_label), style = MaterialTheme.typography.labelMedium)
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        val protocolOptions = listOf(
                            ScoreApiConfig.PROTOCOL_AUTO to stringResource(R.string.label_auto),
                            ScoreApiConfig.PROTOCOL_OPENAI_CHAT to "OpenAI Chat",
                            ScoreApiConfig.PROTOCOL_OPENAI_RESPONSES to "OpenAI Responses",
                            ScoreApiConfig.PROTOCOL_ANTHROPIC to "Anthropic Claude",
                            ScoreApiConfig.PROTOCOL_GEMINI to "Google Gemini"
                        )
                        protocolOptions.forEach { (option, label) ->
                            FilterChip(
                                selected = apiProtocol == option,
                                onClick = {
                                    apiProtocol = option
                                    models = emptyList()
                                    modelsLoaded = false
                                    modelMenuOpen = false
                                    modelError = false
                                },
                                enabled = !busy && !fetchingModels,
                                label = { Text(label, maxLines = 1) }
                            )
                        }
                    }
                }
                val basePlaceholder = when (apiProtocol) {
                    ScoreApiConfig.PROTOCOL_ANTHROPIC -> "https://api.anthropic.com"
                    ScoreApiConfig.PROTOCOL_GEMINI -> "https://generativelanguage.googleapis.com"
                    ScoreApiConfig.PROTOCOL_OPENAI_RESPONSES -> "https://api.openai.com/v1/responses"
                    else -> "https://api.openai.com/v1"
                }
                OutlinedTextField(base, {
                    base = it
                    models = emptyList()
                    modelsLoaded = false
                    modelMenuOpen = false
                    modelError = false
                }, Modifier.fillMaxWidth(), enabled = !busy && !fetchingModels, singleLine = true,
                    label = { Text(stringResource(R.string.ai_base_url)) },
                    placeholder = { Text(basePlaceholder) },
                    supportingText = previewEndpoint?.let { resolved ->
                        {
                            Text(
                                resolved,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                    })
                OutlinedSecureTextField(
                    state = keyState,
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !busy && !fetchingModels,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    label = { Text(stringResource(R.string.ai_api_key)) },
                    supportingText = if (hasSavedKey) ({ Text(stringResource(R.string.ai_saved_key)) }) else null
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) {
                        val matchingModels = models.filter { it.contains(model.trim(), ignoreCase = true) }
                        OutlinedTextField(model, {
                            model = it
                            modelMenuOpen = modelsLoaded && models.isNotEmpty()
                        }, Modifier.fillMaxWidth(), enabled = !busy && !fetchingModels, singleLine = true,
                            label = { Text(stringResource(R.string.ai_model)) })
                        DropdownMenu(
                            expanded = modelMenuOpen,
                            onDismissRequest = { modelMenuOpen = false },
                            modifier = Modifier.heightIn(max = 280.dp),
                            properties = PopupProperties(focusable = false)
                        ) {
                            if (matchingModels.isEmpty()) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.ai_no_matching_models)) },
                                    onClick = {},
                                    enabled = false
                                )
                            }
                            matchingModels.forEach { modelId ->
                                DropdownMenuItem(
                                    text = { Text(modelId) },
                                    onClick = {
                                        model = modelId
                                        modelMenuOpen = false
                                    }
                                )
                            }
                        }
                    }
                    OutlinedButton(
                        onClick = ::loadModels,
                        enabled = !busy && !fetchingModels && base.isNotBlank()
                    ) {
                        Text(stringResource(if (fetchingModels) R.string.ai_loading_models else R.string.ai_fetch_models))
                    }
                }
                if (modelError) Text(stringResource(R.string.ai_model_list_error), color = MaterialTheme.colorScheme.error)
                else if (modelsLoaded && models.isEmpty()) Text(stringResource(R.string.ai_models_empty))
                if (!busy) {
                    val effortLevels = listOf("none", "", "minimal", "low", "medium", "high", "xhigh")
                    val effortLabels = listOf(
                        stringResource(R.string.ai_effort_off),
                        stringResource(R.string.label_auto),
                        stringResource(R.string.ai_effort_minimal),
                        stringResource(R.string.ai_effort_low),
                        stringResource(R.string.ai_effort_medium),
                        stringResource(R.string.ai_effort_high),
                        stringResource(R.string.ai_effort_xhigh)
                    )
                    val effortIndex = when (effort) {
                        "none" -> 0
                        "" -> 1
                        "minimal" -> 2
                        "low" -> 3
                        "medium" -> 4
                        "high" -> 5
                        "xhigh" -> 6
                        else -> 1
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(stringResource(R.string.ai_effort))
                        }
                        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            BoxWithConstraints(Modifier.fillMaxWidth()) {
                                val thumbSideSpace = 16.dp
                                val sliderState = remember(effortLevels.size) {
                                    SliderState(
                                        value = effortIndex + 0.5f,
                                        steps = effortLevels.size * 2 - 1,
                                        trackRange = 0f..effortLevels.size.toFloat()
                                    )
                                }
                                LaunchedEffect(effortIndex) {
                                    val targetValue = effortIndex + 0.5f
                                    if (sliderState.value != targetValue) {
                                        sliderState.value = targetValue
                                    }
                                }
                                Slider(
                                    state = sliderState,
                                    onValueChange = { position ->
                                        sliderState.value = position
                                        val selectedIndex = (position - 0.5f).roundToInt()
                                            .coerceIn(effortLevels.indices)
                                        effort = effortLevels[selectedIndex]
                                    },
                                    modifier = Modifier.requiredWidth(maxWidth + thumbSideSpace * 2),
                                    enabled = !fetchingModels,
                                    thumb = { EffortSliderThumb() },
                                    track = { state -> EffortSliderTrack(state, effortLevels.size) }
                                )
                            }
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                    effortLabels.forEachIndexed { index, label ->
                                        Box(
                                            Modifier.weight(1f).clickable(enabled = !fetchingModels) {
                                                effort = effortLevels[index]
                                            }.padding(vertical = 3.dp),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text(
                                                label,
                                                maxLines = 1,
                                                softWrap = false,
                                                overflow = TextOverflow.Clip,
                                                color = if (index == effortIndex) effortGradient.last()
                                                else MaterialTheme.colorScheme.onSurfaceVariant,
                                                style = if (index == effortIndex) MaterialTheme.typography.labelMedium
                                                else MaterialTheme.typography.labelSmall
                                            )
                                        }
                                    }
                            }
                        }
                    }
                    if (hasSavedConfig || error) TextButton({ persist(true) }) { Text(stringResource(R.string.ai_clear)) }
                }
                if (error) Text(stringResource(R.string.ai_storage_error), color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = {
            TextButton({ persist(false) }, enabled = !busy && valid) { Text(stringResource(R.string.label_save)) }
        },
        dismissButton = { TextButton(dismiss, enabled = !busy) { Text(stringResource(R.string.label_cancel)) } })
}

@Composable
private fun presetLabel(preset: ScoreApiPreset): String = when (preset.id) {
    "openai" -> "OpenAI"
    "claude" -> "Claude"
    "gemini" -> "Gemini"
    "deepseek" -> "DeepSeek"
    "dashscope" -> stringResource(R.string.ai_preset_dashscope)
    "zhipu" -> stringResource(R.string.ai_preset_zhipu)
    "ark" -> stringResource(R.string.ai_preset_ark)
    "kimi" -> "Kimi"
    "siliconflow" -> stringResource(R.string.ai_preset_siliconflow)
    "openrouter" -> "OpenRouter"
    "ollama" -> "Ollama"
    else -> preset.id
}

@Composable
private fun EffortSliderThumb() {
    val theme = LocalFretLogicTheme.current
    val effortGradient = effortGradientColors(
        theme.style,
        theme.isDarkChrome,
        MaterialTheme.colorScheme.primaryContainer,
        MaterialTheme.colorScheme.primary
    )
    val thumbColor = lerp(
        effortGradient.last(),
        MaterialTheme.colorScheme.onSurface,
        0.24f
    )
    Box(
        modifier = Modifier.size(32.dp).zIndex(1f),
        contentAlignment = Alignment.Center
    ) {
        Box(
            Modifier
                .size(13.dp)
                .shadow(2.dp, CircleShape)
                .background(thumbColor, CircleShape)
        )
    }
}

@Composable
@OptIn(ExperimentalMaterial3Api::class)
private fun EffortSliderTrack(state: SliderState, anchorCount: Int) {
    val colors = MaterialTheme.colorScheme
    val theme = LocalFretLogicTheme.current
    val endpoints = effortGradientColors(
        theme.style,
        theme.isDarkChrome,
        colors.primaryContainer,
        colors.primary
    )
    val fraction = state.coercedValueAsFraction.coerceIn(0f, 1f)
    Canvas(Modifier.fillMaxWidth().height(20.dp)) {
        val leftTrim = 12.dp.toPx()
        val rightTrim = 11.5.dp.toPx()
        val borderWidth = 0.75.dp.toPx()
        val trackWidth = size.width - leftTrim - rightTrim
        val horizontalFillInset = leftTrim + 2.dp.toPx()
        val verticalFillInset = 2.dp.toPx()
        val fillEnd = size.width - rightTrim - 2.dp.toPx()
        drawRoundRect(
            color = colors.outlineVariant,
            topLeft = Offset(leftTrim, 0f),
            size = androidx.compose.ui.geometry.Size(trackWidth, size.height),
            cornerRadius = CornerRadius(size.height / 2f)
        )
        drawRoundRect(
            color = colors.surface,
            topLeft = Offset(leftTrim + borderWidth, borderWidth),
            size = androidx.compose.ui.geometry.Size(
                trackWidth - 2 * borderWidth,
                size.height - 2 * borderWidth
            ),
            cornerRadius = CornerRadius((size.height - 2 * borderWidth) / 2f)
        )
        val thumbRadius = 8.5.dp.toPx()
        val selectedEnd = (size.width * fraction + thumbRadius).coerceIn(horizontalFillInset, fillEnd)
        val selectedWidth = selectedEnd - horizontalFillInset
        if (selectedWidth > 0f) {
            drawRoundRect(
                brush = Brush.horizontalGradient(
                    colors = endpoints,
                    startX = horizontalFillInset,
                    endX = selectedEnd
                ),
                topLeft = Offset(horizontalFillInset, verticalFillInset),
                size = androidx.compose.ui.geometry.Size(selectedWidth, size.height - 2 * verticalFillInset),
                cornerRadius = CornerRadius((size.height - 2 * verticalFillInset) / 2f)
            )
        }
        val tickRadius = 2.dp.toPx()
        repeat(anchorCount) { tick ->
            val tickFraction = (tick + 0.5f) / anchorCount
            val x = size.width * tickFraction
            drawCircle(
                color = if (tickFraction <= fraction) {
                    colors.primary.copy(alpha = 0.8f)
                } else {
                    colors.onSurfaceVariant.copy(alpha = 0.48f)
                },
                radius = tickRadius,
                center = Offset(x, size.height / 2f)
            )
        }
    }
}

private fun effortGradientColors(
    style: AppThemeStyle,
    isDark: Boolean,
    dynamicStart: Color,
    dynamicEnd: Color
): List<Color> = when (style) {
    AppThemeStyle.LIQUID_GLASS -> if (isDark) {
        listOf(Color(0xFF596789), Color(0xFFA99ACF))
    } else {
        listOf(Color(0xFFB5CEF0), Color(0xFF9284C2))
    }
    AppThemeStyle.CLASSIC_STUDIO -> if (isDark) {
        listOf(Color(0xFF715A42), Color(0xFFD3A86F))
    } else {
        listOf(Color(0xFFE6D3B4), Color(0xFF967042))
    }
    AppThemeStyle.CYBER_NEON -> if (isDark) {
        listOf(Color(0xFF654B8C), Color(0xFF00DCC5))
    } else {
        listOf(Color(0xFFD4C5F0), Color(0xFF007F80))
    }
    AppThemeStyle.INDUSTRIAL_MONO -> if (isDark) {
        listOf(Color(0xFF5F514D), Color(0xFFDA6948))
    } else {
        listOf(Color(0xFFDED6D1), Color(0xFFA23F21))
    }
    AppThemeStyle.DYNAMIC_MONET -> listOf(dynamicStart, dynamicEnd)
}
