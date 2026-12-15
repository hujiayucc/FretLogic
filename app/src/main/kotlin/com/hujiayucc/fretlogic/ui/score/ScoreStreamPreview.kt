package com.hujiayucc.fretlogic.ui.score

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.hujiayucc.fretlogic.R
import com.hujiayucc.fretlogic.core.score.R as ScoreR
import com.hujiayucc.fretlogic.core.score.ScoreFailureDiagnostic
import com.hujiayucc.fretlogic.core.score.ScoreIssue
import com.hujiayucc.fretlogic.core.score.ScoreStage
import com.hujiayucc.fretlogic.core.score.ScoreStreamDelta
import com.hujiayucc.fretlogic.core.score.ScoreStreamKind
import android.content.ClipData
import android.content.ClipboardManager
import kotlin.math.ceil
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay

internal class ScoreStreamFrame(
    val page: Int,
    val count: Int,
    val stage: ScoreStage,
    val thoughts: List<String>,
    val score: List<String>,
    val retry: Int,
    val retrySeconds: Int,
    val version: Long
) { val blocks: List<String> get() = score }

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
    private var version = 0L
    @get:Synchronized
    var stage = ScoreStage.PREPARE
        private set

    fun update(page: Int, count: Int, stage: ScoreStage) {
        synchronized(this) {
            this.page = page
            this.count = count
            this.stage = stage
            version++
        }
        changes.trySend(Unit)
    }

    fun retry(page: Int, count: Int, attempt: Int, delaySeconds: Int) {
        synchronized(this) {
            this.page = page
            this.count = count
            retry = attempt
            retryEnd = System.nanoTime() / 1_000_000 + delaySeconds * 1000L
            stage = ScoreStage.RETRY_WAIT
            version++
        }
        changes.trySend(Unit)
    }

    fun append(page: Int, count: Int, text: String) = append(page, count, ScoreStreamDelta(ScoreStreamKind.SCORE, text))

    fun append(page: Int, count: Int, delta: ScoreStreamDelta) {
        if (delta.kind == ScoreStreamKind.METADATA || delta.text.isEmpty() && !delta.replacePage) return
        synchronized(this) {
            this.page = page
            this.count = count
            if (delta.replacePage) pages[page] = PageText()
            pages.getOrPut(page) { PageText() }.let { blocks ->
                if (delta.kind == ScoreStreamKind.THOUGHT) blocks.thoughts.append(delta.text) else blocks.score.append(delta.text)
            }
            version++
        }
        changes.trySend(Unit)
    }

    fun snapshot(): ScoreStreamFrame = synchronized(this) {
        val text = pages[page] ?: pages[0]
        ScoreStreamFrame(page, count, stage, text?.thoughts?.snapshot().orEmpty(), text?.score?.snapshot().orEmpty(), retry,
            if (stage == ScoreStage.RETRY_WAIT) ceil((retryEnd - System.nanoTime() / 1_000_000).coerceAtLeast(0) / 1000.0).toInt() else 0,
            version)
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
internal fun ScoreStreamPreview(
    output: ScoreStreamOutput,
    receiving: Boolean,
    issue: ScoreIssue?,
    repairing: Boolean,
    diagnostic: ScoreFailureDiagnostic? = null
) {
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
    if (receiving && frame.stage == ScoreStage.RETRY_WAIT) {
        Text(stringResource(R.string.ai_retry_wait, frame.retry, 5, frame.retrySeconds))
    }
    if (issue != null) Text(scoreIssueText(issue), color = MaterialTheme.colorScheme.error)
    if (diagnostic != null) {
        ScoreFailureDetails(diagnostic, issue)
    }
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        if (frame.thoughts.isNotEmpty()) {
            key(output) { ThoughtMarkdownPane(frame.thoughts.joinToString(""), frame.version) }
        }
        if (frame.score.isNotEmpty()) PlainStreamPane(R.string.ai_stream_result, frame.score, frame.version, 112.dp)
    }
}

@Composable
private fun scoreIssueText(issue: ScoreIssue, forDiagnostics: Boolean = false): String {
    // Field paths are generated locally. Other string arguments can echo arbitrary provider text.
    val args = if (forDiagnostics && issue.reason != ScoreR.string.ai_issue_field) {
        issue.arguments.map { if (it is Number) it else "…" }.toTypedArray()
    } else issue.arguments
    return when (issue.reason) {
        ScoreR.plurals.ai_issue_chords, ScoreR.plurals.ai_issue_page_count ->
            pluralStringResource(issue.reason, args.first() as Int, *args)
        else -> stringResource(issue.reason, *args)
    }
}

@Composable
private fun ThoughtMarkdownPane(source: String, version: Long) {
    var expanded by remember { mutableStateOf(true) }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(R.string.ai_stream_thoughts), Modifier.weight(1f), style = MaterialTheme.typography.labelMedium)
        TextButton(onClick = { expanded = !expanded }) {
            Text(stringResource(if (expanded) R.string.ai_stream_collapse_thoughts else R.string.ai_stream_expand_thoughts))
        }
    }
    if (expanded) {
        val parser = remember { StreamingMarkdownParser() }
        val blocks = remember(source) { parser.parse(source) }
        MarkdownStreamPane(blocks, version, 86.dp, "ai-thought-stream")
    }
}

@Composable
private fun PlainStreamPane(title: Int, blocks: List<String>, version: Long, height: androidx.compose.ui.unit.Dp) {
    Text(stringResource(title), style = MaterialTheme.typography.labelMedium)
    val scroll = rememberLazyListState()
    AutoFollowList(scroll, blocks.size, version, height, "ai-score-stream") { index ->
        Text(blocks[index], style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
    }
}

@Composable
private fun MarkdownStreamPane(
    blocks: List<MarkdownBlock>,
    version: Long,
    height: androidx.compose.ui.unit.Dp,
    tag: String
) {
    val scroll = rememberLazyListState()
    AutoFollowList(scroll, blocks.size, version, height, tag) { index -> MarkdownBlockView(blocks[index]) }
}

@Composable
private fun AutoFollowList(
    scroll: androidx.compose.foundation.lazy.LazyListState,
    count: Int,
    version: Long,
    height: androidx.compose.ui.unit.Dp,
    tag: String,
    content: @Composable (Int) -> Unit
) {
    var followTail by remember(scroll) { mutableStateOf(true) }
    LaunchedEffect(scroll) {
        snapshotFlow {
            val layout = scroll.layoutInfo
            val last = layout.visibleItemsInfo.lastOrNull()
            val atBottom = layout.totalItemsCount == 0 ||
                (last?.index == layout.totalItemsCount - 1 && last.offset + last.size <= layout.viewportEndOffset)
            scroll.isScrollInProgress to atBottom
        }.collect { (moving, atBottom) -> if (moving) followTail = atBottom }
    }
    LazyColumn(
        state = scroll,
        modifier = Modifier.fillMaxWidth().height(height).testTag(tag)
    ) {
        items(count + 1, key = { index -> "$tag-$index" }) { index ->
            if (index == count) Spacer(Modifier.height(1.dp)) else content(index)
        }
    }
    LaunchedEffect(version, count) {
        // A running animation would look like a manual scroll when the next frame arrives.
        if (followTail && count > 0 && !scroll.isScrollInProgress) scroll.requestScrollToItem(count)
    }
}

@Composable
private fun ScoreFailureDetails(diagnostic: ScoreFailureDiagnostic, issue: ScoreIssue?) {
    val context = LocalContext.current
    var expanded by remember(diagnostic) { mutableStateOf(false) }
    var copied by remember(diagnostic) { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        TextButton(onClick = { expanded = !expanded }) {
            Text(stringResource(if (expanded) R.string.ai_diagnostics_hide else R.string.ai_diagnostics_show))
        }
        if (expanded) {
            val clipLabel = stringResource(R.string.ai_diagnostic_clip_label)
            val lines = diagnosticLines(diagnostic, issue)
            lines.forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
            OutlinedButton(onClick = {
                context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(
                    ClipData.newPlainText(clipLabel, lines.joinToString("\n"))
                )
                copied = true
            }) { Text(stringResource(if (copied) R.string.ai_diagnostics_copied else R.string.ai_diagnostics_copy)) }
        }
    }
}

@Composable
private fun diagnosticLines(diagnostic: ScoreFailureDiagnostic, issue: ScoreIssue?): List<String> {
    val resources = LocalResources.current
    val unknown = resources.getString(R.string.ai_diagnostic_unknown)
    val summary = if (issue != null) scoreIssueText(issue, forDiagnostics = true)
        else resources.getString(R.string.ai_failure_unknown)
    fun dimensions(width: Int?, height: Int?) =
        if (width != null && height != null) "${width}×$height" else unknown
    return buildList {
        add(resources.getString(R.string.ai_diagnostic_stage, resources.getString(diagnostic.stage.label)))
        add(resources.getString(R.string.ai_diagnostic_protocol, diagnostic.protocol?.name ?: unknown))
        val page = diagnostic.page
        val count = diagnostic.pageCount
        if (page != null && count != null && page in 1..count) {
            add(resources.getString(R.string.ai_diagnostic_page, page, count))
        }
        diagnostic.image?.let { image ->
            add(resources.getQuantityString(
                R.plurals.ai_diagnostic_image, image.encodedBytes,
                dimensions(image.originalWidth, image.originalHeight),
                dimensions(image.sentWidth, image.sentHeight),
                image.encodedBytes, image.mimeType, image.detail
            ))
        }
        add(resources.getString(R.string.ai_diagnostic_summary, summary))
        add(resources.getString(R.string.ai_diagnostic_code, diagnostic.summaryCode))
        add(resources.getString(R.string.ai_diagnostic_exception, diagnostic.exceptionType))
        diagnostic.modelReason?.let {
            add(resources.getString(R.string.ai_diagnostic_reason, safeDiagnosticText(it)))
        }
        diagnostic.modelIssue?.let {
            add(resources.getString(R.string.ai_diagnostic_issue, safeDiagnosticText(it)))
        }
        diagnostic.responseSummary?.let {
            add(resources.getString(R.string.ai_diagnostic_response, safeDiagnosticText(it)))
        }
    }
}

private fun safeDiagnosticText(text: String): String = text
    .replace(Regex("(?i)(https?://|www\\.)[^\\s\"'<>]+"), "[redacted URL]")
    .replace(Regex("(?i)(api[-_ ]?key|authorization|x-api-key|access[-_ ]?token|bearer)\\s*[:=]?\\s*[^\\s,;\"']+"), "$1 [redacted]")
    .replace(Regex("(?i)\\bsk-[A-Za-z0-9_-]{12,}"), "[redacted key]")
    .filterNot { it.isISOControl() && it != '\n' }
    .take(320)
