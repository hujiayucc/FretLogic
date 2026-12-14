package com.hujiayucc.fretlogic

import android.app.Instrumentation
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.net.Uri
import android.os.Bundle
import androidx.exifinterface.media.ExifInterface
import androidx.test.platform.app.InstrumentationRegistry
import com.hujiayucc.fretlogic.core.score.ConvertedScore
import com.hujiayucc.fretlogic.core.score.ScoreApiConfig
import com.hujiayucc.fretlogic.core.score.ScoreConverter
import com.hujiayucc.fretlogic.core.score.ScoreSource
import com.hujiayucc.fretlogic.core.score.prepareScorePage
import java.io.DataInputStream
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.util.Base64
import java.util.Locale
import kotlin.math.log10
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

class ScoreImageTransportAuditTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext

    /** Opt in with -e imageDir <directory of JPEGs readable by the app>. Never send images off-device. */
    @Test
    fun selectedImagesReachResponsesInOrder() {
        val path = InstrumentationRegistry.getArguments().getString("imageDir").orEmpty()
        assumeTrue("No local score images supplied", path.isNotBlank())
        val files = requireNotNull(File(path).listFiles())
            .filter { it.isFile && it.extension.lowercase() in setOf("jpg", "jpeg") }
            .sortedBy { it.name }
        assertTrue("No JPEGs in imageDir", files.isNotEmpty())
        val pages = files.map { prepareScorePage(context, Uri.fromFile(it)) }
        val source = ScoreSource.Images.prepared(pages.size) { pages[it] }
        val requests = captureRequests(source, listOf(tabPageResponse(pages.size)))
        val request = Json.parseToJsonElement(requests.single()).jsonObject
        assertTrue(request.getValue("stream").jsonPrimitive.boolean)
        val message = request.getValue("input").jsonArray.single().jsonObject
        assertEquals("user", message.getValue("role").jsonPrimitive.content)
        val parts = message.getValue("content").jsonArray
        assertEquals(files.size, parts.size)
        parts.forEachIndexed { index, item ->
            val part = item.jsonObject
            assertEquals("input_image", part.getValue("type").jsonPrimitive.content)
            val detail = part.getValue("detail").jsonPrimitive.content
            assertEquals("high", detail)
            val url = part.getValue("image_url").jsonPrimitive.content
            assertTrue(url.startsWith("data:image/jpeg;base64,"))
            val base64 = url.substringAfter(',')
            val bytes = Base64.getDecoder().decode(base64)
            assertTrue("Wrong JPEG at index $index", bytes.contentEquals(pages[index].jpeg))
            val sent = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, sent)
            assertEquals("image/jpeg", sent.outMimeType)
            val file = files[index]
            val original = BitmapFactory.decodeFile(file.path)
            val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            try {
                assertEquals(original.width, pages[index].originalWidth)
                assertEquals(original.height, pages[index].originalHeight)
                assertEquals(sent.outWidth, pages[index].sentWidth)
                assertEquals(sent.outHeight, pages[index].sentHeight)
                val psnr = lumaPsnr(original, decoded)
                assertTrue("Unexpected score image luminance loss: $psnr dB", psnr >= 40.0)
                report("page=${index + 1}/${files.size} original=${original.width}x${original.height} ${file.length()}B " +
                    "sent=${sent.outWidth}x${sent.outHeight} ${bytes.size}B mime=${sent.outMimeType} " +
                    "base64Chars=${base64.length} detail=$detail lumaPSNR=${String.format(Locale.ROOT, "%.2f", psnr)}dB")
            } finally {
                original.recycle()
                decoded.recycle()
            }
        }
    }

    @Test
    fun unreadableBatchPageIsRetriedWithOnlyItsOwnImage() {
        val files = listOf(
            File("/data/user/0/com.hujiayucc.fretlogic/cache/score-audit-20261213/01.jpg"),
            File("/data/user/0/com.hujiayucc.fretlogic/cache/score-audit-20261213/02.jpg")
        )
        assumeTrue("Local audit copies have not been installed", files.all(File::isFile))
        val pages = files.map { prepareScorePage(context, Uri.fromFile(it)) }
        val source = ScoreSource.Images.prepared(pages.size) { pages[it] }
        val batch = """{"pages":[{"kind":"tab","systems":[[[[0,1,3]]]]},{"kind":"unreadable","reason":"partly obscured"}]}"""
        val single = """{"kind":"tab","systems":[[[[0,1,5]]]]}"""
        val requests = captureRequests(source, listOf(batch, single))
        assertEquals(2, requests.size)
        val initial = Json.parseToJsonElement(requests[0]).jsonObject
        assertTrue(initial.getValue("instructions").jsonPrimitive.content.contains("multiple images"))
        val retried = Json.parseToJsonElement(requests[1]).jsonObject
        assertTrue(retried.getValue("instructions").jsonPrimitive.content.contains("single score"))
        val input = retried.getValue("input").jsonArray
        assertEquals(1, input.size)
        val images = input.single().jsonObject.getValue("content").jsonArray
        assertEquals(1, images.size)
        assertEquals("input_image", images.single().jsonObject.getValue("type").jsonPrimitive.content)
        val imageUrl = images.single().jsonObject.getValue("image_url").jsonPrimitive.content
        assertTrue(imageUrl.startsWith("data:image/jpeg;base64,"))
        assertTrue("Recovery must resend precisely the selected page image",
            Base64.getDecoder().decode(imageUrl.substringAfter(',')).contentEquals(pages[1].jpeg))
        assertTrue(!requests[1].contains("partly obscured"))
    }

    @Test
    fun largeMissingMeasureRunIsRereadAndFilledFromOnlyThatPage() {
        val directory = File("/data/user/0/com.hujiayucc.fretlogic/cache/score-audit-20261213")
        assumeTrue("Local audit copies have not been installed", directory.isDirectory)
        val files = (1..3).map { File(directory, "%02d.jpg".format(it)) }
        assumeTrue("Local audit copies have not been installed", files.all(File::isFile))
        val images = files.map { prepareScorePage(context, Uri.fromFile(it)) }
        val source = ScoreSource.Images.prepared(images.size) { images[it] }
        fun page(measures: Int, notes: IntRange): String {
            val events = notes.joinToString(",") { measure ->
                """{"measure":$measure,"startTick":0,"durationTicks":1,"art":"PICK","notes":[{"stringNumber":1,"fret":$measure}]}"""
            }
            return """{"format":"fretlogic-score","schemaVersion":1,"kind":"tablature","bpm":96,"timeSignatureNumerator":4,"beatUnit":4,"ticksPerBeat":8,"measureTicks":32,"measureCount":$measures,"systemEndMeasures":[$measures],"events":[$events],"chordMarks":[],"numberedNotationMarks":[],"techniqueSpans":[],"measureInstruments":[]}"""
        }
        val batch = """{"pages":[${page(1, 1..1)},${page(12, 1..7)},${page(1, 1..1)}]}"""
        val recovered = page(12, 1..12)
        val requests = captureRequests(source, listOf(batch, recovered), expectedMeasures = 14)
        assertEquals(2, requests.size)
        val request = Json.parseToJsonElement(requests[1]).jsonObject
        assertTrue("only the missing one-based measure indices 8–12" in
            request.getValue("instructions").jsonPrimitive.content)
        assertTrue("multiple images" !in request.getValue("instructions").jsonPrimitive.content)
        val imagesInRequest = request.getValue("input").jsonArray.single().jsonObject
            .getValue("content").jsonArray
        assertEquals(1, imagesInRequest.size)
        val url = imagesInRequest.single().jsonObject.getValue("image_url").jsonPrimitive.content
        assertTrue(Base64.getDecoder().decode(url.substringAfter(',')).contentEquals(images[1].jpeg))
    }

    private fun captureRequests(
        source: ScoreSource.Images,
        replies: List<String>,
        expectedMeasures: Int = source.count
    ): List<String> = runBlocking {
        ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { server ->
            server.soTimeout = 10_000
            val received = async(Dispatchers.IO) {
                replies.map { score ->
                    server.accept().use { socket ->
                        socket.soTimeout = 10_000
                        val input = DataInputStream(socket.getInputStream().buffered())
                        fun line() = buildString {
                            while (true) when (val c = input.readUnsignedByte().toChar()) {
                                '\n' -> break
                                '\r' -> Unit
                                else -> append(c)
                            }
                        }
                        assertEquals("POST /v1/responses HTTP/1.1", line())
                        val headers = generateSequence { line().ifEmpty { null } }
                            .associate { it.substringBefore(':').lowercase() to it.substringAfter(':').trim() }
                        val body = ByteArray(headers.getValue("content-length").toInt())
                        input.readFully(body)
                        val response = "data: {\"type\":\"response.output_text.delta\",\"delta\":${JsonPrimitive(score)}}\n\n" +
                            "data: {\"type\":\"response.completed\",\"response\":{\"status\":\"completed\"}}\n\n"
                        socket.getOutputStream().write(("HTTP/1.1 200 OK\r\nContent-Type: text/event-stream\r\n" +
                            "Connection: close\r\n\r\n$response").encodeToByteArray())
                        body.decodeToString()
                    }
                }
            }
            val config = ScoreApiConfig("http://127.0.0.1:${server.localPort}/v1/responses", "", "audit")
            val converter = ScoreConverter({ config }, pause = { error("Unexpected retry") })
            val result = converter.convert(source, 96, "C", emptyList())
            assertEquals(expectedMeasures, (result as ConvertedScore.Tab).preview.score.measureCount)
            received.await()
        }
    }

    private fun tabPageResponse(pageCount: Int): String {
        val page = """{"kind":"tab","systems":[[[[0,1,3]]]]}"""
        return if (pageCount == 1) page else """{"pages":${List(pageCount) { page }}}"""
    }

    private fun report(summary: String) {
        instrumentation.sendStatus(2, Bundle().apply { putString(Instrumentation.REPORT_KEY_STREAMRESULT, "\n$summary\n") })
    }

    private fun lumaPsnr(original: Bitmap, sent: Bitmap): Double {
        if (original.width != sent.width || original.height != sent.height) return Double.NaN
        val a = IntArray(original.width)
        val b = IntArray(sent.width)
        fun luma(color: Int) = (77 * Color.red(color) + 150 * Color.green(color) + 29 * Color.blue(color)) shr 8
        var error = 0L
        for (y in 0 until original.height) {
            original.getPixels(a, 0, a.size, 0, y, a.size, 1)
            sent.getPixels(b, 0, b.size, 0, y, b.size, 1)
            for (x in a.indices) {
                val difference = luma(a[x]) - luma(b[x])
                error += difference * difference
            }
        }
        return 10 * log10(255.0 * 255 * original.width * original.height / error)
    }

    @Test
    fun tallPageKeepsSmallFretMarksAtBothEnds() {
        val file = File.createTempFile("tall-tab", ".png", context.cacheDir)
        try {
            val bitmap = Bitmap.createBitmap(1080, 7200, Bitmap.Config.ARGB_8888)
            try {
                val ink = Paint().apply { color = Color.BLACK }
                Canvas(bitmap).apply {
                    drawColor(Color.WHITE)
                    for (y in listOf(10f, 7180f)) drawRect(540f, y, 542f, y + 10f, ink)
                }
                file.outputStream().use { assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
            } finally {
                bitmap.recycle()
            }
            val bytes = prepareScorePage(context, Uri.fromFile(file)).jpeg
            val page = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            try {
                assertEquals(1080, page.width)
                assertEquals(7200, page.height)
                for (y in listOf(15, 7185)) {
                    assertTrue(Color.red(page.getPixel(540, y)) < 32)
                    assertTrue(Color.red(page.getPixel(539, y)) > 224)
                }
            } finally {
                page.recycle()
            }
        } finally {
            file.delete()
        }
    }

    @Test
    fun exifRotationIsReflectedInPreparedAndSentDimensions() {
        val file = File.createTempFile("rotated-score", ".jpg", context.cacheDir)
        try {
            val bitmap = Bitmap.createBitmap(1600, 800, Bitmap.Config.ARGB_8888)
            try {
                bitmap.eraseColor(Color.WHITE)
                file.outputStream().use { assertTrue(bitmap.compress(Bitmap.CompressFormat.JPEG, 95, it)) }
            } finally {
                bitmap.recycle()
            }
            ExifInterface(file.absolutePath).apply {
                setAttribute(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_ROTATE_90.toString())
                saveAttributes()
            }
            val prepared = prepareScorePage(context, Uri.fromFile(file))
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(prepared.jpeg, 0, prepared.jpeg.size, bounds)
            assertEquals(800, prepared.originalWidth)
            assertEquals(1600, prepared.originalHeight)
            assertEquals(800, prepared.sentWidth)
            assertEquals(1600, prepared.sentHeight)
            assertEquals(800, bounds.outWidth)
            assertEquals(1600, bounds.outHeight)
        } finally {
            file.delete()
        }
    }
}
