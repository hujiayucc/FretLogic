package com.hujiayucc.fretlogic.workbench

import android.content.Context
import android.net.Uri
import com.hujiayucc.fretlogic.core.theory.codec.*
import com.hujiayucc.fretlogic.core.theory.model.ChordQualitySpec
import com.hujiayucc.fretlogic.core.theory.model.Tuning
import com.hujiayucc.fretlogic.core.theory.registry.TuningCatalog
import com.hujiayucc.fretlogic.core.transcribe.api.*
import com.hujiayucc.fretlogic.core.transcribe.decode.MediaCodecAudioDecoder
import java.io.*
import java.security.MessageDigest
import java.util.UUID
import java.util.zip.*
import kotlinx.coroutines.*
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.*
import com.hujiayucc.fretlogic.core.theory.engine.ChordParser

@Serializable
private data class EntryInfo(val size: Long, val sha256: String)
@Serializable
private data class Manifest(val version: Int, val files: Map<String, EntryInfo>)

private const val AUDIO = "audio/source.wav"
private const val SCORE = "score.json"
private const val RAW = "transcription/raw.json"
private const val CONFIG = "transcription/config.json"
private const val HISTORY = "transcription/history.json"
private const val INDEX = "manifest.json"
private val limits = mapOf(INDEX to 16384, SCORE to 8.shl(20), RAW to 32.shl(20),
    HISTORY to 24.shl(20), CONFIG to 2.shl(20), AUDIO to 256.shl(20))

private fun File.info(): EntryInfo {
    val digest = MessageDigest.getInstance("SHA-256")
    inputStream().use { input ->
        val buffer = ByteArray(32768)
        while (true) {
            val n = input.read(buffer)
            if (n < 0) break
            digest.update(buffer, 0, n)
        }
    }
    return EntryInfo(length(), digest.digest().joinToString("") { "%02x".format(it) })
}

internal class MissingChord(val symbol: String) : IllegalArgumentException()

internal object ScoreProject {
    private const val QUALITIES = "customChordQualities"

    internal fun portableScore(doc: ScoreDocument, score: String, library: List<ChordQualitySpec>): String {
        val available = doc.qualities(library)
        val symbols = doc.tab?.chordMarks.orEmpty().map { it.chordSymbol }.distinct()
        val used = linkedSetOf<ChordQualitySpec>()
        for (symbol in symbols) {
            val chord = ChordParser.parse(symbol, available) ?: throw MissingChord(symbol)
            if (ChordParser.parse(symbol, emptyList()) == chord) continue
            // Modified suffixes can depend on a custom base quality.
            val quality = available.firstOrNull { ChordParser.parse(symbol, listOf(it)) == chord }
                ?: throw MissingChord(symbol)
            used += quality
        }
        doc.chords?.bars?.map { it.chord.quality }?.filter { it.isCustom }?.let(used::addAll)
        if (used.isEmpty()) return score
        used.forEach(FretLogicBackupCodec::validateQuality)
        val root = projectJson.parseToJsonElement(score).jsonObject
        return JsonObject(root + (QUALITIES to projectJson.encodeToJsonElement(used.toList()))).toString()
    }

    fun pack(directory: File, entries: Map<String, File>, output: OutputStream) {
        require(SCORE in entries)
        entries.forEach { (path, file) -> require(file.length() in 1L..limits.getValue(path).toLong()) }
        val index = Manifest(1, entries.mapValues { it.value.info() })
        ZipOutputStream(output.buffered()).use { zip ->
            zip.putNextEntry(ZipEntry(INDEX))
            zip.write(projectJson.encodeToString(index).toByteArray())
            for ((path, file) in entries) {
                require(file.parentFile == directory)
                zip.putNextEntry(ZipEntry(path))
                file.inputStream().use { it.copyTo(zip) }
            }
        }
    }

    fun unpack(directory: File, input: InputStream, qualities: List<ChordQualitySpec>): ScoreDocument {
        val files = mutableMapOf<String, File>()
        ZipInputStream(input.buffered()).use { zip ->
            while (true) {
                val name = zip.nextEntry?.name ?: break
                val limit = limits.getValue(name)
                require(name !in files)
                val file = File(directory, files.size.toString())
                file.outputStream().use { out ->
                    val buffer = ByteArray(32768)
                    var size = 0
                    while (true) {
                        val n = zip.read(buffer)
                        if (n < 0) break
                        size += n
                        require(size <= limit)
                        out.write(buffer, 0, n)
                    }
                }
                files[name] = file
            }
        }
        val index = projectJson.decodeFromString<Manifest>(requireNotNull(files.remove(INDEX)).readText())
        require(index.version == 1 && files.mapValues { it.value.info() } == index.files)
        val text = files.getValue(SCORE).readText()
        // Bound measure expansion before the codec fills missing rests.
        val root = projectJson.parseToJsonElement(text) as kotlinx.serialization.json.JsonObject
        if ("measureCount" in root) require(root["measureCount"].toString().toInt() in 1..20000)
        val embedded = root[QUALITIES]?.let {
            projectJson.decodeFromJsonElement<List<ChordQualitySpec>>(it)
        }.orEmpty()
        require(embedded.distinctBy { it.id }.size == embedded.size)
        embedded.forEach(FretLogicBackupCodec::validateQuality)
        val effective = (embedded + qualities).distinctBy { it.id }
        val doc = ScoreDocumentCodec.decode(text, effective).getOrElse { error ->
            root["chordMarks"]?.jsonArray?.forEach {
                val symbol = it.jsonObject["chordSymbol"]?.jsonPrimitive?.content
                if (symbol != null && ChordParser.parse(symbol, effective) == null) throw MissingChord(symbol)
            }
            throw error
        }
        val instrument = doc.instrument
        val notes = requireNotNull(instrument.openMidiNotes)
        val tuning = TuningCatalog.findById(instrument.tuningId.orEmpty())?.takeIf { it.openMidiNotes == notes }
            ?: Tuning("imported", openMidiNotes = notes)
        val content = when (doc) {
            is ImportedScoreDocument.Tablature -> ScoreContent.Tab(doc.score)
            is ImportedScoreDocument.ChordSheet -> ScoreContent.Chords(doc.progression)
        }
        val result = ScoreDocument(content, tuning, instrument.capo, doc.bpm, customChordQualities = embedded)
        if (files.size == 1) return result
        require(doc is ImportedScoreDocument.Tablature)
        val settings = projectJson.decodeFromString<DraftSettings>(files.getValue(CONFIG).readText())
        val cfg = settings.config
        require(cfg.manualBpm?.let { it in 40f..240f } != false && kotlin.math.abs(cfg.gridOffsetSec) <= 601)
        val raw = projectJson.decodeFromString<RawTranscription>(files.getValue(RAW).readText())
        require(cfg.tuningMidi == notes && notes.size == 6 && cfg.capoFret == instrument.capo)
        require(raw.durationSec > 0 && raw.durationSec <= 601 && raw.estimatedBpm > 0 &&
            settings.originalStart >= 0 && raw.notes.all { it.midiPitch in 0..127 && it.startTimeSec >= 0 &&
                it.endTimeSec >= it.startTimeSec && it.confidence in 0f..1f })
        val history = files[HISTORY]?.let { projectJson.decodeFromString<TranscriptionEditHistory>(it.readText()) }
        require(history == null || (history.schemaVersion == 1 && history.config.tuningMidi == cfg.tuningMidi &&
            history.score.measureTicks in 1..1024 && history.score.ticksPerBeat in 1..16 &&
            history.score.measureCount in 1..20000 && history.score.bpm in 40..240 &&
            history.score.events.all { event -> event.measure in 1..history.score.measureCount &&
                event.startTick in 0 until history.score.measureTicks && event.notes.all { it.stringNumber in 1..6 } } &&
            history.origins.all { origin -> origin.ids.all { it in raw.notes.indices } }))
        val audio = files[AUDIO]
        if (audio != null) {
            val header = ByteArray(44)
            audio.inputStream().use { DataInputStream(it).readFully(header) }
            val data = java.nio.ByteBuffer.wrap(header).order(java.nio.ByteOrder.LITTLE_ENDIAN)
            require(header.decodeToString(0, 4) == "RIFF" && header.decodeToString(8, 16) == "WAVEfmt " &&
                header.decodeToString(36, 40) == "data" && data.getInt(40) + 44L == audio.length() &&
                data.getInt(16) == 16 && data.getInt(20) == 131073 && data.getInt(32) == 1048580 &&
                kotlin.math.abs(data.getInt(40) / 4.0 / data.getInt(24) - raw.durationSec) < 0.15)
            check(audio.renameTo(File(directory, "clip.wav")))
        }
        val restored = raw.copy(cacheId = UUID.randomUUID().toString(), sourceUri = "",
            clipStartSec = 0.0, clipEndSec = raw.durationSec)
        return result.copy(draft = AudioDraft(restored, cfg, history, settings.reviewed, settings.originalStart))
    }

    suspend fun write(context: Context, doc: ScoreDocument, score: String, audio: Boolean, output: OutputStream,
                      library: List<ChordQualitySpec> = emptyList()) {
        val dir = java.nio.file.Files.createTempDirectory(context.cacheDir.toPath(), "pack").toFile()
        try {
            val entries = mutableMapOf<String, File>()
            fun add(path: String, text: String) {
                entries[path] = File(dir, path.substringAfterLast('/')).apply { writeText(text) }
            }
            add(SCORE, portableScore(doc, score, library))
            doc.draft?.let { draft ->
                val raw = draft.raw
                add(RAW, projectJson.encodeToString(raw.copy(cacheId = "", sourceUri = "")))
                add(CONFIG, projectJson.encodeToString(draft.settings()))
                draft.history?.let { add(HISTORY, projectJson.encodeToString(it)) }
                if (audio) {
                    val clip = File(dir, "clip.wav")
                    val duration = minOf(raw.durationSec, (raw.clipEndSec ?: Double.MAX_VALUE) - raw.clipStartSec)
                    MediaCodecAudioDecoder(context).writeClip(raw.sourceUri, raw.clipStartSec, duration, clip)
                    entries[AUDIO] = clip
                }
            }
            currentCoroutineContext().ensureActive()
            pack(dir, entries, output)
        } finally { dir.deleteRecursively() }
    }

    fun read(context: Context, input: InputStream, qualities: List<ChordQualitySpec>): ScoreDocument {
        val dir = java.nio.file.Files.createTempDirectory(context.noBackupFilesDir.toPath(), "unpack").toFile()
        try {
            val doc = unpack(dir, input, qualities)
            val clip = File(dir, "clip.wav")
            val draft = doc.draft ?: return doc
            if (!clip.exists()) return doc
            val target = File(context.noBackupFilesDir, "score-work").apply { mkdirs() }
            val file = File(target, "clip-${draft.raw.cacheId}.wav")
            check(clip.renameTo(file))
            return doc.copy(draft = draft.copy(raw = draft.raw.copy(sourceUri = Uri.fromFile(file).toString())))
        } finally { dir.deleteRecursively() }
    }
}
