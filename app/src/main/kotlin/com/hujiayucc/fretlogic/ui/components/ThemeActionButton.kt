package com.hujiayucc.fretlogic.ui.components

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.hujiayucc.fretlogic.R

@Composable
internal fun PlaybackButton(playing: Boolean, enabled: Boolean = true, onClick: () -> Unit) {
    Button(onClick, enabled = enabled) {
        WorkbenchGlyph(if (playing) WorkbenchIcon.Stop else WorkbenchIcon.Play, active = true)
        Spacer(Modifier.width(8.dp))
        Text(stringResource(if (playing) R.string.label_stop else R.string.label_play))
    }
}
