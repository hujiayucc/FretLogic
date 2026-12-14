package com.hujiayucc.fretlogic.core.theory.codec

import com.hujiayucc.fretlogic.core.theory.model.InstrumentId
import com.hujiayucc.fretlogic.core.theory.model.Tuning
import com.hujiayucc.fretlogic.core.theory.model.HarmonicPitch
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.OutputStream
import kotlin.math.roundToInt

enum class ScoreFormat { MIDI, MUSIC_XML }

data class ExportNote(
    val start: Int, val length: Int, val string: Int, val fret: Int, val pitch: Int,
    val velocity: Int, val instrument: InstrumentId, val art: String, val channel: Int = 0
)

data class ExportCompatibilityReport(
    val simplified: Map<String, Int>, val omitted: Map<String, Int>, val invalidBars: Set<Int>
) {
    val exact get() = simplified.isEmpty() && omitted.isEmpty() && invalidBars.isEmpty()
}

data class ExportScore(
    val source: TablatureScore, val tuning: Tuning, val capo: Int,
    val notes: List<ExportNote>, val report: ExportCompatibilityReport, val includeTab: Boolean
) {
    val totalTicks get() = source.measureCount * source.measureTicks
    val layers get() = notes.map { it.instrument }.distinct().sortedBy { it.ordinal }

    companion object {
        fun prepare(
            score: TablatureScore, tuning: Tuning, capo: Int, format: ScoreFormat,
            defaultInstrument: InstrumentId, includeTab: Boolean = true,
            offsets: Map<InstrumentId, Int> = emptyMap(),
            resolveFret: (String, Int) -> Int? = { _, _ -> null }
        ): ExportScore {
            val simplified = linkedMapOf<String, Int>()
            val omitted = linkedMapOf<String, Int>()
            val invalid = sortedSetOf<Int>()
            val xml = format == ScoreFormat.MUSIC_XML
            fun count(map: MutableMap<String, Int>, name: String) { map[name] = (map[name] ?: 0) + 1 }
            val notes = mutableListOf<ExportNote>()
            val last = mutableMapOf<Int, List<Int>>()
            val connections = score.noteConnections().associateBy { it.end }
            val supported = setOf("PICK", "TIE", "REST", "CHORD")
            val xmlTechniques = setOf("HAMMER", "PULL", "SLIDE", "SLIDE_UP", "SLIDE_DOWN",
                "HARMONIC", "BEND_UP", "BEND_HALF_UP", "BEND_QUARTER", "STACCATO", "ACCENT")
            val limit = score.measureTicks * score.measureCount
            val events = score.performanceEvents().sortedWith(compareBy({ it.measure }, { it.startTick }))
            for (event in events) {
                val bar = event.measure
                val at = (bar - 1) * score.measureTicks + event.startTick
                val instruments = score.instrumentsAt(bar).ifEmpty { listOf(defaultInstrument) }
                if (event.art !in supported && event.notes.none { it.art == event.art })
                    count(simplified, event.art)
                for (note in event.notes) {
                    val string = note.stringNumber
                    val index = tuning.stringCount - string
                    val fret = if (!note.chordReference) note.fret else
                        score.effectiveChordMarkFor(bar, event.startTick)?.let { resolveFret(it.chordSymbol, string) }
                    if (note.technique.isUnpitched || fret == null) {
                        count(omitted, if (fret == null) "X" else note.art)
                        last.remove(string)
                        continue
                    }
                    val length = note.durationTicks ?: event.durationTicks
                    if (index !in tuning.openMidiNotes.indices || length <= 0 || at !in 0 until limit ||
                        length > limit - at || !note.velocity.isFinite()) {
                        invalid += bar
                        continue
                    }
                    val previous = last[string].orEmpty()
                    if (note.art == "TIE" && previous.isNotEmpty() && notes[previous.first()].fret == fret &&
                        connections[TablaturePosition(bar, event.startTick, string)] != null) {
                        for (i in previous) notes[i] = notes[i].copy(length = at + length - notes[i].start)
                        continue
                    }
                    for (i in previous) {
                        val old = notes[i]
                        if (old.start + old.length > at) notes[i] = old.copy(length = at - old.start)
                    }
                    if (note.art == "TIE" || (note.art !in supported && !(xml && note.art in xmlTechniques)) ||
                        (xml && note.technique.isConnection && TablaturePosition(bar, event.startTick, string) !in connections))
                        count(simplified, note.art)
                    val sounding = when {
                        note.art == "HARMONIC" -> HarmonicPitch.semitones(fret)
                        note.technique.hasNode -> fret + HarmonicPitch.semitones(
                            note.harmonicNodeFret?.minus(fret) ?: 12)
                        else -> fret.toDouble()
                    }
                    if (xml && note.art == "HARMONIC" && sounding != sounding.roundToInt().toDouble())
                        count(simplified, note.art)
                    last[string] = instruments.map { instrument ->
                        val pitch = tuning.openMidiNotes[index] + capo + sounding.roundToInt() + (offsets[instrument] ?: 0)
                        if (pitch !in 0..127 || previous.any { notes[it].start == at }) invalid += bar
                        notes += ExportNote(at, length, string, fret, pitch,
                            (note.velocity * 127).roundToInt().coerceIn(1, 127), instrument, note.art)
                        notes.lastIndex
                    }
                }
            }
            score.numberedNotationMarks.forEach { count(omitted, it.kind.name) }
            if (!xml) score.chordMarks.forEach { count(omitted, "CHORD_SYMBOL") }
            val rendered = if (xml) notes else allocateChannels(notes) { count(simplified, "OVERLAP") }
            return ExportScore(score, tuning, capo, rendered,
                ExportCompatibilityReport(simplified, omitted, invalid), includeTab)
        }
    }
}

/** Reserve one channel per program, then allocate a second voice only for overlapping unisons.
 * Channels remain owned by one instrument throughout the file. Channel 10 is percussion. */
private fun allocateChannels(notes: List<ExportNote>, onLoss: () -> Unit): List<ExportNote> {
    val free = ArrayDeque((0..15).filter { it != 9 })
    val channels = notes.map { it.instrument }.distinct().sortedBy { it.ordinal }
        .associateWith { mutableListOf(free.removeFirst()) }
    val last = Array(16) { IntArray(128) { -1 } }
    val result = ArrayList<ExportNote>(notes.size)
    for (note in notes) {
        val owned = channels.getValue(note.instrument)
        fun previous(channel: Int) = last[channel][note.pitch]
        fun stop(channel: Int) = result.getOrNull(previous(channel))?.let { it.start + it.length } ?: 0
        val channel = owned.firstOrNull { stop(it) <= note.start }
            ?: free.removeFirstOrNull()?.also { owned.add(it) }
            ?: run {
                onLoss()
                val selected = owned.minBy { stop(it) }
                val index = previous(selected)
                val old = result[index]
                if (old.start == note.start) {
                    result[index] = old.copy(length = maxOf(old.length, note.length),
                        velocity = maxOf(old.velocity, note.velocity))
                    return@run -1
                }
                result[index] = old.copy(length = note.start - old.start)
                selected
            }
        if (channel < 0) continue
        last[channel][note.pitch] = result.size
        result += note.copy(channel = channel)
    }
    return result
}

internal val InstrumentId.program get() = when (this) {
    InstrumentId.ACOUSTIC_STEEL -> 25
    InstrumentId.NYLON_CLASSICAL -> 24
    InstrumentId.ELECTRIC_CLEAN -> 27
    InstrumentId.ELECTRIC_OVERDRIVE -> 29
    InstrumentId.FINGERSTYLE_BASS -> 33
}

/** Standard MIDI File type 1, concert pitch, one track per selected instrument. */
object MidiExporter {
    private fun DataOutputStream.variable(value: Int) {
        require(value in 0..0xfffffff)
        for (shift in intArrayOf(21, 14, 7)) if (value ushr shift != 0) writeByte((value ushr shift) or 128)
        writeByte(value and 127)
    }

    private data class Event(val tick: Int, val pitch: Int, val velocity: Int, val channel: Int)

    fun write(score: ExportScore, output: OutputStream) {
        require(score.report.invalidBars.isEmpty())
        val source = score.source
        val ppq = (960..32767 step 960).first { it % source.ticksPerBeat == 0 }
        val scale = ppq / source.ticksPerBeat
        val stream = DataOutputStream(output)
        stream.writeBytes("MThd")
        stream.writeInt(6)
        stream.writeShort(1)
        stream.writeShort(1 + score.layers.size)
        stream.writeShort(ppq)
        fun track(body: DataOutputStream.() -> Int) {
            val bytes = ByteArrayOutputStream()
            val track = DataOutputStream(bytes)
            val end = track.body()
            track.variable((score.totalTicks - end) * scale)
            track.write(byteArrayOf(-1, 47, 0))
            stream.writeBytes("MTrk")
            stream.writeInt(bytes.size())
            bytes.writeTo(stream)
        }
        track {
            val tempo = (60000000.0 / source.bpm).roundToInt()
            write(byteArrayOf(0, -1, 81, 3, (tempo shr 16).toByte(), (tempo shr 8).toByte(), tempo.toByte()))
            write(byteArrayOf(0, -1, 88, 4, source.timeSignatureNumerator.toByte(),
                source.beatUnit.countTrailingZeroBits().toByte(), 24, 8))
            0
        }
        score.layers.forEach { layer ->
            track {
                write(byteArrayOf(0, -1, 3, layer.name.length.toByte()))
                writeBytes(layer.name)
                val layerNotes = score.notes.filter { it.instrument == layer }
                for (channel in layerNotes.map { it.channel }.distinct()) {
                    write(byteArrayOf(0, (192 + channel).toByte(), layer.program.toByte()))
                }
                val events = mutableListOf<Event>()
                for (note in layerNotes) {
                    events.add(Event(note.start, note.pitch, note.velocity, note.channel))
                    events.add(Event(note.start + note.length, note.pitch, 0, note.channel))
                }
                var current = 0
                for (event in events.sortedWith(compareBy({ it.tick }, { it.velocity }, { it.pitch }))) {
                    variable((event.tick - current) * scale)
                    current = event.tick
                    writeByte((if (event.velocity > 0) 144 else 128) + event.channel)
                    writeByte(event.pitch)
                    writeByte(event.velocity)
                }
                current
            }
        }
        stream.flush()
    }
}
