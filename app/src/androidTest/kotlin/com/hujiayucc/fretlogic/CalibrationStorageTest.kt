package com.hujiayucc.fretlogic

import androidx.test.platform.app.InstrumentationRegistry
import com.hujiayucc.fretlogic.core.score.ScoreApiConfig
import com.hujiayucc.fretlogic.core.score.ScorePlan
import com.hujiayucc.fretlogic.core.score.ScoreApiConfigStore
import java.io.File
import java.util.UUID
import org.junit.Assert.*
import org.junit.Test
import androidx.core.net.toUri
import java.net.Socket
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking

class CalibrationStorageTest {
    @Test fun planProfilesNeverReplaceTheApiKeyAndClearTogether() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        fun credential(plan: ScorePlan) = "test." + plan.name.padEnd(32, 'x')
        val alias = "score-profiles-${UUID.randomUUID()}"
        val store = ScoreApiConfigStore(context, alias)
        try {
            store.save(ScoreApiConfig("https://example.invalid", "ordinary", "m"))
            ScorePlan.entries.forEach { store.save(it.config(credential(it), "m")) }
            val reopened = ScoreApiConfigStore(context, alias)
            assertEquals("ordinary", reopened.apiSettings()?.apiKey)
            ScorePlan.entries.forEach { assertEquals(credential(it), reopened.apiSettings(it)?.apiKey) }
            reopened.save(ScoreApiConfig("https://example.invalid", "", "m"))
            assertEquals("ordinary", store.read()?.apiKey)
        } finally {
            store.clear()
        }
        ScorePlan.entries.forEach { assertNull(store.apiSettings(it)) }
    }

    @Test fun configurationRoundTripsInKeystoreAndCanBeRemoved() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val alias = "score-calibration-test-${UUID.randomUUID()}"
        val first = ScoreApiConfigStore(context, alias)
        val second = ScoreApiConfigStore(context, alias)
        val file = File(context.noBackupFilesDir, alias)
        try {
            assertNull(first.read())
            first.save(ScoreApiConfig("http://localhost/v1", "", "local-model"))
            assertEquals("", second.read()?.apiKey)
            val config = ScoreApiConfig("https://example.invalid/v1", "test-only-credential", "model-a", "medium")
            first.save(config)
            val bytes = file.readBytes()
            assertFalse(bytes.decodeToString().contains(config.apiKey))
            val restored = requireNotNull(second.read())
            assertEquals(config.endpoint(), restored.endpoint())
            assertEquals(config.apiKey, restored.apiKey)
            assertEquals(config.model, restored.model)
            assertEquals(config.effort, restored.effort)
            val edit = ScoreApiConfig("https://another.invalid/v1/responses", "", "model-b", "high")
            second.save(edit)
            val edited = requireNotNull(first.read())
            assertEquals(config.apiKey, edited.apiKey)
            assertEquals(edit.endpoint(), edited.endpoint())
            assertEquals(edit.model, edited.model)
            assertEquals(edit.effort, edited.effort)
            val replacement = ScoreApiConfig("https://another.invalid/v1", "replacement-key", "model-b")
            second.save(replacement)
            assertEquals(replacement.apiKey, first.read()?.apiKey)
            val corrupt = file.readBytes()
            corrupt[corrupt.lastIndex] = (corrupt.last().toInt() xor 1).toByte()
            file.writeBytes(corrupt)
            assertTrue(runCatching { second.read() }.isFailure)
            first.clear()
            assertFalse(file.exists())
            assertNull(second.read())
        } finally {
            first.clear()
        }
    }

    @Test fun declinedBrowserAuthorizationLeavesApiSettingsIntact() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val store = ScoreApiConfigStore(context, "score-login-test-${UUID.randomUUID()}")
        try {
            store.save(ScoreApiConfig("http://localhost/v1", "", "local-model"))
            var opened = false
            val result = runCatching {
                store.chatGpt.signIn("Test") { url ->
                    val uri = url.toUri()
                    assertEquals("auth.openai.com", uri.host)
                    assertEquals("S256", uri.getQueryParameter("code_challenge_method"))
                    val callback = requireNotNull(uri.getQueryParameter("redirect_uri")).toUri()
                    assertEquals("127.0.0.1", callback.host)
                    val state = requireNotNull(uri.getQueryParameter("state"))
                    opened = true
                    launch(Dispatchers.IO) {
                        Socket("127.0.0.1", callback.port).use { socket ->
                            socket.getOutputStream().write(
                                "GET /auth/callback?error=access_denied&state=$state HTTP/1.1\r\n\r\n".encodeToByteArray()
                            )
                        }
                    }
                }
            }
            assertTrue(opened)
            assertTrue(result.exceptionOrNull() is IllegalArgumentException)
            assertNull(store.chatGpt.activeClient())
            assertEquals("local-model", store.read()?.model)
        } finally {
            store.clear()
        }
    }
}
