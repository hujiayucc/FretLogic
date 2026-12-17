package com.hujiayucc.fretlogic.core.transcribe

import com.hujiayucc.fretlogic.core.transcribe.api.RawNoteEvent
import com.hujiayucc.fretlogic.core.transcribe.api.TranscriptionConfig
import com.hujiayucc.fretlogic.core.transcribe.postprocess.DefaultGuitarNoteCleaner
import com.hujiayucc.fretlogic.core.transcribe.postprocess.ReferenceGuitarNoteCleaner
import com.sun.management.ThreadMXBean
import java.io.DataOutputStream
import java.io.OutputStream
import java.lang.management.ManagementFactory
import java.security.DigestOutputStream
import java.security.MessageDigest
import java.util.HexFormat

/** One independent JVM per invocation. Run scripts/verify_note_cleaner.py for multiple forks. */
internal object NoteCleanerBenchmark {
    private val config = TranscriptionConfig()
    private val cleaners = listOf("before" to ReferenceGuitarNoteCleaner(), "after" to DefaultGuitarNoteCleaner())
    private val allocations = (ManagementFactory.getThreadMXBean() as? ThreadMXBean)
        ?.takeIf { it.isThreadAllocatedMemorySupported && it.isThreadAllocatedMemoryEnabled }
    private val collectors = ManagementFactory.getGarbageCollectorMXBeans()

    // Five surviving notes per second with a ghost, a merged tail, two masked open strings
    // and a weak unmasked open string. No audio decoding or model inference is timed.
    private fun mixed(seconds: Int) = buildList {
        repeat(seconds) { second ->
            fun addNote(pitch: Int, start: Double, end: Double, confidence: Float, anchored: Boolean = true) {
                add(RawNoteEvent(pitch, second + start, second + end, confidence,
                    isOnsetAnchored = anchored, sourceIds = listOf(size)))
            }
            addNote(43, 0.00, 0.62, 0.86f)
            addNote(55, 0.01, 0.16, 0.31f)
            addNote(45, 0.06, 0.15, 0.30f)
            addNote(48, 0.20, 0.30, 0.77f)
            addNote(48, 0.31, 0.39, 0.42f, anchored = false)
            addNote(50, 0.36, 0.49, 0.30f)
            addNote(52, 0.50, 0.64, 0.72f)
            addNote(59, 0.74, 0.86, 0.31f)
            addNote(60, 0.84, 0.96, 0.68f)
        }
    }

    private fun unmasked() = List(14_400) { i ->
        val start = i / 8.0
        // Include strong events, but none lasts long enough to mask the next note.
        val pitch = config.tuningMidi[i % config.tuningMidi.size]
        RawNoteEvent(pitch, start, start + 0.09, if (i % 8 == 0) 0.8f else 0.31f, sourceIds = listOf(i))
    }

    private fun fragments(count: Int) = List(count) { i ->
        val start = i * 0.08
        RawNoteEvent(48, start, start + 0.1, 0.7f, isOnsetAnchored = false, sourceIds = listOf(i))
    }

    private fun burst() = List(4096) { i ->
        RawNoteEvent(40 + i % 37, 0.0, 0.2, 0.85f, sourceIds = listOf(i))
    }

    // Include transient source IDs, list lengths, order, and raw IEEE bits in the digest.
    private fun digest(notes: List<RawNoteEvent>): String {
        val hash = MessageDigest.getInstance("SHA-256")
        DataOutputStream(DigestOutputStream(OutputStream.nullOutputStream(), hash).buffered()).use { out ->
            out.writeInt(notes.size)
            for (note in notes) {
                out.writeInt(note.midiPitch)
                out.writeLong(note.startTimeSec.toRawBits())
                out.writeLong(note.endTimeSec.toRawBits())
                out.writeInt(note.confidence.toRawBits())
                out.writeInt(note.onsetStrength.toRawBits())
                out.writeBoolean(note.isOnsetAnchored)
                out.writeInt(note.pitchBendCents.size)
                note.pitchBendCents.forEach { out.writeInt(it.toRawBits()) }
                out.writeInt(note.sourceIds.size)
                note.sourceIds.forEach(out::writeInt)
            }
        }
        return HexFormat.of().formatHex(hash.digest())
    }

    @JvmStatic
    fun main(args: Array<String>) {
        val fork = args.getOrNull(0)?.toInt() ?: 1
        val warmups = args.getOrNull(1)?.toInt() ?: 5
        val iterations = args.getOrNull(2)?.toInt() ?: 7
        require(fork > 0 && warmups >= 0 && iterations > 0)
        val cases = linkedMapOf<String, () -> List<RawNoteEvent>>(
            "mixed-3m" to { mixed(180) },
            "mixed-10m" to { mixed(600) },
            "mixed-30m" to { mixed(1800) },
            "mixed-60m" to { mixed(3600) },
            "unmasked-30m" to ::unmasked,
            "fragments-4000" to { fragments(4000) },
            "fragments-8000" to { fragments(8000) },
            "fragments-16000" to { fragments(16000) },
            "burst-4096" to ::burst
        )
        val names = args.getOrNull(3)?.split(',') ?: cases.keys
        println("fork,case,input_notes,output_notes,iteration,order,implementation,elapsed_ns," +
            "allocated_bytes,gc_collections,gc_millis,input_sha256,output_sha256")
        for (name in names) {
            val notes = cases.getValue(name)()
            val inputHash = digest(notes)
            val expected = ReferenceGuitarNoteCleaner().clean(notes, config)
            val outputHash = digest(expected)
            assertSameEvents(expected, DefaultGuitarNoteCleaner().clean(notes, config), name)
            for (iteration in -warmups until iterations) {
                val order = if ((iteration + fork) % 2 == 0) cleaners else cleaners.reversed()
                for ((position, entry) in order.withIndex()) {
                    val (implementation, cleaner) = entry
                    val gcCount = collectors.sumOf { it.collectionCount }
                    val gcTime = collectors.sumOf { it.collectionTime }
                    val allocated = allocations?.currentThreadAllocatedBytes
                    val start = System.nanoTime()
                    val result = cleaner.clean(notes, config)
                    val elapsed = System.nanoTime() - start
                    val bytes = allocated?.let { allocations.currentThreadAllocatedBytes - it }
                    val collections = collectors.sumOf { it.collectionCount } - gcCount
                    val millis = collectors.sumOf { it.collectionTime } - gcTime
                    assertSameEvents(expected, result, "$name $implementation $iteration")
                    check(digest(result) == outputHash && digest(notes) == inputHash)
                    if (iteration >= 0) {
                        println(listOf(fork, name, notes.size, result.size, iteration, position, implementation,
                            elapsed, bytes ?: "", collections, millis, inputHash, outputHash).joinToString(","))
                    }
                }
            }
        }
    }
}
