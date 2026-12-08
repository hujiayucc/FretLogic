package com.hujiayucc.fretlogic.ui.components

import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import kotlin.math.abs

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun FretSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
    onValueChangeFinished: (() -> Unit)? = null
) {
    val coerced = value.coerceIn(valueRange.start, valueRange.endInclusive)
    val sliderState = remember(valueRange) {
        SliderState(value = coerced, trackRange = valueRange)
    }
    LaunchedEffect(coerced, sliderState) {
        if (!sliderState.isDragging && abs(sliderState.value - coerced) > 1e-4f) {
            sliderState.value = coerced
        }
    }
    Slider(
        state = sliderState,
        onValueChange = { next ->
            sliderState.value = next
            onValueChange(next)
        },
        modifier = modifier,
        onValueChangeFinished = onValueChangeFinished
    )
}
