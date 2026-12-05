package com.hujiayucc.fretlogic

import com.hujiayucc.fretlogic.ui.score.ScoreStreamOutput
import com.hujiayucc.fretlogic.core.score.ScoreStage
import kotlin.test.*

class ScoreStreamOutputTest {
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
