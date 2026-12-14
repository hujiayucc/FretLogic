package com.hujiayucc.fretlogic.core.score

import java.security.KeyPairGenerator
import java.security.Signature
import java.security.interfaces.RSAPublicKey
import java.util.Base64
import kotlinx.serialization.json.*
import kotlin.test.*

class ChatGptSessionTest {
    @Test fun callbackRequiresMatchingStateAndRegistration() {
        val target = "/auth/callback?state=one&code=a%2Bb&client_id=test"
        assertEquals("test" to "a+b", chatGptCallback(target, "one", null))
        assertNull(chatGptCallback(target, "two", null))
        assertFails { chatGptCallback(target, "one", "another") }
        assertFails { chatGptCallback("$target&code=two", "one", null) }
        assertFails { chatGptCallback("$target&error=access_denied", "one", null) }
        assertFails { chatGptCallback("/auth/callback?state=one&code=test", "one", null) }
    }

    @Test fun signedIdentityIsBoundToNonceClientIssuerAndExpiry() {
        val pair = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
        val key = pair.public as RSAPublicKey
        fun b64(bytes: ByteArray) = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
        val keys = buildJsonObject {
            putJsonArray("keys") {
                addJsonObject {
                    put("kid", "test")
                    put("kty", "RSA")
                    put("n", b64(key.modulus.toByteArray()))
                    put("e", b64(key.publicExponent.toByteArray()))
                }
            }
        }
        val header = b64("""{"alg":"RS256","kid":"test"}""".encodeToByteArray())
        fun jwt(issuer: String): String {
            val payload = """{"iss":"$issuer","sub":"user","aud":"app","nonce":"nonce","exp":100,"iat":1}"""
            val data = "$header.${b64(payload.encodeToByteArray())}"
            val signature = Signature.getInstance("SHA256withRSA").run {
                initSign(pair.private)
                update(data.encodeToByteArray())
                sign()
            }
            return "$data.${b64(signature)}"
        }
        val valid = jwt("https://auth.openai.com")
        assertEquals("user", verifyChatGptIdentity(valid, "app", "nonce", keys, 50))
        assertFails { verifyChatGptIdentity(valid, "app", "bad", keys, 50) }
        assertFails { verifyChatGptIdentity(valid, "other", "nonce", keys, 50) }
        assertFails { verifyChatGptIdentity(valid, "app", "nonce", keys, 100) }
        assertFails { verifyChatGptIdentity(jwt("https://example.invalid"), "app", "nonce", keys, 50) }
        assertFails { verifyChatGptIdentity(valid.dropLast(16), "app", "nonce", keys, 50) }
    }

    @Test fun planRequiresOfficialEndpointAndSuccessfulTerminalEvent() {
        assertFails { ScoreApiConfig("https://proxy.invalid/v1", "", "m",
            apiProtocol = ScoreApiConfig.PROTOCOL_OPENAI_RESPONSES, chatGptClientId = "id").endpoint() }
        fun stream(end: String) = readScoreReply(
            ("data: {\"type\":\"response.output_text.delta\",\"delta\":\"{}\"}\n\ndata: $end\n\n").reader().buffered(),
            "text/event-stream", {}, ScoreApiProtocol.RESPONSES, ScoreRequestOptions(requireCompletedEvent = true)
        )
        assertEquals("{}", stream("""{"type":"response.completed","response":{"status":"completed"}}"""))
        assertEquals(R.string.ai_issue_disconnect, assertFailsWith<ScoreIssue> { stream("[DONE]") }.reason)
        assertEquals(R.string.ai_issue_plan_limit, assertFailsWith<ScoreIssue> {
            stream("""{"type":"response.failed","response":{"error":{"code":"subscription_sharing_usage_limit_exceeded"}}}""")
        }.reason)
    }
}
