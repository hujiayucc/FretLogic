package com.hujiayucc.fretlogic.ui.navigation

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.unit.Velocity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

internal class FloatingNavigationScroll(private val travel: Int, private val scope: CoroutineScope) {
    var offset by mutableFloatStateOf(0f)
        private set
    val hidden: Boolean get() = offset >= travel
    private var settleJob: Job? = null

    fun connection(contentOverflows: (Int) -> Boolean): NestedScrollConnection = object : NestedScrollConnection {
        override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
            if (source == NestedScrollSource.UserInput && available.y != 0f) {
                settleJob?.cancel()
                // The bottom clearance alone should not make a short page hide its navigation.
                if (contentOverflows(travel) || available.y > 0f) {
                    offset = (offset - available.y).coerceIn(0f, travel.toFloat())
                }
            }
            return Offset.Zero
        }

        override suspend fun onPreFling(available: Velocity): Velocity {
            if (offset > 0f && !hidden) {
                val target = if (offset >= travel / 2f) travel.toFloat() else 0f
                settleJob?.cancel()
                settleJob = scope.launch {
                    animate(offset, target, animationSpec = tween(160)) { value, _ -> offset = value }
                }
            }
            return Velocity.Zero
        }
    }
}

@Composable
internal fun Modifier.workbenchVerticalScroll(
    scrollState: ScrollState,
    floatingNavigation: FloatingNavigationScroll?
): Modifier {
    val connection = remember(scrollState, floatingNavigation) {
        floatingNavigation?.connection { travel -> scrollState.maxValue != Int.MAX_VALUE && scrollState.maxValue > travel }
    }
    val modifier = if (connection == null) this else nestedScroll(connection)
    return modifier.verticalScroll(scrollState)
}
