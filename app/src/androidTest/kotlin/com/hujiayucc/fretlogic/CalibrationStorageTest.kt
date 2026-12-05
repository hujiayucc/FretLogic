package com.hujiayucc.fretlogic

import androidx.test.platform.app.InstrumentationRegistry
import com.hujiayucc.fretlogic.core.score.ScoreApiConfig
import com.hujiayucc.fretlogic.core.score.ScoreApiConfigStore
import java.io.File
import java.util.UUID
import org.junit.Assert.*
import org.junit.Test

class CalibrationStorageTest {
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
}
