package com.hujiayucc.fretlogic.ui.pages
import com.hujiayucc.fretlogic.ui.shared.*
import com.hujiayucc.fretlogic.ui.navigation.*
import com.hujiayucc.fretlogic.ui.components.*

import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs
import com.hujiayucc.fretlogic.application.AppContainer
import com.hujiayucc.fretlogic.R
import com.hujiayucc.fretlogic.core.audio.model.StrumMode
import com.hujiayucc.fretlogic.core.theory.codec.RomanOrChordTextProgressionCodec
import com.hujiayucc.fretlogic.core.theory.engine.*
import com.hujiayucc.fretlogic.core.theory.model.*
import com.hujiayucc.fretlogic.core.theory.registry.PresetCatalog
import com.hujiayucc.fretlogic.ui.components.ChordDiagramCanvas
import com.hujiayucc.fretlogic.ui.components.FretLabel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal suspend fun <T> calculate(block: () -> T): T = withContext(Dispatchers.Default) { block() }

internal fun miniChordDiagramMarkerY(
    fret: Int,
    baseDisplayFret: Int,
    fretRowCount: Int,
    top: Float,
    bottom: Float,
    markerRadius: Float,
    openIndicatorHeight: Float
): Float {
    require(fretRowCount > 0)
    if (fret <= 0) return top + openIndicatorHeight / 2f
    val fretboardTop = top + openIndicatorHeight
    val minY = fretboardTop + markerRadius
    val maxY = bottom - markerRadius
    val rowHeight = (bottom - fretboardTop) / fretRowCount
    return (fretboardTop + (fret - baseDisplayFret + 0.5f) * rowHeight).coerceIn(minY, maxY)
}

@Composable
internal fun TransposePage(container: AppContainer, tuning: Tuning, onReady: () -> Unit = {}) {
    val session = container.session
    val prefs = container.preferences
    val context = LocalContext.current
    val resources = LocalResources.current
    var preset by rememberSaveable { mutableStateOf(ProgressionPresetId.POP_AXIS) }
    var custom by rememberSaveable { mutableStateOf<String?>(null) }
    var edit by rememberSaveable { mutableStateOf(false) }
    var base by rememberSaveable { mutableIntStateOf(keyRoots.indexOfFirst { it == session.keyRoot }.coerceAtLeast(0)) }
    var syncedSessionKey by rememberSaveable { mutableStateOf(session.keyRoot.displayName()) }
    var target by rememberSaveable { mutableIntStateOf(10) }
    var secondTarget by rememberSaveable { mutableIntStateOf(1) }
    var preview by remember { mutableStateOf<ChordVoicing?>(null) }
    val pageActive = LocalWorkbenchPageActive.current
    LaunchedEffect(session.keyRoot) {
        val currentKey = session.keyRoot.displayName()
        if (currentKey != syncedSessionKey) {
            syncedSessionKey = currentKey
            base = keyRoots.indexOfFirst { it == session.keyRoot }.coerceAtLeast(0)
        }
    }
    LaunchedEffect(pageActive) {
        if (!pageActive) preview = null
    }
    val mode = if (custom == null && preset in setOf(ProgressionPresetId.MINOR_II_V_I, ProgressionPresetId.ANDALUSIAN)) {
        ScaleMode.NATURAL_MINOR
    } else session.mode
    val formula = custom ?: PresetCatalog.progressionRomanFormulas.getValue(preset).joinToString(" - ")
    val roots = listOf(keyRoots[base], keyRoots[target], keyRoots[secondTarget])
    val progressions = remember(formula, roots, mode) {
        roots.map { RomanOrChordTextProgressionCodec(it, mode).decode(formula).getOrNull() }
    }
    LaunchedEffect(progressions) {
        session.transposeAuditionChord = progressions.getOrNull(1)?.bars?.firstOrNull()?.chord
            ?: progressions.firstOrNull()?.bars?.firstOrNull()?.chord
    }
    val voicings by produceState<List<List<ChordVoicing?>>?>(null, progressions, tuning, prefs.capo) {
        value = null
        value = calculate {
            progressions.map { progression ->
                progression?.bars.orEmpty().map { bar -> VoicingGenerator.generate(bar.chord, tuning, prefs.capo, 1).firstOrNull() }
            }
        }
    }
    val suggestions by produceState<List<CapoSuggestion>?>(null, progressions[1], tuning, mode, roots[1]) {
        value = null
        value = calculate { CapoCalculator.suggest(progressions[1]?.bars.orEmpty().map { it.chord }, roots[1], mode, tuning) }
    }
    LaunchedEffect(voicings != null && suggestions != null) {
        if (voicings != null && suggestions != null) onReady()
    }
    val presets = presetLabels.map { stringResource(it) }
    val customLabel = stringResource(R.string.label_custom_formula)
    Text(stringResource(R.string.label_template), style = MaterialTheme.typography.titleMedium)
    ChipRow {
        OptionMenu(if (custom == null) presets[preset.ordinal] else customLabel, presets + customLabel) {
            if (it == presets.size) edit = true else { preset = ProgressionPresetId.entries[it]; custom = null }
        }
        Text(formula, style = MaterialTheme.typography.bodySmall)
    }
    ChipRow {
        Text(stringResource(R.string.label_base_key))
        OptionMenu(roots[0].displayName(), keyRoots.map { it.displayName() }) { base = it }
        Text(stringResource(R.string.label_target_key))
        OptionMenu(roots[1].displayName(), keyRoots.map { it.displayName() }) { target = it }
        OptionMenu(roots[2].displayName(), keyRoots.map { it.displayName() }) { secondTarget = it }
    }
    val degreeWidth = 64.dp
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(stringResource(R.string.label_degree), Modifier.width(degreeWidth),
            style = MaterialTheme.typography.bodySmall, maxLines = 1, textAlign = TextAlign.Center)
        roots.forEach { Text(it.displayName(), Modifier.weight(1f)) }
    }
    val entries = voicings
    if (entries == null) Text(stringResource(R.string.label_loading))
    else progressions.first()?.bars?.forEachIndexed { index, bar ->
        HorizontalDivider()
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(
                bar.romanHint.orEmpty(),
                Modifier.width(degreeWidth).padding(top = 10.dp),
                textAlign = TextAlign.Center
            )
            entries.forEachIndexed { column, items ->
                val voicing = items.getOrNull(index)
                val symbol = progressions[column]?.bars?.getOrNull(index)?.chord?.displayName().orEmpty()
                Column(Modifier.weight(1f)) {
                    TextButton({ preview = voicing; voicing?.let { container.audio.playVoicing(it, StrumMode.DOWN) } },
                        enabled = voicing != null, contentPadding = PaddingValues(3.dp)) { Text(symbol) }
                    if (voicing != null) {
                        MiniChordDiagram(
                            voicing,
                            prefs.leftHanded,
                            Modifier.fillMaxWidth().height((30.dp + 5.dp * voicing.fretRowCount.toFloat()).coerceAtLeast(45.dp))
                        )
                        Text(stringResource(when {
                            voicing.barres.isNotEmpty() -> R.string.label_barre
                            VoicingTag.OPEN in voicing.tags -> R.string.label_open
                            else -> R.string.label_fretted
                        }), style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }
    }
    Text(stringResource(R.string.label_capo_options) + " · " + roots[1].displayName(), style = MaterialTheme.typography.titleMedium)
    when {
        suggestions == null -> Text(stringResource(R.string.label_loading))
        suggestions.orEmpty().isEmpty() -> Text(stringResource(R.string.label_no_voicing))
        else -> suggestions.orEmpty().forEach { suggestion ->
            Row(Modifier.fillMaxWidth()) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.label_capo) + " ${suggestion.capoFret} · " +
                        stringResource(R.string.label_same_pitch, suggestion.shapeKeyRoot.displayName()))
                    Text(stringResource(R.string.label_capo_stats, suggestion.openChordCount, suggestion.barreCount),
                        style = MaterialTheme.typography.bodySmall)
                    Text(suggestion.mappedChords.joinToString("  ") { it.displayName() }, style = MaterialTheme.typography.bodySmall)
                }
                TextButton({
                    container.audio.stop()
                    base = target
                    syncedSessionKey = roots[1].displayName()
                    session.keyRoot = roots[1]
                    session.mode = mode
                    progressions[1]?.let { progression ->
                        session.replaceProgression(progression)
                        session.showSoundingChord(progression.bars.first().chord, suggestion.capoFret)
                    }
                    container.updatePreferences { it.copy(capo = suggestion.capoFret) }
                    Toast.makeText(
                        context,
                        resources.getString(R.string.transpose_capo_applied, roots[1].displayName(), suggestion.capoFret),
                        Toast.LENGTH_SHORT
                    ).show()
                }) { Text(stringResource(R.string.label_apply)) }
            }
        }
    }
    if (edit) InputDialog(customLabel, formula, stringResource(R.string.label_degree),
        stringResource(R.string.label_invalid_formula), { raw ->
            RomanOrChordTextProgressionCodec(roots[0], mode).decode(raw).getOrNull()?.bars?.all { it.romanHint != null } == true
        }, { custom = it }, { edit = false })
    preview?.takeIf { pageActive }?.let { voicing ->
        AlertDialog(onDismissRequest = { preview = null }, title = { Text(voicing.chord.displayName()) },
            text = { ChordDiagramCanvas(voicing, prefs.leftHanded, FretLabel.FINGER, voicing.chord.displayName(), emptySet(),
                { state -> state.midiNote?.let { container.audio.playWrittenNote(it, tuning) } }, Modifier.fillMaxWidth().height(275.dp)) },
            confirmButton = { TextButton({ container.audio.playVoicing(voicing, StrumMode.DOWN) }) { Text(stringResource(R.string.label_listen)) } },
            dismissButton = { TextButton({ preview = null }) { Text(stringResource(R.string.label_done)) } })
    }
}

@Composable
private fun MiniChordDiagram(voicing: ChordVoicing, leftHanded: Boolean, modifier: Modifier) {
    val tokens = com.hujiayucc.fretlogic.ui.theme.LocalFretLogicTheme.current
    val textMeasurer = rememberTextMeasurer()
    androidx.compose.foundation.Canvas(modifier) {
        val leftMargin = when {
            voicing.baseDisplayFret >= 10 -> 22.dp.toPx()
            voicing.baseDisplayFret > 1 -> 18.dp.toPx()
            else -> 6.dp.toPx()
        }
        val rightMargin = 6.dp.toPx()
        val width = (size.width - leftMargin - rightMargin).coerceAtLeast(1f)
        val top = 6.dp.toPx()
        val openIndicatorHeight = 9.dp.toPx()
        val fretboardTop = top + openIndicatorHeight
        val bottom = size.height - 6.dp.toPx()
        val height = (bottom - fretboardTop).coerceAtLeast(1f)
        val count = voicing.strings.size
        val radius = 2.5.dp.toPx()
        fun x(index: Int): Float = if (count < 2) leftMargin + width / 2f else {
            val column = if (leftHanded) count - 1 - index else index
            leftMargin + width * column / (count - 1)
        }
        for (row in 0..voicing.fretRowCount) {
            val y = fretboardTop + row * height / voicing.fretRowCount
            val isNut = row == 0 && voicing.baseDisplayFret == 1
            drawLine(
                color = if (isNut) tokens.boardText else tokens.fretWireColor,
                start = Offset(leftMargin, y),
                end = Offset(size.width - rightMargin, y),
                strokeWidth = if (isNut) 2.dp.toPx() else 1.dp.toPx()
            )
        }
        if (voicing.baseDisplayFret > 1) {
            val labelResult = textMeasurer.measure(
                "${voicing.baseDisplayFret}fr",
                TextStyle(fontSize = 8.sp)
            )
            val labelY = miniChordDiagramMarkerY(
                voicing.baseDisplayFret,
                voicing.baseDisplayFret,
                voicing.fretRowCount,
                top,
                bottom,
                radius,
                openIndicatorHeight
            )
            drawText(
                textLayoutResult = labelResult,
                color = tokens.boardText,
                topLeft = Offset(
                    ((leftMargin - labelResult.size.width) / 2f - 1.dp.toPx()).coerceAtLeast(0f),
                    labelY - labelResult.size.height / 2f
                )
            )
        }
        voicing.strings.forEach { string ->
            val sx = x(string.stringIndex)
            drawLine(tokens.stringColor, Offset(sx, fretboardTop), Offset(sx, bottom))
        }
        voicing.barres.forEach { barre ->
            val displayFret = barre.absoluteFret - voicing.capo
            if (displayFret > 0) {
                val fromX = x(barre.fromString)
                val toX = x(barre.toString)
                val y = miniChordDiagramMarkerY(
                    displayFret,
                    voicing.baseDisplayFret,
                    voicing.fretRowCount,
                    top,
                    bottom,
                    radius,
                    openIndicatorHeight
                )
                val color = tokens.tone(voicing.strings.getOrNull(barre.fromString)?.role ?: ChordToneRole.ROOT)
                drawRoundRect(
                    color = color,
                    topLeft = Offset(minOf(fromX, toX) - radius, y - radius),
                    size = Size(abs(fromX - toX) + radius * 2f, radius * 2f),
                    cornerRadius = CornerRadius(radius)
                )
            }
        }
        voicing.strings.forEach { string ->
            val sx = x(string.stringIndex)
            val fret = string.displayFret(voicing.capo)
            val marker = Offset(
                sx,
                miniChordDiagramMarkerY(
                    fret ?: -1,
                    voicing.baseDisplayFret,
                    voicing.fretRowCount,
                    top,
                    bottom,
                    radius,
                    openIndicatorHeight
                )
            )
            when (fret) {
                null -> {
                    val halfMark = 2.dp.toPx()
                    drawLine(tokens.boardText, marker + Offset(-halfMark, -halfMark),
                        marker + Offset(halfMark, halfMark), 1.dp.toPx())
                    drawLine(tokens.boardText, marker + Offset(-halfMark, halfMark),
                        marker + Offset(halfMark, -halfMark), 1.dp.toPx())
                }
                0 -> drawCircle(
                    tokens.tone(string.role), radius, marker,
                    style = Stroke(1.2.dp.toPx())
                )
                else -> {
                    val coveredByBarre = voicing.barres.any {
                        it.absoluteFret == string.absoluteFret &&
                            string.stringIndex in it.fromString..it.toString
                    }
                    if (!coveredByBarre) drawCircle(tokens.tone(string.role), radius, marker)
                }
            }
        }
    }
}
