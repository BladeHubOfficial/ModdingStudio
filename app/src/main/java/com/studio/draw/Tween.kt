package com.studio.draw

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp

class TweenSpec(
    val count: Int, val dx: Float, val dy: Float, val turn: Float, val scale: Float, val endAlpha: Float,
    val ease: Int, val curve: FloatArray, val pathOn: Boolean, val bendX: Float, val bendY: Float,
)

object Ease {
    // CSS-style cubic bezier easing: the curve runs (0,0) -> (x1,y1) -> (x2,y2) -> (1,1). Returns the eased value for time t.
    fun bezier(t: Float, x1: Float, y1: Float, x2: Float, y2: Float): Float {
        if (t <= 0f) return 0f
        if (t >= 1f) return 1f
        var lo = 0f
        var hi = 1f
        var s = t
        repeat(24) {
            s = (lo + hi) / 2f
            val x = 3 * (1 - s) * (1 - s) * s * x1 + 3 * (1 - s) * s * s * x2 + s * s * s
            if (x < t) lo = s else hi = s
        }
        return 3 * (1 - s) * (1 - s) * s * y1 + 3 * (1 - s) * s * s * y2 + s * s * s
    }

    fun at(k: Float, ease: Int, c: FloatArray): Float = when (ease) {
        1 -> k * k
        2 -> 1 - (1 - k) * (1 - k)
        3 -> k * k * (3 - 2 * k)
        4 -> bezier(k, c[0], c[1], c[2], c[3])
        else -> k
    }
}

private val easeNames = listOf("Linear", "Ease in", "Ease out", "Ease in-out", "Custom curve")

// Easing picker with four sliders for the custom bezier curve and a small preview of the curve.
@Composable
private fun EasePicker(ease: Int, curve: FloatArray, setEase: (Int) -> Unit, setCurve: (Int, Float) -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState())) {
        easeNames.forEachIndexed { i, name -> FilterChip(ease == i, { setEase(i) }, { Text(name) }, Modifier.padding(end = 4.dp)) }
    }
    val line = MaterialTheme.colorScheme.primary
    val frame = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.4f)
    Canvas(Modifier.padding(vertical = 8.dp).size(96.dp).border(1.dp, frame)) {
        val w = size.width
        val h = size.height
        val path = Path()
        for (i in 0..40) {
            val k = i / 40f
            val e = Ease.at(k, ease, curve).coerceIn(-0.5f, 1.5f)
            val p = Offset(k * w, h - ((e + 0.0f) * h))
            if (i == 0) path.moveTo(p.x, p.y) else path.lineTo(p.x, p.y)
        }
        drawPath(path, line, style = Stroke(width = 3f))
    }
    if (ease == 4) {
        Text("Curve point 1 x: ${"%.2f".format(curve[0])}"); Slider(curve[0], { setCurve(0, it) }, valueRange = 0f..1f)
        Text("Curve point 1 y: ${"%.2f".format(curve[1])}"); Slider(curve[1], { setCurve(1, it) }, valueRange = -0.5f..1.5f)
        Text("Curve point 2 x: ${"%.2f".format(curve[2])}"); Slider(curve[2], { setCurve(2, it) }, valueRange = 0f..1f)
        Text("Curve point 2 y: ${"%.2f".format(curve[3])}"); Slider(curve[3], { setCurve(3, it) }, valueRange = -0.5f..1.5f)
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
    var ease by remember { mutableIntStateOf(0) }
    var curve by remember { mutableStateOf(floatArrayOf(0.25f, 0.1f, 0.25f, 1f)) }
    var pathOn by remember { mutableStateOf(false) }
    var bendX by remember { mutableFloatStateOf(0f) }
    var bendY by remember { mutableFloatStateOf(-120f) }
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
                Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    Text("Motion path (curved move)", Modifier.weight(1f))
                    Switch(pathOn, { pathOn = it })
                }
                if (pathOn) {
                    Text("Bend sideways: ${bendX.toInt()} px"); Slider(bendX, { bendX = it }, valueRange = -500f..500f)
                    Text("Bend up/down: ${bendY.toInt()} px"); Slider(bendY, { bendY = it }, valueRange = -500f..500f)
                }
                Text("Easing", Modifier.padding(top = 8.dp))
                EasePicker(ease, curve, { ease = it }, { i, v -> curve = curve.copyOf().also { c -> c[i] = v } })
            }
        },
        confirmButton = {
            TextButton({ draw.tween(TweenSpec(count.toInt(), dx, dy, turn, scale, fade, ease, curve, pathOn, bendX, bendY)); close() }) { Text("Create") }
        },
        dismissButton = { TextButton(close) { Text("Cancel") } })
}

@Composable
fun ShapeTweenDialog(draw: DrawView, close: () -> Unit) {
    var count by remember { mutableFloatStateOf(8f) }
    var ease by remember { mutableIntStateOf(0) }
    var curve by remember { mutableStateOf(floatArrayOf(0.25f, 0.1f, 0.25f, 1f)) }
    AlertDialog(onDismissRequest = close, title = { Text("Shape tween") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text("Cross-dissolves this layer from the drawing on this frame into the drawing on the end frame. First draw the end shape on its own keyframe, then pick how many frames apart they are. Frames in between are replaced.")
                Text("Frames to the end drawing: ${count.toInt()} (ends on frame ${draw.frame + 1 + count.toInt()})")
                Slider(count, { count = it }, valueRange = 2f..24f)
                Text("Easing", Modifier.padding(top = 8.dp))
                EasePicker(ease, curve, { ease = it }, { i, v -> curve = curve.copyOf().also { c -> c[i] = v } })
            }
        },
        confirmButton = { TextButton({ draw.shapeTween(count.toInt(), ease, curve); close() }) { Text("Create") } },
        dismissButton = { TextButton(close) { Text("Cancel") } })
}
