package com.hujiayucc.fretlogic.core.audio.engine

import com.hujiayucc.fretlogic.core.audio.model.AudioQualityMode
import com.hujiayucc.fretlogic.core.audio.model.SoundBankPreset
import com.hujiayucc.fretlogic.core.audio.model.StrumMode
import com.hujiayucc.fretlogic.core.audio.model.writtenOffset
import com.hujiayucc.fretlogic.core.theory.codec.TablatureScore
import com.hujiayucc.fretlogic.core.theory.model.ChordVoicing
import com.hujiayucc.fretlogic.core.theory.model.PlaybackTick
import com.hujiayucc.fretlogic.core.theory.model.RhythmPattern
import com.hujiayucc.fretlogic.core.theory.model.Tuning
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Pluggable guitar audio synthesis & progression playback interface.
 */
interface GuitarAudioEngine {
    val playbackTicks: SharedFlow<PlaybackTick>
    val isPlaying: StateFlow<Boolean>

    var soundBank: SoundBankPreset
    var qualityMode: AudioQualityMode
    var metronomeEnabled: Boolean
    var countInEnabled: Boolean

    fun playNote(midi: Int, velocity: Float = 0.85f)

    fun playWrittenNote(midi: Int, tuning: Tuning, velocity: Float = 0.85f) =
        playNote(midi + soundBank.writtenOffset(tuning), velocity)

    fun playVoicing(voicing: ChordVoicing, strumMode: StrumMode = StrumMode.DOWN, bpm: Int = 96)

    fun startProgression(
        voicings: List<ChordVoicing>,
        pattern: RhythmPattern,
        bpm: Int,
        loop: Boolean = true
    )

    fun startTablature(
        score: TablatureScore,
        tuning: Tuning,
        capo: Int,
        bpm: Int = score.bpm,
        loop: Boolean = false,
        startBarIndex: Int = 0,
        countIn: Boolean = countInEnabled,
        startTickInBar: Int = 0
    )

    fun stop()

    fun release()
}
