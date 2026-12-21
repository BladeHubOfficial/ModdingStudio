package com.studio.draw

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

// Easing choice shared by the motion tween and the shape tween.
// 0-3 are presets; 4 is a custom curve defined by two handles (same idea as CSS cubic-bezier).
class EaseState {
    var ease by mutableIntStateOf(0)
    var x1 by mutableFloatStateOf(0.42f)
    var y1 by mutableFloatStateOf(0f)
    var x2 by mutableFloatStateOf(0.58f)
    var y2 by mutableFloatStateOf(1f)
    fun bezier() = floatArrayOf(x1, y1, x2, y2)
}

@Composable
fun EaseControls(s: EaseState) {
    Text("Easing")
    Row(Modifier.horizontalScroll(rememberScrollState())) {
        listOf("Linear", "Ease in", "Ease out", "Ease in-out", "Custom").forEachIndexed { i, name ->
            FilterChip(s.ease == i, { s.ease = i }, { Text(name) }, Modifier.padding(end = 4.dp))
        }
    }
    if (s.ease == 4) {
        Text("Curve handle 1: start ${"%.2f".format(s.x1)}, ${"%.2f".format(s.y1)}")
        Slider(s.x1, { s.x1 = it }, valueRange = 0f..1f)
        Slider(s.y1, { s.y1 = it }, valueRange = 0f..1f)
        Text("Curve handle 2: end ${"%.2f".format(s.x2)}, ${"%.2f".format(s.y2)}")
        Slider(s.x2, { s.x2 = it }, valueRange = 0f..1f)
        Slider(s.y2, { s.y2 = it }, valueRange = 0f..1f)
    }
}

@Composable
fun TweenDialog(draw: DrawView, close: () -> Unit) {
    var count by remember { mutableFloatStateOf(8f) }
    var dx by remember { mutableFloatStateOf(120f) }
    var dy by remember { mutableFloatStateOf(0f) }
    var turn by remember { mutableFloatStateOf(0f) }
    var scale by remember { mutableFloatStateOf(1f) }
    var fade by remember { mutableFloatStateOf(1f) }
    var usePath by remember { mutableStateOf(false) }
    var boxW by remember { mutableIntStateOf(1) }
    val points = remember { mutableStateListOf<Offset>() }
    val ease = remember { EaseState() }
    AlertDialog(onDismissRequest = close, title = { Text("Motion tween") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text("Moves this layer's drawing on the current frame across the next frames. Frames are added if needed. Existing drawings on those frames are replaced.")
                Text("Frames: ${count.toInt()}"); Slider(count, { count = it }, valueRange = 1f..24f)
                Row(Modifier.horizontalScroll(rememberScrollState())) {
                    FilterChip(!usePath, { usePath = false }, { Text("Straight line") }, Modifier.padding(end = 4.dp))
                    FilterChip(usePath, { usePath = true }, { Text("Draw a path") })
                }
                if (!usePath) {
                    Text("Move right: ${dx.toInt()} px"); Slider(dx, { dx = it }, valueRange = -500f..500f)
                    Text("Move down: ${dy.toInt()} px"); Slider(dy, { dy = it }, valueRange = -500f..500f)
                } else {
                    Text("Tap the drawing's current position first, then tap each point it should pass through.")
                    Canvas(Modifier.fillMaxWidth().aspectRatio(draw.cw.toFloat() / draw.ch).background(Color.White)
                        .border(1.dp, Color.Gray).onSizeChanged { boxW = it.width.coerceAtLeast(1) }
                        .pointerInput(Unit) { detectTapGestures { points.add(it) } }) {
                        for (i in 1 until points.size) drawLine(Color.Red, points[i - 1], points[i], 4f)
                        points.forEachIndexed { i, p -> drawCircle(if (i == 0) Color.Blue else Color.Red, 9f, p) }
                    }
                    Row {
                        TextButton({ if (points.isNotEmpty()) points.removeAt(points.lastIndex) }) { Text("Undo point") }
                        TextButton({ points.clear() }) { Text("Clear path") }
                    }
                }
                Text("Rotate: ${turn.toInt()}°"); Slider(turn, { turn = it }, valueRange = -360f..360f)
                Text("End scale: ${(scale * 100).toInt()}%"); Slider(scale, { scale = it }, valueRange = 0.2f..3f)
                Text("End opacity: ${(fade * 100).toInt()}%"); Slider(fade, { fade = it }, valueRange = 0f..1f)
                EaseControls(ease)
            }
        },
        confirmButton = {
            TextButton({
                val k = draw.cw.toFloat() / boxW
                val path = if (usePath && points.size >= 2) points.map { floatArrayOf(it.x * k, it.y * k) } else null
                draw.tween(count.toInt(), dx, dy, turn, scale, fade, ease.ease, ease.bezier(), path)
                close()
            }) { Text("Create") }
        },
        dismissButton = { TextButton(close) { Text("Cancel") } })
}

// Cross-dissolves from this frame's drawing to another frame's drawing. This approximates a
// shape tween; it does not morph outlines.
@Composable
fun ShapeTweenDialog(draw: DrawView, close: () -> Unit) {
    var target by remember { mutableStateOf<Int?>(null) }
    val ease = remember { EaseState() }
    AlertDialog(onDismissRequest = close, title = { Text("Shape tween") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text("Fills the frames between this one and the frame you pick by fading from one drawing into the other. It blends the two drawings; it doesn't morph their outlines.")
                Text("Tween to frame:")
                Row(Modifier.horizontalScroll(rememberScrollState())) {
                    repeat(draw.frames) { f ->
                        val thumb = remember(f) { draw.thumbnail(f).asImageBitmap() }
                        val chosen = target == f
                        Image(thumb, "Frame ${f + 1}", Modifier.padding(2.dp).size(48.dp)
                            .border(if (chosen) 3.dp else 1.dp, if (chosen) Color.Red else Color.Gray)
                            .clickable { if (f != draw.frame) target = f })
                    }
                }
                Text(target?.let { "Current frame ${draw.frame + 1} to frame ${it + 1}" } ?: "Tap a frame other than the current one")
                EaseControls(ease)
            }
        },
        confirmButton = {
            TextButton({ target?.let { draw.shapeTween(it, ease.ease, ease.bezier()) }; close() }, enabled = target != null) { Text("Create") }
        },
        dismissButton = { TextButton(close) { Text("Cancel") } })
}

@Composable
fun AudioDialog(draw: DrawView, close: () -> Unit) {
    val duration = draw.audioDurationMs.coerceAtLeast(1)
    var start by remember { mutableFloatStateOf(draw.audioStartMs.toFloat().coerceIn(0f, duration.toFloat())) }
    var end by remember { mutableFloatStateOf(if (draw.audioEndMs < 0) duration.toFloat() else draw.audioEndMs.toFloat().coerceIn(0f, duration.toFloat())) }
    var volume by remember { mutableFloatStateOf(draw.audioVol) }
    var wave by remember { mutableStateOf(draw.audioWaveform) }
    // The waveform is analyzed in the background, so check for it for a little while.
    LaunchedEffect(Unit) {
        var tries = 0
        while (wave == null && tries < 60) { delay(500); wave = draw.audioWaveform; tries++ }
    }
    fun commitTrim() {
        val e = end.toInt()
        draw.audioTrim(start.toInt(), if (e >= duration) -1 else e)
    }
    AlertDialog(onDismissRequest = close, title = { Text("Audio") },
        confirmButton = { TextButton(close) { Text("Done") } },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                val bars = wave
                Canvas(Modifier.fillMaxWidth().height(80.dp).background(Color(0xFF202020))) {
                    if (bars != null) {
                        val w = size.width / bars.size
                        bars.forEachIndexed { i, a ->
                            val h = (a * 3f).coerceIn(0.02f, 1f) * size.height
                            drawRect(Color(0xFF8FD3FF), Offset(i * w, (size.height - h) / 2), androidx.compose.ui.geometry.Size(w * 0.8f, h))
                        }
                    }
                    val sx = start / duration * size.width
                    val ex = end / duration * size.width
                    drawRect(Color(0x99000000), Offset(0f, 0f), androidx.compose.ui.geometry.Size(sx, size.height))
                    drawRect(Color(0x99000000), Offset(ex, 0f), androidx.compose.ui.geometry.Size(size.width - ex, size.height))
                    drawLine(Color.Green, Offset(sx, 0f), Offset(sx, size.height), 4f)
                    drawLine(Color.Red, Offset(ex, 0f), Offset(ex, size.height), 4f)
                }
                if (bars == null) Text("Analyzing the audio for the waveform, or this file can't be previewed.", style = MaterialTheme.typography.labelSmall)
                Text("Starts at ${"%.1f".format(start / 1000)} s")
                Slider(start, { start = it.coerceAtMost(end - 100f).coerceAtLeast(0f); commitTrim() }, valueRange = 0f..duration.toFloat())
                Text("Ends at ${"%.1f".format(end / 1000)} s of ${"%.1f".format(duration / 1000f)} s")
                Slider(end, { end = it.coerceAtLeast(start + 100f).coerceAtMost(duration.toFloat()); commitTrim() }, valueRange = 0f..duration.toFloat())
                Text("Volume ${(volume * 100).toInt()}%")
                Slider(volume, { volume = it; draw.audioVolume(it) }, valueRange = 0f..1f)
                Text("Trim decides which part plays and where it restarts when the animation loops. Scrubbing the timeline while paused seeks the audio too.",
                    style = MaterialTheme.typography.labelSmall)
            }
        })
}
