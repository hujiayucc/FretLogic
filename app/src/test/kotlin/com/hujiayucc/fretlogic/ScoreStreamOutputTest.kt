package com.hujiayucc.fretlogic

import com.hujiayucc.fretlogic.ui.score.ScoreStreamOutput
import com.hujiayucc.fretlogic.core.score.ScoreStage
import com.hujiayucc.fretlogic.core.score.ScoreStreamDelta
import com.hujiayucc.fretlogic.core.score.ScoreStreamKind
import kotlin.test.*

class ScoreStreamOutputTest {
    @Test fun retryKeepsTextAndRestoreReplacesOnlyTheCurrentPage() {
        val output = ScoreStreamOutput()
        output.append(1, 2, "first")
        output.append(2, 2, "saved")
        output.retry(2, 2, 1, 5)
        assertEquals("saved", output.snapshot().score.joinToString(""))
        output.append(2, 2, ScoreStreamDelta(ScoreStreamKind.SCORE, "saved", replacePage = true))
        output.append(2, 2, " suffix")
        assertEquals("saved suffix", output.snapshot().score.joinToString(""))
        output.update(1, 2, ScoreStage.VALIDATE)
        assertEquals("first", output.snapshot().score.joinToString(""))
    }

    @Test fun framesStayImmutableAcrossFastAppendsContinuationAndReorderedPageDiagnostics() {
        val output = ScoreStreamOutput()
        output.update(1, 2, ScoreStage.RECEIVE)
        output.append(1, 2, "start")
        val first = output.snapshot()
        val token = "12345678"
        repeat(200_000) { output.append(1, 2, token) }
        output.update(1, 2, ScoreStage.CONTINUE)
        output.append(1, 2, "end")
        output.update(2, 2, ScoreStage.RECEIVE)
        output.append(2, 2, "other")
        val second = output.snapshot()
        output.update(1, 2, ScoreStage.MERGE)
        val failed = output.snapshot()
        assertEquals(listOf("start"), first.blocks)
        assertEquals(listOf("other"), second.blocks)
        assertEquals(ScoreStage.MERGE, failed.stage)
        assertEquals(1, failed.page)
        assertEquals(2, failed.count)
        assertEquals("start" + token.repeat(200_000) + "end", failed.blocks.joinToString(""))
    }
}
