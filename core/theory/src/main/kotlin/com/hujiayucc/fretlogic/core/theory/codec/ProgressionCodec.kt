package com.hujiayucc.fretlogic.core.theory.codec

import com.hujiayucc.fretlogic.core.theory.engine.ChordParser
import com.hujiayucc.fretlogic.core.theory.model.ChordQualitySpec
import com.hujiayucc.fretlogic.core.theory.model.CustomScaleSpec
import com.hujiayucc.fretlogic.core.theory.model.FretLogicBackupPayload
import com.hujiayucc.fretlogic.core.theory.model.NoteLetter
import com.hujiayucc.fretlogic.core.theory.model.NoteSpelling
import com.hujiayucc.fretlogic.core.theory.model.Progression
import com.hujiayucc.fretlogic.core.theory.model.ProgressionBar
import com.hujiayucc.fretlogic.core.theory.model.ScaleMode
import com.hujiayucc.fretlogic.core.theory.model.Tuning
import com.hujiayucc.fretlogic.core.theory.registry.ChordQualityRegistry
import com.hujiayucc.fretlogic.core.theory.registry.TuningCatalog
import com.hujiayucc.fretlogic.core.theory.model.ChordSpec
import com.hujiayucc.fretlogic.core.theory.model.Interval
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

enum class BackupValidationError {
    INVALID_JSON,
    UNSUPPORTED_SCHEMA,
    EMPTY_PROGRESSION,
    INVALID_FAVORITE_CHORD,
    INVALID_TUNING,
    INVALID_CUSTOM_QUALITY,
    INVALID_CUSTOM_SCALE,
    INVALID_PROGRESSION
}

class BackupValidationException(val errorCode: BackupValidationError) : IllegalArgumentException(errorCode.name)

interface ProgressionCodec {
    fun encode(progression: Progression): String
    fun decode(raw: String): Result<Progression>
}

object JsonProgressionCodec : ProgressionCodec {
    val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        isLenient = false
    }

    override fun encode(progression: Progression): String {
        require(progression.bars.isNotEmpty()) { "Progression must have at least 1 bar" }
        return json.encodeToString(progression)
    }

    override fun decode(raw: String): Result<Progression> = runCatching {
        val parsed = json.decodeFromString<Progression>(raw)
        validateProgression(parsed)
        parsed
    }

    fun validateProgression(progression: Progression) {
        if (progression.schemaVersion != 1) {
            throw BackupValidationException(BackupValidationError.UNSUPPORTED_SCHEMA)
        }
        if (progression.bars.isEmpty() || progression.bars.any { it.durationBeats <= 0 }) {
            throw BackupValidationException(BackupValidationError.EMPTY_PROGRESSION)
        }
        if (progression.id.isBlank() || progression.bars.any {
            val voicing = it.customVoicing
            !validChord(it.chord) || it.id.isBlank() || (voicing != null &&
                (voicing.chord != it.chord || voicing.capo !in 0..11 ||
                    voicing.strings.size != voicing.tuning.stringCount ||
                    voicing.strings.withIndex().any { (index, string) ->
                        string.stringIndex != index || string.midiNote != string.absoluteFret?.let { fret ->
                            voicing.tuning.openMidiNotes[index] + fret
                        } || string.absoluteFret?.let { fret -> fret !in voicing.capo..22 } == true
                    } || voicing.barres.any { barre -> barre.toString >= voicing.tuning.stringCount } ||
                    voicing.baseDisplayFret !in 1..22 || voicing.fretRowCount !in 4..22 ||
                    !voicing.playabilityScore.isFinite()))
        } || progression.bars.map { it.id }.distinct().size != progression.bars.size) {
            throw BackupValidationException(BackupValidationError.INVALID_PROGRESSION)
        }
    }
}

private fun validInterval(interval: Interval): Boolean =
    interval.semitones in 0..24 && interval.diatonicSteps in 0..14 && interval.label.isNotBlank()

private fun validChord(chord: ChordSpec): Boolean =
    chord.root.accidental in -6..6 && (chord.bass?.accidental ?: 0) in -6..6 &&
        chord.quality.requiredIntervals.any { it.semitones == 0 } &&
        chord.quality.allIntervals().all(::validInterval)

class RomanOrChordTextProgressionCodec(
    private val keyRoot: NoteSpelling = NoteSpelling(NoteLetter.C, 0),
    private val mode: ScaleMode = ScaleMode.MAJOR,
    private val idGenerator: () -> String = { "custom_prog_${System.currentTimeMillis()}" }
) : ProgressionCodec {

    override fun encode(progression: Progression): String {
        return progression.bars.joinToString(" - ") { bar ->
            bar.romanHint ?: bar.chord.displayName()
        }
    }

    override fun decode(raw: String): Result<Progression> = runCatching {
        val bars = mutableListOf<ProgressionBar>()
        for (section in splitChordRow(raw) { it == '|' || it == ',' || it == '\n' }) {
            var rest = section.trimStart { it.isWhitespace() || it == '-' }.trimEnd()
            while (rest.isNotEmpty()) {
                val ends = listOf(rest.length) + rest.indices.reversed().filter { rest[it] == '-' }
                val parsed = ends.firstNotNullOfOrNull { end ->
                    val token = rest.substring(0, end).trim()
                    val roman = ChordParser.parseRomanNumeral(token, keyRoot, mode)
                    val chord = roman ?: ChordParser.parse(token) ?: return@firstNotNullOfOrNull null
                    end to ProgressionBar("bar_${bars.size}", chord, romanHint = token.takeIf { roman != null })
                } ?: throw BackupValidationException(BackupValidationError.INVALID_FAVORITE_CHORD)
                bars += parsed.second
                rest = rest.drop(parsed.first + 1).trimStart { it.isWhitespace() || it == '-' }
            }
        }
        if (bars.isEmpty()) {
            throw BackupValidationException(BackupValidationError.EMPTY_PROGRESSION)
        }
        Progression(
            schemaVersion = 1,
            id = idGenerator(),
            bars = bars
        )
    }
}

object FretLogicBackupCodec {

    fun encode(payload: FretLogicBackupPayload): String {
        validatePayload(payload)
        return JsonProgressionCodec.json.encodeToString(payload)
    }

    fun decode(raw: String): Result<FretLogicBackupPayload> = runCatching {
        val payload = try {
            JsonProgressionCodec.json.decodeFromString<FretLogicBackupPayload>(raw)
        } catch (e: Exception) {
            throw BackupValidationException(BackupValidationError.INVALID_JSON)
        }
        validatePayload(payload)
        payload
    }

    fun validatePayload(payload: FretLogicBackupPayload) {
        if (payload.schemaVersion != 1) {
            throw BackupValidationException(BackupValidationError.UNSUPPORTED_SCHEMA)
        }
        payload.customTunings.forEach { tuning ->
            validateTuning(tuning)
        }
        payload.customChordQualities.forEach { quality ->
            validateQuality(quality)
        }
        payload.favoriteChords.forEach { chordText ->
            if (ChordParser.parse(chordText, payload.customChordQualities) == null) {
                throw BackupValidationException(BackupValidationError.INVALID_FAVORITE_CHORD)
            }
        }
        payload.customScales.forEach { scale ->
            validateScale(scale)
        }
        payload.customProgressions.forEach { prog ->
            JsonProgressionCodec.validateProgression(prog)
        }
    }

    private fun validateTuning(tuning: Tuning) {
        if (tuning.id.isBlank() || tuning.openMidiNotes.isEmpty() ||
            tuning.openMidiNotes.any { it !in 12..108 } || tuning.presetId != null ||
            TuningCatalog.builtInTunings.any { it.id == tuning.id }
        ) {
            throw BackupValidationException(BackupValidationError.INVALID_TUNING)
        }
    }

    private fun validateQuality(quality: ChordQualitySpec) {
        if (quality.id.isBlank() || quality.requiredIntervals.isEmpty() ||
            quality.requiredIntervals.none { it.semitones == 0 } || quality.builtIn != null ||
            quality.suffix.isBlank() || quality.allIntervals().any { !validInterval(it) } ||
            ChordQualityRegistry.builtInQualities.any { it.id == quality.id }
        ) {
            throw BackupValidationException(BackupValidationError.INVALID_CUSTOM_QUALITY)
        }
    }

    private fun validateScale(scale: CustomScaleSpec) {
        if (scale.id.isBlank() || scale.name.isBlank() || scale.intervals.none { it.semitones == 0 } ||
            scale.intervals.any { !validInterval(it) }) {
            throw BackupValidationException(BackupValidationError.INVALID_CUSTOM_SCALE)
        }
    }
}
