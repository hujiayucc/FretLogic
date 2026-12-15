package com.hujiayucc.fretlogic.ui.shared

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.hujiayucc.fretlogic.R
import com.hujiayucc.fretlogic.ui.components.WorkbenchIcon
import com.hujiayucc.fretlogic.ui.components.WorkbenchIconButton
import com.hujiayucc.fretlogic.workbench.WorkbenchPage

/** Kept in the composition, never in the session retained across Activity recreation. */
internal class WorkbenchChrome(val focus: MutableState<Boolean>) {
    class Actions(
        val scrolling: State<@Composable RowScope.() -> Unit>,
        val pinned: State<@Composable () -> Unit>
    )
    val actions = mutableStateMapOf<WorkbenchPage, Actions>()
}

internal val LocalWorkbenchChrome = staticCompositionLocalOf<WorkbenchChrome?> { null }

@Composable
internal fun PageActions(
    page: WorkbenchPage,
    pinned: @Composable () -> Unit = {},
    content: @Composable RowScope.() -> Unit
) {
    val chrome = LocalWorkbenchChrome.current
    if (chrome == null) {
        ChipRow { content(); pinned() }
    } else {
        val latest = rememberUpdatedState(content)
        val fixed = rememberUpdatedState(pinned)
        DisposableEffect(chrome, page) {
            chrome.actions[page] = WorkbenchChrome.Actions(latest, fixed)
            onDispose { chrome.actions.remove(page) }
        }
    }
}

@Composable
internal fun RowScope.PageActionHost(page: WorkbenchPage, pinned: Boolean = false) {
    val actions = LocalWorkbenchChrome.current?.actions?.get(page) ?: return
    key(page) {
        if (pinned) actions.pinned.value() else actions.scrolling.value(this@PageActionHost)
    }
}

@Composable
internal fun WorkbenchHint(page: WorkbenchPage, modifier: Modifier, dismiss: () -> Unit) {
    val (short, full) = when (page) {
        WorkbenchPage.EXPLORER -> R.string.intro_chords_summary to R.string.intro_chords_how
        WorkbenchPage.HARMONY -> R.string.intro_harmony_summary to R.string.intro_harmony_how
        WorkbenchPage.TRANSPOSE -> R.string.intro_transpose_summary to R.string.intro_transpose_how
        WorkbenchPage.LAB -> R.string.intro_lab_summary to R.string.intro_lab_how
        WorkbenchPage.SCORES -> R.string.ui_tip_scores to R.string.ui_tip_scores
    }
    var detail by rememberSaveable(page) { mutableStateOf(false) }
    val description = stringResource(full)
    Surface(modifier, color = MaterialTheme.colorScheme.secondaryContainer) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f).fillMaxHeight().clickable { detail = true }.padding(start = 16.dp),
                contentAlignment = Alignment.CenterStart) {
                Text(stringResource(short), style = MaterialTheme.typography.bodyMedium,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            WorkbenchIconButton(WorkbenchIcon.Close, stringResource(R.string.label_close), onClick = dismiss)
        }
    }
    if (detail) AlertDialog(onDismissRequest = { detail = false }, title = { Text(stringResource(R.string.intro_guide)) },
        text = { Text(description, Modifier.verticalScroll(rememberScrollState())) },
        confirmButton = { TextButton({ detail = false; dismiss() }) { Text(stringResource(R.string.label_done)) } })
}

@Composable
internal fun AdaptivePanes(
    threshold: Dp = 640.dp,
    startWeight: Float = 1f,
    first: @Composable ColumnScope.() -> Unit,
    second: @Composable ColumnScope.() -> Unit
) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val gap = Arrangement.spacedBy(8.dp)
        if (maxWidth >= threshold) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                Column(Modifier.weight(startWeight), verticalArrangement = gap, content = first)
                Column(Modifier.weight(1f), verticalArrangement = gap, content = second)
            }
        } else {
            Column(Modifier.fillMaxWidth(), verticalArrangement = gap) { first(); second() }
        }
    }
}
