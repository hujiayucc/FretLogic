package com.hujiayucc.fretlogic.ui.pages

import android.widget.Toast
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.hujiayucc.fretlogic.R
import com.hujiayucc.fretlogic.application.AppContainer
import com.hujiayucc.fretlogic.core.theory.model.Tuning
import com.hujiayucc.fretlogic.transcribe.DualTrackSyncController
import com.hujiayucc.fretlogic.core.transcribe.api.TranscriptionConfig
import com.hujiayucc.fretlogic.transcribe.SyncReviewUiState
import com.hujiayucc.fretlogic.workbench.AudioDraft
import com.hujiayucc.fretlogic.workbench.AudioAvailability
import com.hujiayucc.fretlogic.workbench.canReadSource
import com.hujiayucc.fretlogic.workbench.ScoreDocument
import com.hujiayucc.fretlogic.workbench.ScoreEditorViewModel
import com.hujiayucc.fretlogic.workbench.WorkbenchPage

/** Preserve the other endpoint where possible, otherwise suggest up to four seconds inside the recording. */
internal fun SyncReviewUiState.loopAt(positionMs: Long, start: Boolean): LongRange? {
    if (durationMs <= 0) return null
    val pos = positionMs.coerceIn(0L, durationMs)
    if (start) {
        if (pos == durationMs) return null
        return pos..(loopEndMs?.takeIf { it > pos } ?: (pos + 4000L)).coerceAtMost(durationMs)
    }
    if (pos == 0L) return null
    return (loopStartMs?.takeIf { it < pos } ?: (pos - 4000L)).coerceAtLeast(0L)..pos
}

/** Draft controls remain usable when no media player is attached. */
internal fun SyncReviewUiState.reviewState(
    draft: AudioDraft?,
    requested: TranscriptionConfig?
) = copy(
    currentAudioMs = 0,
    currentTabTimeSec = 0.0,
    config = draft?.config ?: config,
    estimatedBpm = draft?.raw?.estimatedBpm ?: estimatedBpm,
    requestedConfig = requested ?: draft?.config ?: config
)

@Composable
internal fun rememberScorePlayback(
    container: AppContainer,
    editor: ScoreEditorViewModel,
    doc: ScoreDocument,
    tuning: Tuning,
    scoreCapo: Int,
    availability: AudioAvailability
): DualTrackSyncController {
    val session = container.session
    val audio = container.audio
    val context = LocalContext.current
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    val currentTuning by rememberUpdatedState(tuning)
    val currentCapo by rememberUpdatedState(scoreCapo)
    val currentResources by rememberUpdatedState(resources)
    val syncController = remember(context) {
        DualTrackSyncController(
            context = context,
            scope = scope,
            onSynthVolumeChanged = { vol -> audio.setScoreVolume(vol) },
            onSynthSeekAndSync = { tabTimeSec, isPlaying, speed ->
                if (!isPlaying) {
                    if (audio.isPlaying.value && !audio.filePlayback && session.playbackPage == WorkbenchPage.SCORES) {
                        audio.stop()
                    }
                } else {
                    val activeScore = editor.doc.tab
                    val activeTuning = currentTuning
                    if (activeScore != null && activeTuning.stringCount == 6 && activeScore.events.any { it.notes.isNotEmpty() }) {
                        session.playbackPage = WorkbenchPage.SCORES
                        audio.startTablatureAtTime(
                            score = editor.doc.playable(activeScore, container.library.customChordQualities),
                            tuning = activeTuning,
                            capo = currentCapo,
                            startAtSec = tabTimeSec,
                            playbackSpeed = speed,
                            loop = false
                        )
                    }
                }
            },
            getSynthTimeSec = { audio.currentScoreTimeSec() },
            onError = { failed ->
                if (editor.doc.draft?.raw === failed) {
                    editor.stopPractice?.invoke()
                    editor.sourceChecked(failed, false)
                    Toast.makeText(context, currentResources.getString(R.string.transcribe_error_generic), Toast.LENGTH_LONG).show()
                }
            }
        )
    }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle, syncController) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                editor.stopPractice?.invoke()
                syncController.stopPlayback()
            }
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            syncController.release()
            audio.setScoreVolume(1f)
        }
    }

    val raw = doc.draft?.raw
    LaunchedEffect(raw, availability) {
        if (availability != AudioAvailability.AVAILABLE) {
            if (syncController.state.value.attachedCacheId != null) syncController.detachDraft()
            if (raw != null && availability == AudioAvailability.CHECKING) {
                editor.sourceChecked(raw, canReadSource(container.application, raw))
            }
        } else {
            val draft = editor.doc.draft ?: return@LaunchedEffect
            val score = editor.doc.tab ?: return@LaunchedEffect
            if (draft.raw === raw) syncController.attachDraft(draft.raw, draft.config, score)
        }
    }
    // Changes to reviewed IDs must never seek or restart the synth.
    LaunchedEffect(doc.tab, doc.draft?.config) {
        val score = doc.tab ?: return@LaunchedEffect
        if (doc.draft != null && availability == AudioAvailability.AVAILABLE) {
            syncController.updateScore(score, doc.draft.config)
        }
    }
    DisposableEffect(editor, syncController) {
        editor.onStopSync = syncController::stopPlayback
        onDispose { editor.onStopSync = null }
    }
    return syncController
}
