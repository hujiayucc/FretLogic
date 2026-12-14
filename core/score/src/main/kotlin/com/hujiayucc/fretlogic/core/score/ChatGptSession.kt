package com.hujiayucc.fretlogic.core.score

import android.content.Context
import java.math.BigInteger
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.ServerSocket
import java.net.SocketTimeoutException
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.KeyFactory
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.Signature
import java.security.spec.RSAPublicKeySpec
import java.util.Base64
import java.util.UUID
import kotlinx.coroutines.*
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.*

private const val issuer = "https://auth.openai.com"
private const val resource = ScoreApiConfig.CHATGPT_BASE
private const val permission = "chatgpt.tokens.use.direct"
private const val registration = "dynamic_agent_client"
private const val tokenUrl = "$issuer/api/accounts/oauth/token"
private val decoder = Base64.getUrlDecoder()
private fun encoded(bytes: ByteArray) = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
private fun randomValue() = encoded(ByteArray(32).also { SecureRandom().nextBytes(it) })
private fun form(values: Map<String, String>) = values.entries.joinToString("&") {
    "${it.key}=${URLEncoder.encode(it.value, "UTF-8")}"
}
private fun JsonObject.field(key: String) = (get(key) as? JsonPrimitive)?.contentOrNull
private fun JsonObject.required(key: String) = requireNotNull(field(key)?.takeIf { it.isNotBlank() })

internal fun verifyChatGptIdentity(
    token: String, client: String, nonce: String, keys: JsonObject, now: Long
): String {
    val parts = token.split('.')
    require(parts.size == 3)
    fun part(index: Int) = Json.parseToJsonElement(decoder.decode(parts[index]).decodeToString()).jsonObject
    val header = part(0)
    require(header.required("alg") == "RS256")
    val kid = header.required("kid")
    val jwk = keys.getValue("keys").jsonArray.map { it.jsonObject }.single { it.field("kid") == kid }
    require(jwk.required("kty") == "RSA" && (jwk.field("alg") ?: "RS256") == "RS256" &&
        (jwk.field("use") ?: "sig") == "sig")
    fun number(key: String) = BigInteger(1, decoder.decode(jwk.required(key)))
    val key = KeyFactory.getInstance("RSA").generatePublic(RSAPublicKeySpec(number("n"), number("e")))
    require(Signature.getInstance("SHA256withRSA").run {
        initVerify(key)
        update("${parts[0]}.${parts[1]}".encodeToByteArray())
        verify(decoder.decode(parts[2]))
    })
    val claims = part(1)
    require(claims.required("iss") == issuer && claims.required("nonce") == nonce)
    val aud = claims.getValue("aud")
    val audience = if (aud is JsonArray) aud.map { it.jsonPrimitive.content } else listOf(aud.jsonPrimitive.content)
    require(client in audience && (audience.size == 1 || claims.field("azp") == client))
    require((claims.field("azp") ?: client) == client)
    require(claims.required("exp").toLong() > now && claims.required("iat").toLong() <= now + 30)
    require((claims.field("nbf")?.toLong() ?: 0) <= now + 30)
    return claims.required("sub")
}

private fun request(url: String, fields: Map<String, String>? = null, bearer: String? = null): JsonObject {
    val uri = URI(url)
    require(uri.scheme == "https" && uri.rawAuthority in setOf("auth.openai.com", "api.openai.com"))
    return authJson(uri, fields?.let(::form), "application/x-www-form-urlencoded", bearer)
}

private fun authJson(uri: URI, payload: String?, contentType: String, bearer: String? = null): JsonObject {
    val connection = uri.toURL().openConnection() as HttpURLConnection
    try {
        connection.instanceFollowRedirects = false
        connection.connectTimeout = 15_000
        connection.readTimeout = 20_000
        connection.useCaches = false
        if (bearer != null) connection.setRequestProperty("Authorization", "Bearer $bearer")
        if (payload != null) {
            connection.requestMethod = "POST"
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", contentType)
            val bytes = payload.encodeToByteArray()
            connection.setFixedLengthStreamingMode(bytes.size)
            connection.outputStream.use { it.write(bytes) }
        }
        if (connection.responseCode !in 200..299) throw ScoreHttpException(connection.responseCode)
        val body = connection.inputStream.bufferedReader().use { reader ->
            val buffer = CharArray(8192)
            buildString {
                while (true) {
                    val n = reader.read(buffer)
                    if (n < 0) break
                    require(length + n <= 4_000_000)
                    append(buffer, 0, n)
                }
            }
        }
        return if (body.isBlank()) JsonObject(emptyMap()) else Json.parseToJsonElement(body).jsonObject
    } finally {
        connection.disconnect()
    }
}

internal fun chatGptCallback(target: String, state: String, registered: String?): Pair<String, String>? {
    if (!target.startsWith("/auth/callback?")) return null
    val fields = callbackFields(target)
    if (fields["state"] != state) return null
    require("error" !in fields)
    val client = requireNotNull(fields["client_id"] ?: registered)
    require(client.isNotBlank() && client != registration && (registered == null || registered == client))
    return client to requireNotNull(fields["code"]?.takeIf { it.isNotBlank() })
}

private fun callbackFields(target: String): Map<String, String> {
    val fields = mutableMapOf<String, String>()
    for (pair in target.substringAfter('?').split('&')) {
        val name = URLDecoder.decode(pair.substringBefore('='), "UTF-8")
        require(fields.put(name, URLDecoder.decode(pair.substringAfter('=', ""), "UTF-8")) == null)
    }
    return fields
}

internal fun openRouterCallback(target: String, nonce: String): String? {
    if (!target.startsWith("/openrouter/$nonce?")) return null
    val fields = callbackFields(target)
    require("error" !in fields)
    return requireNotNull(fields["code"]?.takeIf { it.isNotBlank() })
}

suspend fun authorizeOpenRouter(returnMessage: String, openBrowser: (String) -> Unit): String = withContext(Dispatchers.IO) {
    val nonce = randomValue()
    val verifier = randomValue()
    val code = ServerSocket(0, 4, InetAddress.getByName("127.0.0.1")).use { listener ->
        val params = form(mapOf(
            "callback_url" to "http://localhost:${listener.localPort}/openrouter/$nonce",
            "code_challenge_method" to "S256",
            "code_challenge" to encoded(MessageDigest.getInstance("SHA-256").digest(verifier.encodeToByteArray()))
        ))
        withContext(Dispatchers.Main) { openBrowser("https://openrouter.ai/auth?$params") }
        withTimeoutOrNull(300_000) {
            listener.callback(returnMessage) { openRouterCallback(it, nonce) }
        } ?: error("Authorization timed out")
    }
    val payload = buildJsonObject {
        put("code", code)
        put("code_verifier", verifier)
        put("code_challenge_method", "S256")
    }
    authJson(URI("https://openrouter.ai/api/v1/auth/keys"), payload.toString(), "application/json")
        .required("key").also { key -> require(key.all { it.code in 33..126 }) }
}

private suspend fun <T : Any> ServerSocket.callback(returnMessage: String, parse: (String) -> T?): T {
    soTimeout = 500
    while (true) {
        currentCoroutineContext().ensureActive()
        val incoming = try { accept() } catch (_: SocketTimeoutException) { continue }
        incoming.use { socket ->
            socket.soTimeout = 2000
            val reader = socket.getInputStream().bufferedReader()
            val line = try {
                buildString {
                    while (length < 16384) {
                        val ch = reader.read()
                        if (ch == -1 || ch == 10 || ch == 13) break
                        append(ch.toChar())
                    }
                }
            } catch (_: SocketTimeoutException) { "" }
            val result = if (line.startsWith("GET ")) {
                parse(line.substringAfter(' ').substringBefore(' '))
            } else null
            val status = if (result != null) "200 OK" else "400 Bad Request"
            val body = if (result != null) returnMessage else ""
            socket.getOutputStream().write(("HTTP/1.1 $status\r\nCache-Control: no-store\r\n" +
                "Content-Type: text/plain\r\nContent-Length: ${body.encodeToByteArray().size}\r\nConnection: close\r\n\r\n$body").encodeToByteArray())
            if (result != null) return result
        }
    }
}

@Serializable
private class Credentials(
    val host: String = "urn:uuid:${UUID.randomUUID()}",
    val client: String? = null, val subject: String? = null,
    val access: String = "", val refresh: String = "", val identity: String = "",
    val expires: Long = 0, val scopes: String = ""
) {
    fun updated(tokens: JsonObject, now: Long): Credentials {
        val granted = tokens.field("scope") ?: scopes
        require(permission in granted.split(' ') && tokens.required("token_type").equals("Bearer", true))
        val lifetime = tokens.required("expires_in").toLong()
        require(lifetime > 0)
        return Credentials(host, client, subject, tokens.required("access_token"),
            tokens.field("refresh_token") ?: refresh.ifBlank { error("Missing refresh token") },
            tokens.field("id_token") ?: identity, now + lifetime, granted)
    }
}

/** Only used on explicit account actions or for a user-initiated score request. */
class ChatGptSession internal constructor(context: Context, alias: String) {
    private val storage = EncryptedScoreRecord(context, alias)
    private fun now() = System.currentTimeMillis() / 1000
    private fun read() = storage.read()?.let { Json.decodeFromString<Credentials>(it) }
    private fun save(value: Credentials) = storage.write(Json.encodeToString(value))

    @Synchronized fun activeClient(): String? = read()?.takeIf { it.access.isNotBlank() }?.client
    @Synchronized internal fun clear() = storage.clear()

    class Login internal constructor(val client: String, val firstRegistration: Boolean)

    suspend fun signIn(returnMessage: String, openBrowser: (String) -> Unit): Login = withContext(Dispatchers.IO) {
        val old = synchronized(this@ChatGptSession) { read() ?: Credentials().also(::save) }
        val verifier = randomValue()
        val state = randomValue()
        val nonce = randomValue()
        val listener = ServerSocket(0, 4, InetAddress.getByName("127.0.0.1"))
        val redirect = "http://127.0.0.1:${listener.localPort}/auth/callback"
        val (client, code) = listener.use {
            val params = mutableMapOf(
                "client_id" to (old.client ?: registration), "ext_agent_host_id" to old.host,
                "response_type" to "code", "redirect_uri" to redirect, "resource" to resource,
                "scope" to "openid profile email offline_access resource.invoke $permission",
                "state" to state, "nonce" to nonce, "code_challenge_method" to "S256",
                "code_challenge" to encoded(MessageDigest.getInstance("SHA-256").digest(verifier.encodeToByteArray()))
            )
            if (old.client == null) params["agent_name_hint"] = "FretLogic"
            if (old.identity.isNotBlank()) params["id_token_hint"] = old.identity
            withContext(Dispatchers.Main) { openBrowser("$issuer/api/accounts/authorize?${form(params)}") }
            withTimeoutOrNull(300_000) { listener.callback(returnMessage) { chatGptCallback(it, state, old.client) } } ?: error("Authorization timed out")
        }
        val tokens = request(tokenUrl, mapOf("client_id" to client, "code" to code, "grant_type" to "authorization_code",
            "code_verifier" to verifier, "redirect_uri" to redirect, "resource" to resource))
        val subject = verifyChatGptIdentity(tokens.required("id_token"), client, nonce,
            request("$issuer/.well-known/jwks.json"), now())
        require(old.subject == null || old.subject == subject)
        ensureActive()
        synchronized(this@ChatGptSession) {
            require(read()?.host == old.host)
            save(Credentials(old.host, client, subject).updated(tokens, now()))
        }
        Login(client, old.subject == null)
    }

    @Synchronized internal fun accessToken(client: String): String {
        val current = read()?.takeIf { it.client == client && it.access.isNotEmpty() } ?: throw MissingScoreApiConfig()
        if (current.expires > now() + 90) return current.access
        val tokens = request(tokenUrl, mapOf("grant_type" to "refresh_token", "client_id" to client,
            "refresh_token" to current.refresh, "resource" to resource))
        val fresh = current.updated(tokens, now())
        save(fresh)
        return fresh.access
    }

    fun models(client: String): List<String> {
        val root = request("$resource/models", bearer = accessToken(client))
        return root.getValue("models").jsonArray.mapNotNull {
            it.jsonObject.takeIf { model -> model.field("visibility") == "list" }?.required("slug")
        }.distinct()
    }

    @Synchronized fun signOut(): Boolean {
        val current = read() ?: return true
        if (current.refresh.isBlank()) return true
        try {
            repeat(2) { attempt ->
                try {
                    val url = request("$issuer/.well-known/openid-configuration").required("revocation_endpoint")
                    require(URI(url).rawAuthority == "auth.openai.com")
                    request(url, mapOf("token" to current.refresh, "token_type_hint" to "refresh_token",
                        "client_id" to requireNotNull(current.client)))
                    return true
                } catch (failure: Exception) {
                    if (failure is ScoreHttpException && failure.status < 500) return false
                    if (attempt == 0) Thread.sleep(500)
                }
            }
            return false
        } finally {
            save(Credentials(current.host, current.client, current.subject))
        }
    }
}
