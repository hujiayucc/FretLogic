package com.hujiayucc.fretlogic

import android.content.ContextWrapper
import androidx.test.platform.app.InstrumentationRegistry
import com.hujiayucc.fretlogic.core.score.ConvertedScore
import com.hujiayucc.fretlogic.core.score.EncryptedScoreCheckpointStore
import com.hujiayucc.fretlogic.core.score.ScoreApiConfig
import com.hujiayucc.fretlogic.core.score.ScoreConverter
import com.hujiayucc.fretlogic.core.score.ScoreIssue
import com.hujiayucc.fretlogic.core.score.ScoreSource
import com.hujiayucc.fretlogic.core.score.ScoreStage
import com.hujiayucc.fretlogic.ui.score.ScoreStreamOutput
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ScoreRecoveryDeviceTest {
    // Run normally, or launch "interrupt" and "resume" in separate instrumentation processes.
    @Test fun encryptedResumeAfterSocketDisconnect() = runBlocking {
        val phase = InstrumentationRegistry.getArguments().getString("recoveryPhase")
        val context = object : ContextWrapper(InstrumentationRegistry.getInstrumentation().targetContext) {
            override fun getNoBackupFilesDir() = File(super.getNoBackupFilesDir(), "recovery-test")
        }
        val prefix = """{"kind":"chords","chords":["C","""
        val suffix = """"G7"]}"""
        ServerSocket(if (phase == null) 0 else 39847, 1, InetAddress.getByName("127.0.0.1")).use { server ->
            server.soTimeout = 10000
            val config = ScoreApiConfig("http://127.0.0.1:${server.localPort}/v1", "fixture", "test")
            fun store() = EncryptedScoreCheckpointStore(context, "fretlogic-test-recovery")
            fun serve(text: String, finish: Boolean, lateThought: Boolean = false, limited: Boolean = false) = async(Dispatchers.IO) {
                server.accept().use { socket ->
                    socket.soTimeout = 5000
                    val reader = socket.getInputStream().bufferedReader(Charsets.ISO_8859_1)
                    var length = 0
                    while (true) {
                        val line = requireNotNull(reader.readLine())
                        if (line.isEmpty()) break
                        if (line.startsWith("Content-Length:", true)) length = line.substringAfter(':').trim().toInt()
                    }
                    val body = CharArray(length)
                    var offset = 0
                    while (offset < length) {
                        val count = reader.read(body, offset, length - offset)
                        check(count > 0)
                        offset += count
                    }
                    val event = """{"choices":[{"delta":{"content":${JsonPrimitive(text)}}}]}"""
                    socket.getOutputStream().bufferedWriter().apply {
                        write("HTTP/1.1 200 OK\r\nContent-Type: text/event-stream\r\nConnection: close\r\n\r\n")
                        write("data: $event\n\n")
                        if (lateThought) {
                            write("""data: {"choices":[{"delta":{"reasoning_content":"late summary"}}]}""")
                            write("\n\n")
                        }
                        if (limited) {
                            write("""data: {"choices":[{"delta":{},"finish_reason":"length"}]}""")
                            write("\n\n")
                        }
                        if (finish) write("data: [DONE]\n\n")
                        flush()
                    }
                    body.concatToString()
                }
            }
            // A previous test process may have stopped with a partial request on disk.
            if (phase != "resume") store().clear()
            if (phase == null) {
                val response = serve(prefix + suffix, finish = false, lateThought = true)
                val output = ScoreStreamOutput()
                val converter = ScoreConverter({ config }, pause = { error("Completed response must not retry") },
                    checkpointStore = store())
                val result = converter.convert(ScoreSource.Text("input"), 96, "C", emptyList(),
                    output::update, output::append, output::retry) as ConvertedScore.Chords
                response.await()
                assertEquals(listOf("C", "G7"), result.symbols)
                assertEquals(prefix + suffix, output.snapshot().score.joinToString(""))
                assertTrue(output.snapshot().thoughts.isEmpty())
            }
            if (phase == null) {
                val batch = """{"pages":[{"kind":"chords","chords":["unknown"]},${prefix + suffix}]}"""
                val response = serve(batch, finish = true)
                val output = ScoreStreamOutput()
                val converter = ScoreConverter({ config }, pause = { error("Invalid batch must not retry") },
                    checkpointStore = store())
                try {
                    converter.convert(ScoreSource.Images(2) { byteArrayOf(it.toByte()) }, 96, "C", emptyList(),
                        output::update, output::append, output::retry)
                    error("Invalid first page must not import")
                } catch (failure: ScoreIssue) {
                    assertEquals(1, failure.diagnosticPage)
                    assertEquals(batch, output.snapshot().score.joinToString(""))
                    assertEquals(0, output.snapshot().retry)
                }
                assertTrue(response.await().contains("multiple images"))
                val saved = store().list().single()
                val replacement = serve(prefix + suffix, finish = true)
                val result = converter.resumeConversion(saved.id) as ConvertedScore.Chords
                assertTrue("multiple images" !in replacement.await())
                assertEquals(listOf("C", "G7", "C", "G7"), result.symbols)
                assertTrue(store().list().isEmpty())
            }
            if (phase == null) {
                val response = serve("""{"repairs":[{"index":3,"chords":["F"]}]}""", finish = true)
                val converter = ScoreConverter({ config }, pause = { error("Invalid repair must not retry") },
                    checkpointStore = store())
                try {
                    converter.repair(ConvertedScore.Chords(listOf("C", "G")), emptyList(),
                        referenceImages = ScoreSource.Images(1) { byteArrayOf(1, 2, 3) })
                    error("Out-of-range correction accepted")
                } catch (failure: ScoreIssue) {
                    assertEquals(1, failure.diagnosticPage)
                }
                assertTrue("AQID" in response.await())
                val saved = store().list().single()
                assertEquals(1, saved.imageAssetCount)
                val corrected = serve("""{"repairs":[{"index":2,"chords":["G7"]}]}""", finish = true)
                val restored = ScoreConverter({ config }, checkpointStore = store()).resumeRepair(saved.id)
                assertTrue("AQID" in corrected.await())
                assertEquals(listOf("C", "G7"), (restored.score as ConvertedScore.Chords).symbols)
                assertTrue(store().list().isEmpty())
            }
            if (phase == null) {
                val first = """{"kind":"tablature","measureCount":1,"events":[{"measure":1,"startTick":0,"notes":[{"stringNumber":1,"fret":3}]}]}"""
                val second = first.replace("Count\":1", "Count\":2")
                val batch = """{"pages":[$first,${second.dropLast(2)},{"measure":2,"startTick":"""
                val initial = serve(batch, finish = false, limited = true)
                val converter = ScoreConverter({ config }, pause = { error("Unexpected retry") }, checkpointStore = store())
                try {
                    converter.convert(ScoreSource.Images(2) { i -> ByteArray(3) { (3 * i + it + 1).toByte() } },
                        96, "C", emptyList(), onStage = { page, _, stage ->
                            if (stage == ScoreStage.CONTINUE && page == 2) throw CancellationException()
                        })
                    error("Expected interruption before the next segment")
                } catch (_: CancellationException) {
                    assertTrue("multiple images" in initial.await())
                }
                val saved = store().list().single()
                assertEquals(1, saved.savedPageCount)
                assertTrue(saved.currentReplyLength > 0)
                val next = serve(second.replace("measure\":1", "measure\":2"), finish = true)
                val result = ScoreConverter({ config }, checkpointStore = store()).resumeConversion(saved.id)
                val body = next.await()
                assertTrue("from local measure 1 through 2" in body && "AQID" !in body && "BAUG" in body)
                assertEquals(listOf(1, 3), (result as ConvertedScore.Tab).preview.pageEndMeasures)
                assertTrue(store().list().isEmpty())
            }
            if (phase != "resume") {
                val response = serve(prefix, false)
                val converter = ScoreConverter({ config }, pause = { throw CancellationException() }, checkpointStore = store())
                try {
                    converter.convert(ScoreSource.Text("input"), 96, "C", emptyList())
                    error("Interrupted stream must not import")
                } catch (_: CancellationException) {
                    assertEquals(prefix, store().list().single().partialResponse)
                }
                response.await()
            }
            if (phase != "interrupt") {
                val saved = store().list().single()
                val response = serve(suffix, true)
                val output = ScoreStreamOutput()
                val converter = ScoreConverter({ config }, pause = { error("Unexpected retry") }, checkpointStore = store())
                val score = converter.resumeConversion(saved.id, output::update, output::append) as ConvertedScore.Chords
                assertTrue(response.await().contains("Continue the truncated JSON"))
                assertEquals(listOf("C", "G7"), score.symbols)
                assertEquals(prefix + suffix, output.snapshot().score.joinToString(""))
                assertTrue(store().list().isEmpty())
            }
        }
    }
}
