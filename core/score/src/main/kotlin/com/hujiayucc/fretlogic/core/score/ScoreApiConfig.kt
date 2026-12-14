package com.hujiayucc.fretlogic.core.score

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.net.URI
import java.net.HttpURLConnection
import java.net.URL
import java.io.IOException
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject


import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

enum class ScoreApiProtocol {
    CHAT_COMPLETIONS,
    RESPONSES,
    ANTHROPIC_MESSAGES,
    GEMINI_NATIVE
}

data class ScoreApiPreset(
    val id: String,
    val baseUrl: String,
    val apiProtocol: String,
    val suggestedModel: String
)

internal const val anthropicApiVersion = "2023-06-01"
private const val maxScoreModelReplyBytes = 2 * 1024 * 1024
private val versionSegmentSuffix = Regex(".*/v\\d+[a-z0-9]*$", RegexOption.IGNORE_CASE)

private fun hasVersionSuffix(path: String): Boolean = versionSegmentSuffix.matches(path)

private fun hasVersionOrOpenAiSuffix(path: String): Boolean =
    hasVersionSuffix(path) || path.endsWith("/openai", ignoreCase = true)

private fun parseBaseUri(baseUrl: String): URI {
    val base = URI(baseUrl.trim())
    require(
        (base.scheme.equals("https", true) || base.scheme.equals("http", true)) &&
            base.host != null && base.userInfo == null && base.query == null && base.fragment == null &&
            base.port in -1..65535
    )
    return base
}

internal fun resolveScoreApiProtocol(base: URI, apiProtocol: String = ""): ScoreApiProtocol {
    require(apiProtocol in ScoreApiConfig.protocols)
    return when (apiProtocol) {
        ScoreApiConfig.PROTOCOL_OPENAI_CHAT -> ScoreApiProtocol.CHAT_COMPLETIONS
        ScoreApiConfig.PROTOCOL_OPENAI_RESPONSES -> ScoreApiProtocol.RESPONSES
        ScoreApiConfig.PROTOCOL_ANTHROPIC -> ScoreApiProtocol.ANTHROPIC_MESSAGES
        ScoreApiConfig.PROTOCOL_GEMINI -> ScoreApiProtocol.GEMINI_NATIVE
        else -> {
            val host = base.host.orEmpty().lowercase()
            val path = base.rawPath.orEmpty().trimEnd('/')
            when {
                path.endsWith("/responses") -> ScoreApiProtocol.RESPONSES
                path.endsWith("/chat/completions") -> ScoreApiProtocol.CHAT_COMPLETIONS
                path.endsWith("/messages") -> ScoreApiProtocol.ANTHROPIC_MESSAGES
                path.contains(":streamGenerateContent") || path.contains(":generateContent") ->
                    ScoreApiProtocol.GEMINI_NATIVE
                host == "api.anthropic.com" || host.endsWith(".anthropic.com") ->
                    ScoreApiProtocol.ANTHROPIC_MESSAGES
                (host == "generativelanguage.googleapis.com" || host.endsWith(".googleapis.com")) &&
                    !path.contains("/openai", ignoreCase = true) -> ScoreApiProtocol.GEMINI_NATIVE
                else -> ScoreApiProtocol.CHAT_COMPLETIONS
            }
        }
    }
}

internal fun applyScoreAuthHeaders(connection: HttpURLConnection, protocol: ScoreApiProtocol, apiKey: String) {
    when (protocol) {
        ScoreApiProtocol.CHAT_COMPLETIONS, ScoreApiProtocol.RESPONSES -> {
            if (apiKey.isNotEmpty()) connection.setRequestProperty("Authorization", "Bearer $apiKey")
        }
        ScoreApiProtocol.ANTHROPIC_MESSAGES -> {
            connection.setRequestProperty("anthropic-version", anthropicApiVersion)
            if (apiKey.isNotEmpty()) connection.setRequestProperty("x-api-key", apiKey)
        }
        ScoreApiProtocol.GEMINI_NATIVE -> {
            if (apiKey.isNotEmpty()) connection.setRequestProperty("x-goog-api-key", apiKey)
        }
    }
}

/** Fetches model IDs from the configured provider's models endpoint for manual selection. */
fun fetchScoreModels(baseUrl: String, apiKey: String, apiProtocol: String = ""): List<String> {
    require(apiKey.all { it.code in 33..126 })
    val base = parseBaseUri(baseUrl)
    val protocol = resolveScoreApiProtocol(base, apiProtocol)
    val connection = URL(scoreModelsEndpoint(baseUrl, apiProtocol).toString()).openConnection() as HttpURLConnection
    try {
        connection.instanceFollowRedirects = false
        connection.requestMethod = "GET"
        connection.connectTimeout = 15_000
        connection.readTimeout = 20_000
        connection.setRequestProperty("Accept", "application/json")
        applyScoreAuthHeaders(connection, protocol, apiKey)
        val status = connection.responseCode
        if (status !in 200..299) throw IOException("Model list request failed with HTTP $status")
        val body = connection.inputStream.use { input ->
            val output = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(8 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                if (output.size() + count > maxScoreModelReplyBytes) throw IOException("Model list response is too large")
                output.write(buffer, 0, count)
            }
            output.toString(Charsets.UTF_8.name())
        }
        return parseScoreModelsReply(body, protocol)
    } finally {
        connection.disconnect()
    }
}

internal fun parseScoreModelsReply(body: String, protocol: ScoreApiProtocol): List<String> {
    val root = try {
        Json.parseToJsonElement(body).jsonObject
    } catch (failure: SerializationException) {
        throw IOException("Model list response is not valid JSON", failure)
    } catch (failure: IllegalArgumentException) {
        throw IOException("Model list response is not a JSON object", failure)
    }
    if (protocol == ScoreApiProtocol.GEMINI_NATIVE) {
        val geminiModels = root["models"] as? JsonArray
        if (geminiModels != null) {
            return geminiModels.mapNotNull { item ->
                val obj = item as? JsonObject ?: return@mapNotNull null
                val methods = (obj["supportedGenerationMethods"] as? JsonArray)
                    ?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
                if (!methods.isNullOrEmpty() && "generateContent" !in methods) return@mapNotNull null
                (obj["name"] as? JsonPrimitive)?.contentOrNull
                    ?.trim()?.removePrefix("models/")?.takeIf(String::isNotEmpty)
            }.distinct().sorted()
        }
    }
    val data = root["data"] as? JsonArray
        ?: throw IOException("Model list response has no data array")
    return data.mapNotNull { item ->
        (item as? JsonObject)?.get("id")?.let { it as? JsonPrimitive }?.contentOrNull
            ?.trim()?.takeIf(String::isNotEmpty)
    }.distinct().sorted()
}

internal fun scoreModelsEndpoint(baseUrl: String, apiProtocol: String = ""): URI {
    val base = parseBaseUri(baseUrl)
    val protocol = resolveScoreApiProtocol(base, apiProtocol)
    val path = base.rawPath.orEmpty().trimEnd('/')
    val endpoint = when (protocol) {
        ScoreApiProtocol.CHAT_COMPLETIONS, ScoreApiProtocol.RESPONSES -> {
            if (path.endsWith("/models")) {
                path
            } else {
                val stripped = when {
                    path.endsWith("/chat/completions") -> path.removeSuffix("/chat/completions")
                    path.endsWith("/responses") -> path.removeSuffix("/responses")
                    path.endsWith("/messages") -> path.removeSuffix("/messages")
                    else -> path
                }
                when {
                    stripped.endsWith("/v") -> "${stripped}1/models"
                    hasVersionOrOpenAiSuffix(stripped) -> "$stripped/models"
                    else -> "$stripped/v1/models"
                }
            }
        }
        ScoreApiProtocol.ANTHROPIC_MESSAGES -> {
            if (path.endsWith("/models")) {
                path
            } else {
                val stripped = when {
                    path.endsWith("/messages") -> path.removeSuffix("/messages")
                    path.endsWith("/chat/completions") -> path.removeSuffix("/chat/completions")
                    path.endsWith("/responses") -> path.removeSuffix("/responses")
                    else -> path
                }
                when {
                    stripped.endsWith("/v") -> "${stripped}1/models"
                    hasVersionSuffix(stripped) -> "$stripped/models"
                    else -> "$stripped/v1/models"
                }
            }
        }
        ScoreApiProtocol.GEMINI_NATIVE -> {
            val stripped = when {
                path.contains("/models/") && (path.contains(":streamGenerateContent") || path.contains(":generateContent")) ->
                    path.substringBefore("/models/")
                path.endsWith("/models") -> path.removeSuffix("/models")
                else -> path
            }
            when {
                stripped.endsWith("/v") -> "${stripped}1beta/models"
                hasVersionSuffix(stripped) -> "$stripped/models"
                else -> "$stripped/v1beta/models"
            }
        }
    }
    return URI("${base.scheme}://${base.rawAuthority}$endpoint")
}

/** Fixed destinations for personal credentials. ChatGPT uses its separate Responses session. */
@Serializable
enum class ScorePlan(
    val label: String,
    val base: String,
    val keysUrl: String?,
    val protocol: String = ScoreApiConfig.PROTOCOL_OPENAI_CHAT,
    val modelsBase: String = base
) {
    POE("Poe", "https://api.poe.com/v1", "https://poe.com/api/keys"),
    NANOGPT("NanoGPT", "https://nano-gpt.com/api/subscription/v1", "https://nano-gpt.com/api"),
    MISTRAL("Mistral", "https://api.mistral.ai/openai/v1", "https://console.mistral.ai/api-keys",
        modelsBase = "https://api.mistral.ai/v1"),
    MINIMAX_CN("MiniMax M Plan · CN", "https://api.minimax.cn/anthropic/v1",
        "https://platform.minimax.cn/console/plan", ScoreApiConfig.PROTOCOL_ANTHROPIC),
    MINIMAX("MiniMax M Plan · Global", "https://api.minimax.io/anthropic/v1",
        "https://platform.minimax.io/console/plan", ScoreApiConfig.PROTOCOL_ANTHROPIC),
    OLLAMA("Ollama Cloud", "https://ollama.com/v1", "https://ollama.com/settings/keys"),
    HUGGING_FACE("Hugging Face", "https://router.huggingface.co/v1", "https://huggingface.co/settings/tokens"),
    COPILOT("GitHub Copilot", "http://127.0.0.1:41739/v1", null),
    OPENROUTER("OpenRouter", "https://openrouter.ai/api/v1", "https://openrouter.ai/settings/keys");

    fun acceptsKey(key: String): Boolean = key.isNotEmpty() && key.all { it.code in 33..126 } &&
        (this != COPILOT || key.matches(Regex("[a-zA-Z0-9-]+[.][a-zA-Z0-9_-]{32,}")))

    fun config(key: String, model: String) = ScoreApiConfig(
        base, key, model, apiProtocol = protocol, plan = this
    )
}

@Serializable
class ScoreApiConfig(
    val baseUrl: String,
    val apiKey: String,
    val model: String,
    val effort: String = "",
    val apiProtocol: String = PROTOCOL_AUTO,
    val backgroundModeEnabled: Boolean = false,
    val chatGptClientId: String? = null,
    val plan: ScorePlan? = null
) {
    val subscription: Boolean get() = chatGptClientId != null
    @kotlinx.serialization.Transient
    internal var subscriptionToken: (() -> String)? = null

    fun endpoint(): URI {
        val base = parseBaseUri(baseUrl)
        val trimmedModel = model.trim()
        require(trimmedModel.isNotBlank() && apiKey.all { it.code in 33..126 })
        require(effort in efforts)
        if (plan != null) {
            require(!subscription && baseUrl == plan.base && apiProtocol == plan.protocol)
            require(plan.acceptsKey(apiKey) && !backgroundModeEnabled)
        }
        if (subscription) {
            require(baseUrl == CHATGPT_BASE && apiProtocol == PROTOCOL_OPENAI_RESPONSES)
            require(apiKey.isEmpty() && !chatGptClientId.isNullOrBlank())
        }
        val resolved = resolveScoreApiProtocol(base, apiProtocol)
        val path = base.rawPath.orEmpty().trimEnd('/')
        if (resolved == ScoreApiProtocol.GEMINI_NATIVE) {
            if (path.endsWith(":streamGenerateContent")) {
                return URI("${base.scheme}://${base.rawAuthority}$path?alt=sse")
            }
            if (path.endsWith(":generateContent")) {
                return URI("${base.scheme}://${base.rawAuthority}$path")
            }
            val modelId = trimmedModel.removePrefix("models/")
            require(
                modelId.isNotEmpty() &&
                    modelId.none { it.isWhitespace() || it == '/' || it == '\\' || it == '?' || it == '#' } &&
                    !modelId.contains("..")
            )
            val stripped = path.removeSuffix("/models")
            val prefix = when {
                stripped.endsWith("/v") -> "${stripped}1beta"
                hasVersionSuffix(stripped) -> stripped
                else -> "$stripped/v1beta"
            }
            return URI("${base.scheme}://${base.rawAuthority}$prefix/models/$modelId:streamGenerateContent?alt=sse")
        }
        val endpoint = when (resolved) {
            ScoreApiProtocol.CHAT_COMPLETIONS -> when {
                path.endsWith("/chat/completions") -> path
                path.endsWith("/responses") -> path.removeSuffix("/responses") + "/chat/completions"
                path.endsWith("/messages") -> path.removeSuffix("/messages") + "/chat/completions"
                path.endsWith("/v") -> path + "1/chat/completions"
                hasVersionOrOpenAiSuffix(path) -> "$path/chat/completions"
                else -> "$path/v1/chat/completions"
            }
            ScoreApiProtocol.RESPONSES -> when {
                path.endsWith("/responses") -> path
                path.endsWith("/chat/completions") -> path.removeSuffix("/chat/completions") + "/responses"
                path.endsWith("/messages") -> path.removeSuffix("/messages") + "/responses"
                path.endsWith("/v") -> path + "1/responses"
                hasVersionOrOpenAiSuffix(path) -> "$path/responses"
                else -> "$path/v1/responses"
            }
            ScoreApiProtocol.ANTHROPIC_MESSAGES -> when {
                path.endsWith("/messages") -> path
                path.endsWith("/chat/completions") -> path.removeSuffix("/chat/completions") + "/messages"
                path.endsWith("/responses") -> path.removeSuffix("/responses") + "/messages"
                path.endsWith("/v") -> path + "1/messages"
                hasVersionSuffix(path) -> "$path/messages"
                else -> "$path/v1/messages"
            }
            ScoreApiProtocol.GEMINI_NATIVE -> error("Unreachable")
        }
        return URI(base.scheme + "://" + base.rawAuthority + endpoint)
    }

    fun resolvedProtocol(): ScoreApiProtocol = resolveScoreApiProtocol(parseBaseUri(baseUrl), apiProtocol)

    internal fun protocol(): ScoreApiProtocol = resolvedProtocol()

    /** Background mode is restricted to the official OpenAI Responses endpoint. */
    fun backgroundModeAvailable(): Boolean = runCatching {
        val base = parseBaseUri(baseUrl)
        !subscription && plan == null && base.scheme.equals("https", ignoreCase = true) &&
            base.host.equals("api.openai.com", ignoreCase = true) &&
            resolvedProtocol() == ScoreApiProtocol.RESPONSES
    }.getOrDefault(false)

    internal fun usesBackgroundMode(): Boolean = backgroundModeEnabled && backgroundModeAvailable()

    companion object {
        const val CHATGPT_BASE = "https://api.openai.com/v1"
        const val PROTOCOL_AUTO = ""
        const val PROTOCOL_OPENAI_CHAT = "openai_chat"
        const val PROTOCOL_OPENAI_RESPONSES = "openai_responses"
        const val PROTOCOL_ANTHROPIC = "anthropic"
        const val PROTOCOL_GEMINI = "gemini"

        val efforts = listOf("", "minimal", "low", "medium", "high", "xhigh", "none")
        val protocols = listOf(
            PROTOCOL_AUTO,
            PROTOCOL_OPENAI_CHAT,
            PROTOCOL_OPENAI_RESPONSES,
            PROTOCOL_ANTHROPIC,
            PROTOCOL_GEMINI
        )
        val presets = listOf(
            ScoreApiPreset("openai", "https://api.openai.com/v1", PROTOCOL_AUTO, "gpt-4o"),
            ScoreApiPreset("claude", "https://api.anthropic.com", PROTOCOL_ANTHROPIC, "claude-sonnet-4-5"),
            ScoreApiPreset("gemini", "https://generativelanguage.googleapis.com", PROTOCOL_GEMINI, "gemini-2.5-flash"),
            ScoreApiPreset("deepseek", "https://api.deepseek.com", PROTOCOL_OPENAI_CHAT, "deepseek-chat"),
            ScoreApiPreset("dashscope", "https://dashscope.aliyuncs.com/compatible-mode/v1", PROTOCOL_OPENAI_CHAT, "qwen-vl-max"),
            ScoreApiPreset("zhipu", "https://open.bigmodel.cn/api/paas/v4", PROTOCOL_OPENAI_CHAT, "glm-4.6v"),
            ScoreApiPreset("ark", "https://ark.cn-beijing.volces.com/api/v3", PROTOCOL_OPENAI_CHAT, "doubao-1-5-vision-pro-32k-250115"),
            ScoreApiPreset("kimi", "https://api.moonshot.cn/v1", PROTOCOL_OPENAI_CHAT, "kimi-latest"),
            ScoreApiPreset("siliconflow", "https://api.siliconflow.cn/v1", PROTOCOL_OPENAI_CHAT, "Qwen/Qwen2.5-VL-72B-Instruct"),
            ScoreApiPreset("openrouter", "https://openrouter.ai/api/v1", PROTOCOL_OPENAI_CHAT, "google/gemini-2.5-flash"),
            ScoreApiPreset("ollama", "http://127.0.0.1:11434/v1", PROTOCOL_OPENAI_CHAT, "qwen2.5vl")
        )
    }
}

/** Stores the settings as a single encrypted record. A blank key in an edit retains the stored key. */
class ScoreApiConfigStore(context: Context, private val alias: String = "score-calibration-v1") {
    private val record = EncryptedScoreRecord(context, alias)
    private val profiles = (ScorePlan.entries + null).associateWith { plan ->
        EncryptedScoreRecord(context, "$alias-${plan?.name ?: "api"}")
    }
    val chatGpt = ChatGptSession(context, "$alias-chatgpt")

    @Synchronized
    fun read(): ScoreApiConfig? {
        val config = record.read()?.let { Json.decodeFromString<ScoreApiConfig>(it) } ?: return null
        config.chatGptClientId?.let { id -> config.subscriptionToken = { chatGpt.accessToken(id) } }
        return config
    }

    @Synchronized
    fun apiSettings(plan: ScorePlan? = null): ScoreApiConfig? = profile(read(), plan)

    @Synchronized
    fun planSettings(): Map<ScorePlan, ScoreApiConfig> {
        val active = read()
        return ScorePlan.entries.mapNotNull { plan -> profile(active, plan)?.let { plan to it } }.toMap()
    }

    private fun profile(active: ScoreApiConfig?, plan: ScorePlan?): ScoreApiConfig? {
        if (active != null && !active.subscription && active.plan == plan) return active
        return profiles.getValue(plan).read()?.let {
            Json.decodeFromString<ScoreApiConfig>(it).also { saved ->
                require(!saved.subscription && saved.plan == plan)
                saved.endpoint()
            }
        }
    }

    @Synchronized
    fun save(config: ScoreApiConfig) {
        config.endpoint()
        val old = read()
        val saved = if (!config.subscription && config.plan == null && config.apiKey.isEmpty()) {
            ScoreApiConfig(
                config.baseUrl, apiSettings()?.apiKey.orEmpty(), config.model, config.effort,
                config.apiProtocol, config.backgroundModeEnabled
            )
        } else config
        if (saved.subscription) require(chatGpt.activeClient() == saved.chatGptClientId)
        if (old != null && !old.subscription && (saved.subscription || old.plan != saved.plan)) {
            profiles.getValue(old.plan).write(Json.encodeToString(old))
        }
        record.write(Json.encodeToString(saved))
        if (!saved.subscription) profiles.getValue(saved.plan).clear()
    }

    @Synchronized
    fun clear() {
        record.clear()
        profiles.values.forEach { it.clear() }
        chatGpt.clear()
    }
}

internal class EncryptedScoreRecord(context: Context, private val alias: String) {
    private val file = AtomicFile(File(context.noBackupFilesDir, alias))

    @Synchronized
    fun read(): String? {
        val bytes = try { file.readFully() } catch (_: java.io.FileNotFoundException) { return null }
        require(bytes.size >= 12 + 16)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(false), GCMParameterSpec(128, bytes.copyOfRange(0, 12)))
        return cipher.doFinal(bytes, 12, bytes.size - 12).decodeToString()
    }

    @Synchronized
    fun write(value: String) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key(true))
        require(cipher.iv.size == 12)
        val encrypted = cipher.doFinal(value.encodeToByteArray())
        val out = file.startWrite()
        try {
            out.write(cipher.iv)
            out.write(encrypted)
            file.finishWrite(out)
        } catch (failure: Exception) {
            file.failWrite(out)
            throw failure
        }
    }

    @Synchronized
    fun clear() {
        file.delete()
        keyStore().deleteEntry(alias)
    }

    private fun keyStore() = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

    private fun key(create: Boolean): SecretKey {
        val existing = keyStore().getKey(alias, null)
        if (existing is SecretKey) return existing
        check(create)
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
            generateKey()
        }
    }
}
