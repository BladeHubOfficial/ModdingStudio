package com.studio.draw

import android.content.SharedPreferences
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import org.json.JSONObject
import kotlin.math.sin

private val KEYS: List<Pair<String, (BrushSettings) -> Float>> = listOf(
    "startSize" to { s -> s.startSize }, "endSize" to { s -> s.endSize }, "startOpacity" to { s -> s.startOpacity },
    "endOpacity" to { s -> s.endOpacity }, "startLength" to { s -> s.startLength }, "endLength" to { s -> s.endLength },
    "roundness" to { s -> s.roundness }, "angle" to { s -> s.angle }, "sizeJitter" to { s -> s.sizeJitter },
    "opacityJitter" to { s -> s.opacityJitter }, "scatter" to { s -> s.scatter }, "pressureSize" to { s -> s.pressureSize },
    "pressureOpacity" to { s -> s.pressureOpacity }, "minSize" to { s -> s.minSize }, "spacing" to { s -> s.spacing },
    "hardness" to { s -> s.hardness }, "stabilizer" to { s -> s.stabilizer },
    "texture" to { s -> s.texture }, "textureStrength" to { s -> s.textureStrength }, "textureScale" to { s -> s.textureScale },
    "blend" to { s -> s.blend }, "tiltSize" to { s -> s.tiltSize }, "tiltOpacity" to { s -> s.tiltOpacity },
)

fun settingsJson(s: BrushSettings) = JSONObject().also { o -> KEYS.forEach { (k, get) -> o.put(k, get(s).toDouble()) } }

fun settingsFrom(o: JSONObject, base: BrushSettings = BrushSettings()): BrushSettings {
    fun f(k: String, d: Float) = o.optDouble(k, d.toDouble()).toFloat()
    return BrushSettings(f("startSize", base.startSize), f("endSize", base.endSize), f("startOpacity", base.startOpacity),
        f("endOpacity", base.endOpacity), f("startLength", base.startLength), f("endLength", base.endLength),
        f("roundness", base.roundness), f("angle", base.angle), f("sizeJitter", base.sizeJitter),
        f("opacityJitter", base.opacityJitter), f("scatter", base.scatter), f("pressureSize", base.pressureSize),
        f("pressureOpacity", base.pressureOpacity), f("minSize", base.minSize), f("spacing", base.spacing),
        f("hardness", base.hardness), f("stabilizer", base.stabilizer),
        texture = f("texture", base.texture), textureStrength = f("textureStrength", base.textureStrength),
        textureScale = f("textureScale", base.textureScale), blend = f("blend", base.blend),
        tiltSize = f("tiltSize", base.tiltSize), tiltOpacity = f("tiltOpacity", base.tiltOpacity))
}

private fun fresh(b: Brush) = BrushSettings(hardness = if (b == Brush.WATERCOLOR) 0.75f else 0.3f)

fun loadBrush(p: SharedPreferences, b: Brush): BrushSettings =
    p.getString("brush2.${b.name}", null)?.let { runCatching { settingsFrom(JSONObject(it), fresh(b)) }.getOrNull() } ?: fresh(b)

fun saveBrush(p: SharedPreferences, b: Brush, s: BrushSettings) {
    p.edit().putString("brush2.${b.name}", settingsJson(s).toString()).apply()
}

// A sample stroke drawn from the settings. It approximates the real engine's look.
@Composable
fun StrokePreview(brush: Brush, s: BrushSettings, tip: Float, opacity: Float, color: Color, modifier: Modifier) {
    val hard = brush == Brush.PEN || brush == Brush.DIP || brush == Brush.MARKER || brush == Brush.FELT
    val line = hard && s.roundness >= 1f && s.sizeJitter == 0f && s.opacityJitter == 0f && s.scatter == 0f
    Canvas(modifier.background(Color.White)) {
        val rnd = kotlin.random.Random(7)
        val steps = 140
        val width = size.width * 0.9f
        var last: Offset? = null
        for (i in 0..steps) {
            val t = i / steps.toFloat()
            val d = t * 500f
            val left = (1 - t) * 500f
            var taper = 1f
            var fade = 1f
            if (d < s.startLength) { taper *= s.startSize + (1 - s.startSize) * d / s.startLength; fade *= s.startOpacity + (1 - s.startOpacity) * d / s.startLength }
            if (left < s.endLength) { taper *= s.endSize + (1 - s.endSize) * left / s.endLength; fade *= s.endOpacity + (1 - s.endOpacity) * left / s.endLength }
            var w = tip * taper
            var level = fade
            if (!line) { w *= 1 - s.sizeJitter * rnd.nextFloat(); level *= 1 - s.opacityJitter * rnd.nextFloat() }
            val at = Offset(size.width * 0.05f + t * width + if (line) 0f else (rnd.nextFloat() - 0.5f) * 2 * s.scatter * w,
                size.height / 2 + sin(t * 6.283f) * size.height * 0.22f)
            if (w > 0.3f) {
                val alpha = (opacity * level).coerceIn(0f, 1f)
                if (line) last?.let { drawLine(color, it, at, w, StrokeCap.Round, alpha = alpha) }
                else rotate(s.angle, at) {
                    drawOval(color, Offset(at.x - w / 2, at.y - w * s.roundness / 2), Size(w, w * s.roundness), alpha = alpha * (if (hard) 1f else 0.3f))
                }
            }
            last = at
        }
    }
}

@Composable
private fun Setting(label: String, value: Float, range: ClosedFloatingPointRange<Float>, show: (Float) -> String, set: (Float) -> Unit) {
    Row { Text(label, Modifier.weight(1f)); Text(show(value)) }
    Slider(value, set, valueRange = range)
}

private fun pct(v: Float) = "${(v * 100).toInt()}%"
private fun px(v: Float) = "${v.toInt()} px"

@Composable
fun BrushDialog(brush: Brush, pick: (Brush) -> Unit, tip: Float, opacity: Float, color: Color,
                s: BrushSettings, set: (BrushSettings) -> Unit, close: () -> Unit) {
    var tab by remember { mutableIntStateOf(1) }
    val tabs = listOf("Type", "Basic", "Shape", "Jitter", "Dynamic", "Texture", "Blend", "Settings")
    Dialog(close, DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxWidth().padding(12.dp), MaterialTheme.shapes.large) {
            Column(Modifier.padding(12.dp)) {
                Text("Brush: ${brush.label}", style = MaterialTheme.typography.titleMedium)
                StrokePreview(brush, s, minOf(tip, 40f), opacity, if (color == Color.White) Color.Black else color,
                    Modifier.fillMaxWidth().height(110.dp))
                Row(Modifier.horizontalScroll(rememberScrollState())) {
                    tabs.forEachIndexed { i, name -> FilterChip(tab == i, { tab = i }, { Text(name) }, Modifier.padding(end = 4.dp)) }
                }
                Column(Modifier.heightIn(max = 300.dp).verticalScroll(rememberScrollState())) {
                    when (tab) {
                        0 -> Brush.entries.forEach { b ->
                            Row(Modifier.fillMaxWidth().clickable { pick(b) }, verticalAlignment = Alignment.CenterVertically) {
                                StrokePreview(b, fresh(b), 14f, 1f, Color.Black, Modifier.width(150.dp).height(44.dp))
                                Text((if (b == brush) "● " else "") + b.label, Modifier.padding(start = 12.dp))
                            }
                        }
                        1 -> {
                            Text("Thickness and opacity change over the start and end durations of each stroke.")
                            Setting("Start thickness", s.startSize, 0f..2f, ::pct) { set(s.copy(startSize = it, startLength = if (s.startLength == 0f) 80f else s.startLength)) }
                            Setting("End thickness", s.endSize, 0f..2f, ::pct) { set(s.copy(endSize = it, endLength = if (s.endLength == 0f) 80f else s.endLength)) }
                            Setting("Start opacity", s.startOpacity, 0f..1f, ::pct) { set(s.copy(startOpacity = it, startLength = if (s.startLength == 0f) 80f else s.startLength)) }
                            Setting("End opacity", s.endOpacity, 0f..1f, ::pct) { set(s.copy(endOpacity = it, endLength = if (s.endLength == 0f) 80f else s.endLength)) }
                            Setting("Start duration", s.startLength, 0f..300f, ::px) { set(s.copy(startLength = it)) }
                            Setting("End duration", s.endLength, 0f..300f, ::px) { set(s.copy(endLength = it)) }
                        }
                        2 -> {
                            Text("Round tips are used when these are changed.")
                            Setting("Roundness", s.roundness, 0.1f..1f, ::pct) { set(s.copy(roundness = it)) }
                            Setting("Angle", s.angle, 0f..180f, { "${it.toInt()}°" }) { set(s.copy(angle = it)) }
                        }
                        3 -> {
                            Text("Applies to pencil, crayon, chalk, airbrush and watercolor.")
                            Setting("Size jitter", s.sizeJitter, 0f..1f, ::pct) { set(s.copy(sizeJitter = it)) }
                            Setting("Opacity jitter", s.opacityJitter, 0f..1f, ::pct) { set(s.copy(opacityJitter = it)) }
                            Setting("Scatter", s.scatter, 0f..1f, ::pct) { set(s.copy(scatter = it)) }
                        }
                        4 -> {
                            Setting("Pressure changes size", s.pressureSize, 0f..1f, ::pct) { set(s.copy(pressureSize = it)) }
                            Setting("Pressure changes opacity", s.pressureOpacity, 0f..1f, ::pct) { set(s.copy(pressureOpacity = it)) }
                            Setting("Minimum size", s.minSize, 0.05f..1f, ::pct) { set(s.copy(minSize = it)) }
                            Text("Tilt works with a stylus that reports pen angle. Lean the pen to widen or lighten the line.", style = MaterialTheme.typography.labelSmall)
                            Setting("Tilt changes size", s.tiltSize, 0f..1f, ::pct) { set(s.copy(tiltSize = it)) }
                            Setting("Tilt changes opacity", s.tiltOpacity, 0f..1f, ::pct) { set(s.copy(tiltOpacity = it)) }
                        }
                        5 -> {
                            Text("Texture is multiplied into the stroke and stays fixed to the canvas, like paper grain.")
                            BRUSH_TEXTURES.chunked(3).forEachIndexed { row, names ->
                                Row {
                                    names.forEachIndexed { col, name ->
                                        val index = row * 3 + col
                                        FilterChip(s.texture.toInt() == index, { set(s.copy(texture = index.toFloat())) }, { Text(name) }, Modifier.padding(end = 4.dp))
                                    }
                                }
                            }
                            Setting("Strength", s.textureStrength, 0.05f..1f, ::pct) { set(s.copy(textureStrength = it)) }
                            Setting("Size", s.textureScale, 0.5f..4f, { "%.1fx".format(it) }) { set(s.copy(textureScale = it)) }
                        }
                        6 -> {
                            Text("How the stroke mixes with the colors already on the layer. Not used by the eraser.")
                            BRUSH_BLENDS.chunked(3).forEachIndexed { row, names ->
                                Row {
                                    names.forEachIndexed { col, (name, _) ->
                                        val index = row * 3 + col
                                        FilterChip(s.blend.toInt() == index, { set(s.copy(blend = index.toFloat())) }, { Text(name) }, Modifier.padding(end = 4.dp))
                                    }
                                }
                            }
                        }
                        else -> {
                            Setting("Stabilizer", s.stabilizer, 0f..0.95f, ::pct) { set(s.copy(stabilizer = it)) }
                            Setting("Spacing", s.spacing, 0.05f..1f, ::pct) { set(s.copy(spacing = it)) }
                            Setting("Hardness", s.hardness, 0f..1f, ::pct) { set(s.copy(hardness = it)) }
                        }
                    }
                }
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                    TextButton({ set(fresh(brush)) }) { Text("Reset") }
                    TextButton(close) { Text("Done") }
                }
            }
        }
    }
}
