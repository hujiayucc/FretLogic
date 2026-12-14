package com.hujiayucc.fretlogic.ui.settings

import android.content.Intent
import androidx.core.net.toUri
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldState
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
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.LayoutDirection
import com.hujiayucc.fretlogic.R
import com.hujiayucc.fretlogic.application.AppContainer
import com.hujiayucc.fretlogic.core.score.ScoreApiConfig
import com.hujiayucc.fretlogic.core.score.ScoreApiPreset
import com.hujiayucc.fretlogic.core.score.ScorePlan
import com.hujiayucc.fretlogic.core.score.authorizeOpenRouter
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
    val context = LocalContext.current
    val returnMessage = stringResource(R.string.ai_plan_return)
    var welcome by remember { mutableStateOf(false) }
    var subscription by remember { mutableStateOf(false) }
    var client by remember { mutableStateOf<String?>(null) }
    var loginJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    var accountError by remember { mutableIntStateOf(0) }
    var apiModel by remember { mutableStateOf("") }
    var planModel by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    var base by remember { mutableStateOf("") }
    var selectedPlan by remember { mutableStateOf<ScorePlan?>(null) }
    val plan = selectedPlan
    val profiles = remember { mutableStateMapOf<ScorePlan, ScoreApiConfig>() }
    val planModels = remember { mutableMapOf<ScorePlan, String>() }
    val keyState = remember(plan, subscription) { TextFieldState() }
    val key = keyState.text.toString().trim()
    var hasSavedKey by remember { mutableStateOf(false) }
    val savedKey = plan?.let { profiles[it]?.apiKey }.orEmpty()
    val retainKey = if (plan == null) hasSavedKey else savedKey.isNotEmpty()
    val planKey = key.ifEmpty { savedKey }
    var model by remember { mutableStateOf("") }
    var effort by remember { mutableStateOf("") }
    var apiProtocol by remember { mutableStateOf(ScoreApiConfig.PROTOCOL_AUTO) }
    var backgroundModeEnabled by remember { mutableStateOf(false) }
    var hasSavedConfig by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(true) }
    var fetchingModels by remember { mutableStateOf(false) }
    var modelMenuOpen by remember { mutableStateOf(false) }
    var modelsLoaded by remember { mutableStateOf(false) }
    var models by remember { mutableStateOf(emptyList<String>()) }
    var modelError by remember { mutableStateOf(false) }
    LaunchedEffect(key) {
        models = emptyList()
        modelsLoaded = false
        modelMenuOpen = false
    }
    var error by remember { mutableStateOf(false) }
    LaunchedEffect(store) {
        try {
            val active = withContext(Dispatchers.IO) { store.read() }
            client = withContext(Dispatchers.IO) { store.chatGpt.activeClient() }
            hasSavedConfig = active != null
            withContext(Dispatchers.IO) { store.apiSettings() }?.let {
                hasSavedKey = it.apiKey.isNotEmpty()
                base = it.baseUrl
                model = it.model
                effort = it.effort
                apiProtocol = it.apiProtocol
                backgroundModeEnabled = it.backgroundModeEnabled
                apiModel = model
            }
            profiles.putAll(withContext(Dispatchers.IO) { store.planSettings() })
            if (active?.plan != null) {
                selectedPlan = active.plan
                model = active.model
            } else if (active?.subscription == true) {
                subscription = true
                model = active.model
                planModel = model
                effort = active.effort
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            error = true
        } finally {
            busy = false
        }
    }
    val backgroundConfig = ScoreApiConfig(base.trim(), key.trim(), model.trim(), effort, apiProtocol)
    val backgroundModeAvailable = plan == null && !subscription && backgroundConfig.backgroundModeAvailable()
    val config = if (plan != null) plan.config(planKey, model.trim()) else if (subscription) ScoreApiConfig(
        ScoreApiConfig.CHATGPT_BASE, "", model.trim(), effort, ScoreApiConfig.PROTOCOL_OPENAI_RESPONSES,
        chatGptClientId = client
    ) else ScoreApiConfig(
        base.trim(), key.trim(), model.trim(), effort, apiProtocol,
        backgroundModeEnabled = backgroundModeEnabled && backgroundModeAvailable
    )
    val valid = (!subscription || client != null) && runCatching { config.endpoint() }.isSuccess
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
                models = if (plan != null) {
                    withContext(Dispatchers.IO) {
                        fetchScoreModels(plan.modelsBase, planKey, plan.protocol)
                    }
                } else if (subscription) {
                    val id = requireNotNull(client)
                    withContext(Dispatchers.IO) { store.chatGpt.models(id) }
                } else {
                    val requestBase = base.trim()
                    val requestKey = key.trim().ifEmpty {
                        withContext(Dispatchers.IO) { store.apiSettings()?.apiKey.orEmpty() }
                    }
                    withContext(Dispatchers.IO) { fetchScoreModels(requestBase, requestKey, apiProtocol) }
                }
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
    if (welcome) {
        fun continueSetup() {
            welcome = false
            loadModels()
        }
        AlertDialog(
            onDismissRequest = ::continueSetup,
            title = { Text("ChatGPT") },
            text = { Text(stringResource(R.string.ai_plan_welcome)) },
            confirmButton = { TextButton(::continueSetup) { Text(stringResource(R.string.label_done)) } }
        )
    }
    AlertDialog(onDismissRequest = { if (!busy) dismiss() },
        title = { Text(stringResource(R.string.ai_settings)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                fun switchTo(provider: ScorePlan?, chat: Boolean = false) {
                    if (provider == plan && subscription == chat) return
                    when {
                        plan != null -> planModels[plan] = model
                        subscription -> planModel = model
                        else -> apiModel = model
                    }
                    subscription = chat
                    selectedPlan = provider
                    model = when {
                        provider != null -> planModels[provider] ?: profiles[provider]?.model.orEmpty()
                        chat -> planModel
                        else -> apiModel
                    }
                    models = emptyList()
                    modelsLoaded = false
                    modelMenuOpen = false
                    modelError = false
                    accountError = 0
                }
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(plan == null && !subscription, { switchTo(null) }, { Text("API Key") },
                        enabled = !busy && !fetchingModels)
                    FilterChip(subscription, { switchTo(null, true) }, { Text("ChatGPT") },
                        enabled = !busy && !fetchingModels)
                    ScorePlan.entries.forEach { provider ->
                        FilterChip(plan == provider, { switchTo(provider) }, { Text(provider.label) },
                            modifier = Modifier.testTag("score-plan-${provider.name}"),
                            enabled = !busy && !fetchingModels)
                    }
                }
                if (plan != null) {
                    Text(plan.label, style = MaterialTheme.typography.titleSmall)
                    Text(stringResource(when (plan) {
                        ScorePlan.COPILOT -> R.string.ai_companion_info
                        ScorePlan.OPENROUTER -> R.string.ai_router_info
                        else -> R.string.ai_provider_info
                    }), style = MaterialTheme.typography.bodySmall)
                    plan.keysUrl?.let { url ->
                        TextButton({
                            try {
                                context.startActivity(Intent(Intent.ACTION_VIEW, url.toUri()))
                            } catch (_: android.content.ActivityNotFoundException) {
                                accountError = R.string.ai_provider_error
                            }
                        }, enabled = !busy) { Text(url) }
                    }
                    if (plan == ScorePlan.OPENROUTER && planKey.isEmpty()) {
                        if (loginJob != null) {
                            TextButton({ loginJob?.cancel() }) { Text(stringResource(R.string.label_cancel)) }
                        } else {
                            OutlinedButton({
                                busy = true
                                accountError = 0
                                loginJob = scope.launch {
                                    try {
                                        val token = authorizeOpenRouter(returnMessage) { url ->
                                            context.startActivity(Intent(Intent.ACTION_VIEW, url.toUri()))
                                        }
                                        keyState.edit { replace(0, length, token) }
                                    } catch (cancelled: CancellationException) {
                                        throw cancelled
                                    } catch (_: Exception) {
                                        accountError = R.string.ai_provider_error
                                    } finally {
                                        loginJob = null
                                        busy = false
                                    }
                                }
                            }, enabled = !busy && !fetchingModels) { Text(stringResource(R.string.ai_router_login)) }
                        }
                    }
                    if (accountError != 0) Text(stringResource(accountError), color = MaterialTheme.colorScheme.error)
                } else if (subscription) {
                    Text(stringResource(R.string.ai_plan_info), Modifier.testTag("score-plan-recovery"), style = MaterialTheme.typography.bodySmall)
                    if (loginJob != null) {
                        TextButton({ loginJob?.cancel() }) { Text(stringResource(R.string.label_cancel)) }
                    } else if (client == null) {
                        OutlinedButton(onClick = {
                            busy = true
                            accountError = 0
                            loginJob = scope.launch {
                                try {
                                    val login = store.chatGpt.signIn(returnMessage) { url ->
                                        context.startActivity(Intent(Intent.ACTION_VIEW, url.toUri()))
                                    }
                                    client = login.client
                                    welcome = login.firstRegistration
                                    if (!welcome) loadModels()
                                } catch (cancelled: CancellationException) {
                                    throw cancelled
                                } catch (_: Exception) {
                                    accountError = R.string.ai_plan_login_error
                                } finally {
                                    loginJob = null
                                    busy = false
                                }
                            }
                        }, enabled = !busy && !fetchingModels, modifier = Modifier.testTag("score-plan-login")) {
                            Text(stringResource(R.string.ai_plan_login))
                        }
                    } else {
                        TextButton(onClick = {
                            try {
                                context.startActivity(Intent(Intent.ACTION_VIEW, "https://chatgpt.com/settings/usage".toUri()))
                            } catch (_: android.content.ActivityNotFoundException) {
                                accountError = R.string.ai_plan_login_error
                            }
                        }, enabled = !busy) { Text(stringResource(R.string.ai_plan_usage)) }
                        TextButton(onClick = {
                            busy = true
                            scope.launch {
                                try {
                                    val revoked = withContext(Dispatchers.IO) { store.chatGpt.signOut() }
                                    client = null
                                    models = emptyList()
                                    modelsLoaded = false
                                    accountError = if (revoked) 0 else R.string.ai_plan_logout_error
                                } catch (cancelled: CancellationException) {
                                    throw cancelled
                                } catch (_: Exception) {
                                    error = true
                                } finally {
                                    busy = false
                                }
                            }
                        }, enabled = !busy && !fetchingModels) { Text(stringResource(R.string.ai_plan_logout)) }
                    }
                    if (accountError != 0) Text(stringResource(accountError), color = MaterialTheme.colorScheme.error)
                } else {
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
                }
                if (!subscription) {
                    OutlinedSecureTextField(
                        state = keyState,
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !busy && !fetchingModels,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        label = { Text(if (plan == null) stringResource(R.string.ai_api_key) else plan.label + " · API Key") },
                        supportingText = if (retainKey) ({ Text(stringResource(R.string.ai_saved_key)) }) else null
                    )
                }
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
                        enabled = !busy && !fetchingModels && when {
                            plan != null -> plan.acceptsKey(planKey)
                            subscription -> client != null
                            else -> base.isNotBlank()
                        }
                    ) {
                        Text(stringResource(if (fetchingModels) R.string.ai_loading_models else R.string.ai_fetch_models))
                    }
                }
                if (modelError) Text(stringResource(R.string.ai_model_list_error), color = MaterialTheme.colorScheme.error)
                else if (modelsLoaded && models.isEmpty()) Text(stringResource(R.string.ai_models_empty))
                if (backgroundModeAvailable) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(stringResource(R.string.ai_background_mode), Modifier.testTag("score-background-mode"), style = MaterialTheme.typography.titleSmall)
                            Text(
                                stringResource(R.string.ai_background_mode_disclosure),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = backgroundModeEnabled,
                            onCheckedChange = { backgroundModeEnabled = it },
                            enabled = !busy,
                            modifier = Modifier.padding(start = 8.dp)
                        )
                    }
                } else if (!subscription) {
                    Text(stringResource(R.string.ai_local_recovery), Modifier.testTag("score-local-recovery"), style = MaterialTheme.typography.bodySmall)
                }
                if (!busy) {
                    if (plan == null) EffortSlider(effort, enabled = !fetchingModels) { effort = it }
                    if (hasSavedConfig || client != null || error) TextButton({ persist(true) }, enabled = !fetchingModels) { Text(stringResource(R.string.ai_clear)) }
                }
                if (error) Text(stringResource(R.string.ai_storage_error), color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = {
            TextButton({ persist(false) }, enabled = !busy && !fetchingModels && valid) { Text(stringResource(R.string.label_save)) }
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

private val effortThumbDiameter = 13.dp

private val effortLevels = listOf(
    "none" to R.string.ai_effort_off,
    "" to R.string.label_auto,
    "minimal" to R.string.ai_effort_minimal,
    "low" to R.string.ai_effort_low,
    "medium" to R.string.ai_effort_medium,
    "high" to R.string.ai_effort_high,
    "xhigh" to R.string.ai_effort_xhigh
)

@Composable
@OptIn(ExperimentalMaterial3Api::class)
internal fun EffortSlider(effort: String, enabled: Boolean, onChange: (String) -> Unit) {
    val index = effortLevels.indexOfFirst { it.first == effort }.takeIf { it >= 0 }
        ?: effortLevels.indexOfFirst { it.first.isEmpty() }
    val state = remember {
        SliderState(
            value = index.toFloat(),
            steps = effortLevels.size - 2,
            trackRange = 0f..effortLevels.lastIndex.toFloat()
        )
    }
    LaunchedEffect(index, state.isDragging) {
        if (!state.isDragging) state.value = index.toFloat()
    }
    fun select(target: Int) {
        if (!enabled) return
        val next = target.coerceIn(effortLevels.indices)
        state.value = next.toFloat()
        onChange(effortLevels[next].first)
    }

    val theme = LocalFretLogicTheme.current
    val colors = MaterialTheme.colorScheme
    val gradient = effortGradientColors(theme.style, theme.isDarkChrome, colors.primaryContainer, colors.primary)
    val description = stringResource(effortLevels[index].second)
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(stringResource(R.string.ai_effort))
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            // Material 3 reserves half the measured thumb width at each end.
            // Use an even pixel width so that the thumb and the painted ticks share a center.
            val density = LocalDensity.current
            val inset = maxOf(with(density) { 10.dp.roundToPx() }, (constraints.maxWidth / (2f * effortLevels.size)).roundToInt())
            val thumbWidth = with(density) { (2 * inset).toDp() }
            Column(Modifier.fillMaxWidth()) {
                Box(Modifier.fillMaxWidth().testTag("effortTrack"), contentAlignment = Alignment.Center) {
                    EffortSliderTrack(index, inset, gradient)
                    Slider(
                        state = state,
                        onValueChange = { select(it.roundToInt()) },
                        enabled = enabled,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                            .semantics { stateDescription = description },
                        thumb = {
                            Box(Modifier.size(thumbWidth, 32.dp), contentAlignment = Alignment.Center) {
                                Box(Modifier.size(effortThumbDiameter).testTag("effortThumb")
                                    .shadow(2.dp, CircleShape)
                                    .background(lerp(gradient.last(), colors.onSurface, 0.24f), CircleShape))
                            }
                        },
                        track = { Spacer(Modifier.fillMaxWidth().height(20.dp)) }
                    )
                }
                EffortLabels(index, inset, gradient.last(), enabled, ::select)
            }
        }
    }
}

private fun effortCenter(travel: Int, inset: Int, index: Int): Int =
    inset + (travel * (index.toFloat() / effortLevels.lastIndex)).roundToInt()

@Composable
private fun EffortLabels(index: Int, inset: Int, activeColor: Color, enabled: Boolean, select: (Int) -> Unit) {
    Layout(content = {
        effortLevels.forEachIndexed { i, level ->
            Text(
                text = stringResource(level.second),
                modifier = Modifier.clickable(enabled = enabled) { select(i) }.padding(vertical = 3.dp),
                textAlign = TextAlign.Center,
                color = if (i == index) activeColor else MaterialTheme.colorScheme.onSurfaceVariant,
                style = if (i == index) MaterialTheme.typography.labelMedium else MaterialTheme.typography.labelSmall
            )
        }
    }) { children, constraints ->
        val width = constraints.maxWidth
        // Independently rounding seven weights can shift the middle labels by several pixels.
        val cell = minOf(2 * inset, (width - 2 * inset) / effortLevels.lastIndex).coerceAtLeast(1)
        val labels = children.map { it.measure(Constraints.fixedWidth(cell)) }
        val height = labels.maxOf { it.height }
        layout(width, height) {
            labels.forEachIndexed { i, label ->
                label.placeRelative(effortCenter(width - 2 * inset, inset, i) - cell / 2, (height - label.height) / 2)
            }
        }
    }
}

@Composable
private fun EffortSliderTrack(index: Int, inset: Int, gradient: List<Color>) {
    val colors = MaterialTheme.colorScheme
    // Trim only the artwork. Match the centered thumb's pixel rounding for odd diameters.
    val density = LocalDensity.current
    val diameter = with(density) { effortThumbDiameter.roundToPx() }
    val edgeGap = with(density) { 2.dp.roundToPx() }
    val startInset = diameter / 2 + edgeGap
    val endInset = diameter - diameter / 2 + edgeGap
    val startTrim = with(density) { (inset - startInset).toDp() }
    val endTrim = with(density) { (inset - endInset).toDp() }
    Canvas(
        Modifier.fillMaxWidth().height(20.dp)
            .padding(start = startTrim, end = endTrim).testTag("effortVisibleTrack")
    ) {
        val border = 0.75.dp.toPx()
        val fillInset = 2.dp.toPx()
        val rtl = layoutDirection == LayoutDirection.Rtl
        fun centerX(i: Int): Float {
            val travel = size.width.roundToInt() - startInset - endInset
            val x = effortCenter(travel, startInset, i).toFloat()
            return if (rtl) size.width - x else x
        }
        drawRoundRect(colors.outlineVariant, cornerRadius = CornerRadius(size.height / 2))
        drawRoundRect(
            color = colors.surface,
            topLeft = Offset(border, border),
            size = androidx.compose.ui.geometry.Size(size.width - 2 * border, size.height - 2 * border),
            cornerRadius = CornerRadius(size.height / 2 - border)
        )
        if (index > 0) {
            val start = if (rtl) size.width - fillInset else fillInset
            val end = (centerX(index) + (if (rtl) -1 else 1) * (diameter / 2f + fillInset))
                .coerceIn(fillInset, size.width - fillInset)
            drawRoundRect(
                brush = Brush.horizontalGradient(gradient, startX = start, endX = end),
                topLeft = Offset(minOf(start, end), fillInset),
                size = androidx.compose.ui.geometry.Size(kotlin.math.abs(end - start), size.height - 2 * fillInset),
                cornerRadius = CornerRadius(size.height / 2 - fillInset)
            )
        }
        repeat(effortLevels.size) { tick ->
            drawCircle(
                color = if (tick <= index) colors.primary.copy(alpha = 0.8f)
                    else colors.onSurfaceVariant.copy(alpha = 0.48f),
                radius = 2.dp.toPx(),
                center = Offset(centerX(tick), size.height / 2)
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
