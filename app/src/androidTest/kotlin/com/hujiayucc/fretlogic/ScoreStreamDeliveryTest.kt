package com.hujiayucc.fretlogic

import android.os.Looper
import androidx.compose.runtime.mutableStateOf
import com.hujiayucc.fretlogic.core.score.ScoreStage
import com.hujiayucc.fretlogic.ui.score.ScoreStreamOutput
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test

class ScoreStreamDeliveryTest {
    @Test fun backgroundCallbacksKeepEveryDeltaAndPublishBatchesOnTheAndroidMainThread() = runBlocking {
        withTimeout(15_000) {
            val output = ScoreStreamOutput()
            val prefixShown = CompletableDeferred<Unit>()
            val tailShown = CompletableDeferred<Unit>()
            val displayed = mutableStateOf(output.snapshot())
            var redraws = 0
            val collector = launch(Dispatchers.Main) {
                output.collectFrames {
                    assertSame(Looper.getMainLooper(), Looper.myLooper())
                    displayed.value = it
                    redraws++
                    if (it.blocks.lastOrNull() == "START") prefixShown.complete(Unit)
                    if (it.blocks.lastOrNull()?.endsWith("END") == true) tailShown.complete(Unit)
                }
            }
            try {
                withContext(Dispatchers.IO) {
                    output.update(1, 1, ScoreStage.RECEIVE)
                    output.append(1, 1, "START")
                    prefixShown.await()
                    repeat(200_000) { output.append(1, 1, "01234567") }
                    output.append(1, 1, "END")
                }
                tailShown.await()
                withContext(Dispatchers.Main) {
                    assertEquals("START" + "01234567".repeat(200_000) + "END", displayed.value.blocks.joinToString(""))
                    assertTrue(redraws in 2..100)
                }
            } finally {
                collector.cancelAndJoin()
            }
        }
    }
}
