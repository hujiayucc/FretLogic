package com.hujiayucc.fretlogic.core.score

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue
import kotlinx.serialization.encodeToString

class ScoreCheckpointTest {
    private val fingerprint = scoreCheckpointConfigFingerprint(
        endpoint = "https://api.openai.com/v1/responses",
        model = "gpt-test",
        protocol = ScoreApiProtocol.RESPONSES,
        reasoningEffort = "medium",
        backgroundModeEnabled = false
    )

    @Test
    fun checkpointIsVersionedAndContainsNoCredentialField() {
        val checkpoint = checkpoint(createdAt = 1_000L)
        val encoded = kotlinx.serialization.json.Json.encodeToString(ScoreCheckpoint.serializer(), checkpoint)

        assertEquals(ScoreCheckpoint.CURRENT_SCHEMA_VERSION, checkpoint.schemaVersion)
        assertTrue("configFingerprint" in encoded)
        assertFalse("apiKey" in encoded)
        assertFalse("secret" in encoded)
    }

    @Test
    fun configurationFingerprintChangesForEveryInferenceSetting() {
        fun fingerprint(
            endpoint: String = "https://api.openai.com/v1/responses",
            model: String = "gpt-test",
            protocol: ScoreApiProtocol = ScoreApiProtocol.RESPONSES,
            effort: String = "medium",
            background: Boolean = false
        ) = scoreCheckpointConfigFingerprint(endpoint, model, protocol, effort, background)

        val original = fingerprint()
        assertEquals(original, fingerprint())
        assertNotEquals(original, fingerprint(endpoint = "https://relay.example/v1/responses"))
        assertNotEquals(original, fingerprint(model = "other-model"))
        assertNotEquals(original, fingerprint(protocol = ScoreApiProtocol.CHAT_COMPLETIONS))
        assertNotEquals(original, fingerprint(effort = "high"))
        assertNotEquals(original, fingerprint(background = true))
    }

    @Test
    fun checkpointExpiresAtTwentyFourHoursAndRejectsFarFutureClockValues() {
        val checkpoint = checkpoint(createdAt = 2_000L)
        assertFalse(isScoreCheckpointExpired(checkpoint, checkpoint.createdAtEpochMs))
        assertFalse(isScoreCheckpointExpired(
            checkpoint,
            checkpoint.createdAtEpochMs + ScoreCheckpoint.MAX_AGE_MILLIS - 1L
        ))
        assertTrue(isScoreCheckpointExpired(
            checkpoint,
            checkpoint.createdAtEpochMs + ScoreCheckpoint.MAX_AGE_MILLIS
        ))
        assertFalse(isScoreCheckpointExpired(checkpoint, 0L)) // Small clock skew is tolerated.
        assertTrue(isScoreCheckpointExpired(checkpoint(createdAt = 400_000L), 0L))
    }

    private fun checkpoint(createdAt: Long) = ScoreCheckpoint(
        id = "resume-test",
        operation = ScoreCheckpointOperation.TRANSCRIBE,
        createdAtEpochMs = createdAt,
        configFingerprint = fingerprint,
        operationPayloadJson = "{\"prompt\":\"read this score\"}",
        imageAssetCount = 2,
        pageCount = 2,
        activePage = 2,
        completedPageJson = listOf("{\"page\":1}"),
        partialResponse = "{\"pages\":[",
        responseId = "resp_test",
        lastSequenceNumber = 12L
    )
}
