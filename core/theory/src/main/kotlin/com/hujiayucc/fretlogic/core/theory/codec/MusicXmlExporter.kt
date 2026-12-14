package com.hujiayucc.fretlogic.core.theory.codec

import com.hujiayucc.fretlogic.core.theory.engine.ChordParser
import com.hujiayucc.fretlogic.core.theory.model.NoteSpelling
import com.hujiayucc.fretlogic.core.theory.model.InstrumentId
import java.io.OutputStream
import java.io.Writer

/** Each part owns one instrument. A second, silent staff displays the same notes as TAB. */
object MusicXmlExporter {
    private val letters = "CCDDEFFGGAAB"
    private val sharp = setOf(1, 3, 6, 8, 10)
    private fun escape(value: String) = value.replace("&", "&amp;").replace("<", "&lt;")
        .replace(">", "&gt;").replace("\"", "&quot;")

    private fun pitch(midi: Int, prefix: String = ""): String {
        val pc = midi % 12
        val accidental = if (pc in sharp) "<${prefix}alter>1</${prefix}alter>" else ""
        return "<${prefix}step>${letters[pc]}</${prefix}step>$accidental<${prefix}octave>${midi / 12 - 1}</${prefix}octave>"
    }

    fun write(score: ExportScore, output: OutputStream) {
        require(score.report.invalidBars.isEmpty())
        val parts = score.layers.ifEmpty { listOf(InstrumentId.ACOUSTIC_STEEL) }
        val out = output.bufferedWriter()
        out.write("""<?xml version="1.0" encoding="UTF-8"?>
<score-partwise version="4.0"><part-list>""")
        parts.forEachIndexed { index, layer ->
            val id = "P${index + 1}"
            out.write("""<score-part id="$id"><part-name>${layer.name}</part-name>
                <score-instrument id="$id-I"><instrument-name>${layer.name}</instrument-name></score-instrument>
                <midi-instrument id="$id-I"><midi-channel>${index + 1}</midi-channel>
                <midi-program>${layer.program + 1}</midi-program></midi-instrument></score-part>""")
        }
        out.write("</part-list>")
        parts.forEachIndexed { index, layer -> Part(score, out, layer).write(index + 1) }
        out.write("</score-partwise>")
        out.flush()
    }

    private class Part(val score: ExportScore, val out: Writer, layer: InstrumentId) {
        val source = score.source
        val bar = source.measureTicks
        val divisions = source.ticksPerBeat
        val notes = score.notes.filter { it.instrument == layer }
        val marks = source.chordMarks.groupBy { it.measure }
        val staves = if (score.includeTab) 2 else 1
        val offset = notes.firstOrNull()?.let {
            it.pitch - score.tuning.openMidiNotes[score.tuning.stringCount - it.string] - score.capo - it.fret
        } ?: 0
        val links = source.noteConnections().filter { it.art != "TIE" }
        val starts = links.associateBy { it.start }
        val ends = links.associateBy { it.end }

        fun write(id: Int) {
            out.write("""<part id="P$id">""")
            var cursor = 0
            val active = mutableListOf<ExportNote>()
            for (measure in 1..source.measureCount) {
                val start = (measure - 1) * bar
                val end = start + bar
                active.removeAll { it.start + it.length <= start }
                while (cursor < notes.size && notes[cursor].start < end) active.add(notes[cursor++])
                out.write("""<measure number="$measure">""")
                if (measure == 1) header()
                if (id == 1) marks[measure].orEmpty().forEach(::harmony)
                // Concurrent notes of equal length share a chord. Independent lengths use separate voices.
                val groups = active.groupBy { maxOf(it.start, start) to minOf(it.start + it.length, end) }
                val voices = mutableListOf<MutableList<Pair<Pair<Int, Int>, List<ExportNote>>>>()
                for ((span, chord) in groups) {
                    val voice = voices.firstOrNull { it.last().first.second <= span.first }
                        ?: mutableListOf<Pair<Pair<Int, Int>, List<ExportNote>>>().also { voices.add(it) }
                    voice.add(span to chord)
                }
                if (voices.isEmpty()) voices.add(mutableListOf())
                for (staff in 1..staves) for ((index, voice) in voices.withIndex()) {
                    if (staff > 1 || index > 0) out.write("<backup><duration>$bar</duration></backup>")
                    val number = (staff - 1) * 16 + index + 1
                    var pos = start
                    for ((span, chord) in voice) {
                        rest(span.first - pos, number, staff)
                        chord.forEachIndexed { i, n -> note(n, span.first, span.second, number, staff, i > 0) }
                        pos = span.second
                    }
                    rest(end - pos, number, staff)
                }
                out.write("</measure>\n")
            }
            out.write("</part>")
        }

        private fun harmony(mark: TablatureChordMark) {
            val chord = ChordParser.parse(mark.chordSymbol)
            val suffix = chord?.quality?.suffix
            val kind = when (suffix) {
                "" -> "major"
                "m" -> "minor"
                "7" -> "dominant"
                "maj7" -> "major-seventh"
                "m7" -> "minor-seventh"
                "dim" -> "diminished"
                "aug" -> "augmented"
                "sus2" -> "suspended-second"
                "sus4" -> "suspended-fourth"
                else -> null
            }
            if (kind == null) {
                out.write("<direction><direction-type><words>${escape(mark.chordSymbol)}</words></direction-type>" +
                    "<offset>${mark.startTick}</offset><staff>1</staff></direction>")
                return
            }
            fun written(name: String, pitch: NoteSpelling) {
                out.write("<$name><$name-step>${pitch.letter}</$name-step>")
                if (pitch.accidental != 0) out.write("<$name-alter>${pitch.accidental}</$name-alter>")
                out.write("</$name>")
            }
            out.write("<harmony>")
            written("root", requireNotNull(chord).root)
            out.write("""<kind text="$suffix">$kind</kind>""")
            chord.bass?.let { written("bass", it) }
            out.write("<offset>${mark.startTick}</offset><staff>1</staff></harmony>")
        }

        fun header() {
            out.write("<attributes><divisions>$divisions</divisions><time><beats>${source.timeSignatureNumerator}</beats>" +
                "<beat-type>${source.beatUnit}</beat-type></time><staves>$staves</staves>")
            out.write("""<clef number="1"><sign>G</sign><line>2</line><clef-octave-change>-1</clef-octave-change></clef>""")
            if (staves == 2) {
                out.write("""<clef number="2"><sign>TAB</sign><line>5</line></clef>
                    <staff-details number="2"><staff-lines>${score.tuning.stringCount}</staff-lines>""")
                score.tuning.openMidiNotes.forEachIndexed { i, midi ->
                    out.write("""<staff-tuning line="${i + 1}">${pitch(midi + offset, "tuning-")}</staff-tuning>""")
                }
                out.write("<capo>${score.capo}</capo></staff-details>")
            }
            out.write("""</attributes><direction><direction-type><metronome><beat-unit>quarter</beat-unit>
                <per-minute>${source.bpm}</per-minute></metronome></direction-type><sound tempo="${source.bpm}"/></direction>""")
        }

        fun duration(length: Int, voice: Int, staff: Int) {
            out.write("<duration>$length</duration><voice>$voice</voice>")
            shape(length, staff)
        }

        fun shape(length: Int, staff: Int) {
            val types = listOf("whole", "half", "quarter", "eighth", "16th", "32nd", "64th")
            for ((power, type) in types.withIndex()) {
                val ticks = length * (1 shl power)
                if (ticks == divisions * 4 || ticks == divisions * 6 || ticks * 3 == divisions * 8) {
                    out.write("<type>$type</type>")
                    if (ticks == divisions * 6) out.write("<dot/>")
                    if (ticks * 3 == divisions * 8) out.write("<time-modification><actual-notes>3</actual-notes>" +
                        "<normal-notes>2</normal-notes></time-modification>")
                    break
                }
            }
            out.write("<staff>$staff</staff>")
        }

        fun rest(length: Int, voice: Int, staff: Int) {
            if (length <= 0) return
            out.write("<note><rest/>")
            duration(length, voice, staff)
            out.write("</note>")
        }

        fun note(n: ExportNote, start: Int, end: Int, voice: Int, staff: Int, chord: Boolean) {
            val tied = n.start < start
            val continues = n.start + n.length > end
            out.write("""<note dynamics="${if (staff == 2) 0 else n.velocity * 100 / 90}">""")
            if (chord) out.write("<chord/>")
            out.write("<pitch>${pitch(n.pitch)}</pitch><duration>${end - start}</duration>")
            if (tied) out.write("""<tie type="stop"/>""")
            if (continues) out.write("""<tie type="start"/>""")
            out.write("<voice>$voice</voice>")
            shape(end - start, staff)
            out.write("<notations>")
            if (tied) out.write("""<tied type="stop"/>""")
            if (continues) out.write("""<tied type="start"/>""")
            val pos = TablaturePosition(n.start / bar + 1, n.start % bar, n.string)
            val technical = StringBuilder()
            if (!tied && staff == 1) {
                for ((span, type) in listOf(ends[pos] to "stop", starts[pos] to "start")) {
                    when (span?.art) {
                        "HAMMER" -> technical.append("""<hammer-on type="$type">H</hammer-on>""")
                        "PULL" -> technical.append("""<pull-off type="$type">P</pull-off>""")
                        "SLIDE", "SLIDE_UP", "SLIDE_DOWN" -> out.write("""<slide type="$type"/>""")
                    }
                }
                when (n.art) {
                    "HARMONIC" -> technical.append("<harmonic><natural/></harmonic>")
                    "BEND_UP", "BEND_HALF_UP", "BEND_QUARTER" -> {
                        val bend = if (n.art == "BEND_UP") "2" else if (n.art == "BEND_HALF_UP") "1" else "0.5"
                        technical.append("<bend><bend-alter>$bend</bend-alter></bend>")
                    }
                    "ACCENT", "STACCATO" -> out.write("<articulations><${n.art.lowercase()}/></articulations>")
                }
            }
            if (score.includeTab) technical.append("<string>${n.string}</string><fret>${n.fret}</fret>")
            if (technical.isNotEmpty()) out.write("<technical>$technical</technical>")
            out.write("</notations></note>")
        }
    }
}
