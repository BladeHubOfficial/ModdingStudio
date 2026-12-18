package com.studio.draw

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.dp

@Composable
fun TweenDialog(draw: DrawView, close: () -> Unit) {
    var count by remember { mutableFloatStateOf(8f) }
    var dx by remember { mutableFloatStateOf(120f) }
    var dy by remember { mutableFloatStateOf(0f) }
    var turn by remember { mutableFloatStateOf(0f) }
    var scale by remember { mutableFloatStateOf(1f) }
    var fade by remember { mutableFloatStateOf(1f) }
    var ease by remember { mutableIntStateOf(0) }
    AlertDialog(onDismissRequest = close, title = { Text("Motion tween") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text("Moves this layer's drawing on the current frame across the next frames. Frames are added if needed. Existing drawings on those frames are replaced.")
                Text("Frames: ${count.toInt()}"); Slider(count, { count = it }, valueRange = 1f..24f)
                Text("Move right: ${dx.toInt()} px"); Slider(dx, { dx = it }, valueRange = -500f..500f)
                Text("Move down: ${dy.toInt()} px"); Slider(dy, { dy = it }, valueRange = -500f..500f)
                Text("Rotate: ${turn.toInt()}°"); Slider(turn, { turn = it }, valueRange = -360f..360f)
                Text("End scale: ${(scale * 100).toInt()}%"); Slider(scale, { scale = it }, valueRange = 0.2f..3f)
                Text("End opacity: ${(fade * 100).toInt()}%"); Slider(fade, { fade = it }, valueRange = 0f..1f)
                Row(Modifier.horizontalScroll(rememberScrollState())) {
                    listOf("Linear", "Ease in", "Ease out", "Ease in-out").forEachIndexed { i, name ->
                        FilterChip(ease == i, { ease = i }, { Text(name) }, Modifier.padding(end = 4.dp))
                    }
                }
            }
        },
        confirmButton = { TextButton({ draw.tween(count.toInt(), dx, dy, turn, scale, fade, ease); close() }) { Text("Create") } },
        dismissButton = { TextButton(close) { Text("Cancel") } })
}
