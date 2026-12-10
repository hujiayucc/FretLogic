package com.hujiayucc.fretlogic.core.transcribe

import com.hujiayucc.fretlogic.core.transcribe.separate.StemModelDescriptor
import com.hujiayucc.fretlogic.core.transcribe.separate.StemModelManager
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import java.io.File
import java.net.InetSocketAddress
import java.nio.file.Files
import java.security.MessageDigest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFails

class StemModelResumeTest {
    private val payload = ByteArray(1024) { it.toByte() }
    private val hash = MessageDigest.getInstance("SHA-256").digest(payload).joinToString("") { "%02x".format(it) }

    @Test
    fun fullResponseTruncatesPartialFile() = runBlocking {
        fixture { dir, manager, desc, responses, ranges ->
            responses += Response(body = payload.copyOfRange(0, 700), length = 900)
            assertFails { manager.downloadAndVerify(desc) }
            val replacement = payload.copyOf(512)
            responses += Response(body = replacement)
            assertContentEquals(replacement, manager.downloadAndVerify(desc).readBytes())
            assertEquals(listOf(null, "bytes=700-"), ranges.toList())
            assertEquals(512L, File(dir, desc.fileName).length())
        }
    }

    @Test
    fun validatesRangeBeforeAppendingAndResumesMatchingSource() = runBlocking {
        fixture { _, manager, desc, responses, ranges ->
            responses += Response(body = payload.copyOf(512), length = 1024)
            assertFails { manager.downloadAndVerify(desc) }
            responses += Response(206, payload.copyOfRange(512, 1024), range = "bytes 511-1022/1024")
            assertFails { manager.downloadAndVerify(desc) }
            responses += Response(206, payload.copyOfRange(512, 1024), range = "bytes 512-1023/1024")
            assertContentEquals(payload, manager.downloadAndVerify(desc).readBytes())
            assertEquals(listOf(null, "bytes=512-", "bytes=512-"), ranges.toList())
        }
    }

    @Test
    fun completesVerifiedPartialOn416AndRestartsInvalidPartialOnce() = runBlocking {
        fixture { dir, manager, desc, responses, ranges ->
            val checked = desc.copy(expectedSha256 = hash, expectedBytes = 1024)
            responses += Response(body = payload.copyOf(512), length = 1024)
            assertFails { manager.downloadAndVerify(checked) }
            File(dir, "${desc.fileName}.part").writeBytes(payload)
            responses += Response(416)
            assertContentEquals(payload, manager.downloadAndVerify(checked).readBytes())

            val updated = checked.copy(version = "new", expectedSha256 = "0".repeat(64))
            responses += Response(body = payload.copyOf(512), length = 1024)
            assertFails { manager.downloadAndVerify(updated) }
            responses += Response(416)
            responses += Response(body = payload)
            assertFails { manager.downloadAndVerify(updated) }
            assertContentEquals(payload, manager.modelFile(checked).readBytes())
            assertEquals(listOf(null, "bytes=1024-", null, "bytes=512-", null), ranges.toList())
        }
    }

    @Test
    fun sourceChangeDiscardsUnrelatedPartialAndDoesNotReuseUnrelatedInstalledFile() = runBlocking {
        fixture { _, manager, desc, responses, ranges ->
            responses += Response(body = payload.copyOf(512), length = 1024)
            assertFails { manager.downloadAndVerify(desc) }
            val firstSource = desc.copy(downloadUrl = desc.downloadUrl + "?one")
            responses += Response(body = payload)
            assertContentEquals(payload, manager.downloadAndVerify(firstSource).readBytes())
            assertContentEquals(payload, manager.downloadAndVerify(firstSource).readBytes())
            val secondSource = desc.copy(downloadUrl = desc.downloadUrl + "?two")
            val replacement = payload.reversedArray()
            responses += Response(body = replacement)
            assertContentEquals(replacement, manager.downloadAndVerify(secondSource).readBytes())
            assertEquals(listOf(null, null, null), ranges.toList())
        }
    }

    private data class Response(
        val code: Int = 200,
        val body: ByteArray = byteArrayOf(),
        val length: Int = body.size,
        val range: String? = null
    ) {
        fun send(exchange: HttpExchange) {
            exchange.responseHeaders.set("ETag", "\"test-model\"")
            range?.let { exchange.responseHeaders.set("Content-Range", it) }
            exchange.sendResponseHeaders(code, if (body.isEmpty()) -1 else length.toLong())
            exchange.responseBody.write(body)
        }
    }

    private suspend fun fixture(
        test: suspend (File, StemModelManager, StemModelDescriptor, MutableCollection<Response>, List<String?>) -> Unit
    ) {
        val dir = Files.createTempDirectory("stem-resume-").toFile()
        val requests = java.util.Collections.synchronizedList(mutableListOf<String?>())
        val responses = java.util.concurrent.ConcurrentLinkedQueue<Response>()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/model") { exchange ->
            exchange.use {
                requests += exchange.requestHeaders.getFirst("Range")
                (responses.poll() ?: Response(500)).send(exchange)
            }
        }
        server.start()
        try {
            val desc = StemModelDescriptor(downloadUrl = "http://127.0.0.1:${server.address.port}/model")
            test(dir, StemModelManager(dir), desc, responses, requests)
        } finally {
            server.stop(0)
            dir.deleteRecursively()
        }
    }
}
