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
import com.hujiayucc.fretlogic.workbench.ScoreDocument
import com.hujiayucc.fretlogic.workbench.ScoreEditorViewModel
import com.hujiayucc.fretlogic.workbench.WorkbenchPage

@Composable
internal fun rememberScorePlayback(
    container: AppContainer,
    editor: ScoreEditorViewModel,
    doc: ScoreDocument,
    tuning: Tuning,
    scoreCapo: Int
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
                    if (audio.isPlaying.value && session.playbackPage == WorkbenchPage.SCORES) {
                        audio.stop()
                    }
                } else {
                    val activeScore = editor.doc.tab
                    val activeTuning = currentTuning
                    if (activeScore != null && activeTuning.stringCount == 6 && activeScore.events.any { it.notes.isNotEmpty() }) {
                        session.playbackPage = WorkbenchPage.SCORES
                        audio.startTablatureAtTime(
                            score = activeScore,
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
            onError = { Toast.makeText(context, currentResources.getString(R.string.transcribe_error_generic), Toast.LENGTH_LONG).show() }
        )
    }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle, syncController) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) syncController.stopPlayback()
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            syncController.release()
            audio.setScoreVolume(1f)
        }
    }

    LaunchedEffect(doc.draft, doc.tab) {
        val draft = doc.draft
        val score = doc.tab
        if (draft == null || score == null) {
            if (syncController.state.value.attachedCacheId != null) syncController.detachDraft()
        } else if (syncController.state.value.attachedCacheId != draft.raw.cacheId) {
            syncController.attachDraft(draft.raw, draft.config, score)
        } else {
            syncController.updateScore(score, draft.config)
        }
    }
    DisposableEffect(editor, syncController) {
        editor.onStopSync = syncController::stopPlayback
        onDispose { editor.onStopSync = null }
    }
    return syncController
}
