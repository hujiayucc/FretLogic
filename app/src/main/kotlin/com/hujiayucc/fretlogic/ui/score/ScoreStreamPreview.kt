package com.hujiayucc.fretlogic.ui.score

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.hujiayucc.fretlogic.R
import com.hujiayucc.fretlogic.core.score.R as ScoreR
import com.hujiayucc.fretlogic.core.score.ScoreIssue
import com.hujiayucc.fretlogic.core.score.ScoreStage
import com.hujiayucc.fretlogic.core.score.ScoreStreamDelta
import com.hujiayucc.fretlogic.core.score.ScoreStreamKind
import kotlin.math.ceil
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay

internal class ScoreStreamFrame(val page: Int, val count: Int, val stage: ScoreStage, val thoughts: List<String>, val score: List<String>,
    val retry: Int, val retrySeconds: Int) { val blocks: List<String> get() = score }

/** The network callbacks only touch plain buffers. No Compose snapshot is read or applied here. */
internal class ScoreStreamOutput {
    private class PageText {
        val thoughts = ChunkedText()
        val score = ChunkedText()
    }
    private class ChunkedText {
        val blocks = mutableListOf<String>()
        val tail = StringBuilder(256)

        fun append(delta: String) {
            var offset = 0
            while (offset < delta.length) {
                val end = minOf(delta.length, offset + 256 - tail.length)
                tail.append(delta, offset, end)
                offset = end
                if (tail.length == 256) {
                    blocks.add(tail.toString())
                    tail.setLength(0)
                }
            }
        }

        fun snapshot(): List<String> = if (tail.isEmpty()) blocks.toList() else blocks + tail.toString()
    }

    private val pages = mutableMapOf<Int, PageText>()
    private val changes = Channel<Unit>(Channel.CONFLATED)
    private var page = 1
    private var count = 1
    private var retry = 0
    private var retryEnd = 0L
    @get:Synchronized
    var stage = ScoreStage.PREPARE
        private set

    fun update(page: Int, count: Int, stage: ScoreStage) {
        synchronized(this) {
            this.page = page
            this.count = count
            this.stage = stage
        }
        changes.trySend(Unit)
    }

    fun retry(page: Int, count: Int, attempt: Int, delaySeconds: Int) {
        synchronized(this) {
            this.page = page
            this.count = count
            retry = attempt
            retryEnd = System.nanoTime() / 1_000_000 + delaySeconds * 1000L
            pages[page] = PageText()
            stage = ScoreStage.RETRY_WAIT
        }
        changes.trySend(Unit)
    }

    fun append(page: Int, count: Int, text: String) = append(page, count, ScoreStreamDelta(ScoreStreamKind.SCORE, text))

    fun append(page: Int, count: Int, delta: ScoreStreamDelta) {
        if (delta.text.isEmpty()) return
        synchronized(this) {
            this.page = page
            this.count = count
            pages.getOrPut(page) { PageText() }.let { blocks ->
                if (delta.kind == ScoreStreamKind.THOUGHT) blocks.thoughts.append(delta.text) else blocks.score.append(delta.text)
            }
        }
        changes.trySend(Unit)
    }

    fun snapshot(): ScoreStreamFrame = synchronized(this) {
        val text = pages[page]
        ScoreStreamFrame(page, count, stage, text?.thoughts?.snapshot().orEmpty(), text?.score?.snapshot().orEmpty(), retry,
            if (stage == ScoreStage.RETRY_WAIT) ceil((retryEnd - System.nanoTime() / 1_000_000).coerceAtLeast(0) / 1000.0).toInt() else 0)
    }

    suspend fun collectFrames(display: (ScoreStreamFrame) -> Unit) {
        for (change in changes) {
            do {
                val frame = snapshot()
                display(frame)
                delay(if (frame.stage == ScoreStage.RETRY_WAIT) 250 else 80)
            } while (stage == ScoreStage.RETRY_WAIT)
        }
    }
}

@Composable
internal fun ScoreStreamPreview(output: ScoreStreamOutput, receiving: Boolean, issue: ScoreIssue?, repairing: Boolean) {
    val initial = remember(output, receiving) { output.snapshot() }
    val frame = if (receiving) {
        key(output) {
            val live by produceState(initial) { output.collectFrames { value = it } }
            live
        }
    } else initial
    val stage = stringResource(frame.stage.label)
    Text(when {
        repairing && frame.count == 1 -> stringResource(R.string.ai_stream_repair, stage)
        frame.page == 0 -> pluralStringResource(R.plurals.ai_stream_batch, frame.count, frame.count, stage)
        else -> stringResource(R.string.ai_stream_page, frame.page, frame.count, stage)
    })
    if (frame.stage == ScoreStage.RETRY_WAIT) {
        Text(stringResource(R.string.ai_retry_wait, frame.retry, 5, frame.retrySeconds))
    }
    issue?.let {
        val message = when (it.reason) {
            ScoreR.plurals.ai_issue_chords, ScoreR.plurals.ai_issue_page_count ->
                pluralStringResource(it.reason, it.arguments.first() as Int, *it.arguments)
            else -> stringResource(it.reason, *it.arguments)
        }
        Text(message, color = MaterialTheme.colorScheme.error)
    }
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        if (frame.thoughts.isNotEmpty()) StreamPane(R.string.ai_stream_thoughts, frame.thoughts, 86.dp)
        if (frame.score.isNotEmpty()) StreamPane(R.string.ai_stream_result, frame.score, 112.dp)
    }
}

@Composable
private fun StreamPane(title: Int, blocks: List<String>, height: androidx.compose.ui.unit.Dp) {
    Text(stringResource(title), style = MaterialTheme.typography.labelMedium)
    val scroll = rememberLazyListState()
    var followTail by remember(scroll) { mutableStateOf(true) }
    LaunchedEffect(scroll) {
        snapshotFlow { scroll.isScrollInProgress }.collect { moving ->
            if (!moving) followTail = scroll.firstVisibleItemIndex == 0 && scroll.firstVisibleItemScrollOffset == 0
        }
    }
    LazyColumn(state = scroll, reverseLayout = true, modifier = Modifier.fillMaxWidth().height(height)) {
        items(blocks.size, key = { blocks.lastIndex - it }) { index ->
            SelectionContainer {
                Text(blocks[blocks.lastIndex - index], style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace)
            }
        }
    }
    LaunchedEffect(blocks.size) {
        if (followTail && !scroll.isScrollInProgress) scroll.scrollToItem(0)
    }
}
