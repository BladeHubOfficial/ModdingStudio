package com.studio.draw

import android.graphics.Bitmap
import android.graphics.BlendMode
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.Brush as GradientBrush
import kotlin.math.atan2
import kotlin.math.hypot
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView

class MainActivity : ComponentActivity() {
    private lateinit var draw: DrawView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        draw = DrawView(this)
        setContent { MaterialTheme(colorScheme = darkColorScheme()) { Surface { Studio() } } }
    }

    override fun onStop() {
        draw.save()
        super.onStop()
    }

    @Composable
    private fun Studio() {
        var tool by remember { mutableStateOf(Tool.BRUSH) }
        var brush by remember { mutableStateOf(Brush.PEN) }
        var picking by remember { mutableStateOf(false) }
        var showLayers by remember { mutableStateOf(false) }
        var size by remember { mutableFloatStateOf(16f) }
        var alpha by remember { mutableFloatStateOf(1f) }
        var color by remember { mutableStateOf(Color.Black) }
        val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/png")) { uri ->
            if (uri != null) {
                val ok = runCatching {
                    contentResolver.openOutputStream(uri)!!.use { check(draw.flatten().compress(Bitmap.CompressFormat.PNG, 100, it)) }
                }.isSuccess
                Toast.makeText(this, if (ok) "PNG exported" else "Export failed. Try another folder.", Toast.LENGTH_SHORT).show()
            }
        }
        var version by remember { mutableIntStateOf(0) }
        draw.onChange = { version++ }
        Column(Modifier.fillMaxSize().safeDrawingPadding()) {
            Row(Modifier.horizontalScroll(rememberScrollState())) {
                listOf(Tool.BRUSH to "Brush", Tool.ERASER to "Eraser", Tool.FILL to "Fill", Tool.PICK to "Pick").forEach { (t, name) ->
                    FilterChip(tool == t, { tool = t }, { Text(name) })
                }
                TextButton({ showLayers = true }) { Text("Layers") }
                TextButton({ draw.undo() }) { Text("Undo") }
                TextButton({ draw.redo() }) { Text("Redo") }
                TextButton({ draw.fit() }) { Text("Fit") }
                TextButton({ draw.clear() }) { Text("Clear") }
                TextButton({ export.launch("drawing.png") }) { Text("Export") }
            }
            AndroidView({ draw }, Modifier.weight(1f).fillMaxWidth().clipToBounds()) {
                it.tool = tool; it.brush = brush; it.onPick = { c -> color = Color(c); tool = Tool.BRUSH }; it.brushSize = size; it.brushAlpha = alpha; it.color = color.toArgb()
            }
            Timeline(version)
            LabeledSlider("Size", size, 1f..200f) { size = it }
            LabeledSlider("Opacity", alpha, 0.05f..1f) { alpha = it }
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(36.dp).background(color, CircleShape).border(2.dp, Color.Gray, CircleShape).clickable { picking = true })
                Brush.entries.forEach { b ->
                    FilterChip(brush == b, { brush = b; tool = Tool.BRUSH }, { Text(b.label) }, Modifier.padding(start = 6.dp))
                }
            }
        }
        if (picking) ColorDialog(color, { color = it }) { picking = false }
        if (showLayers) LayerDialog { showLayers = false; version++ }
    }

    @Composable
    private fun Timeline(version: Int) {
        val play = if (draw.playing) "Stop" else "Play"
        val loop = if (draw.loop) "Loop on" else "Loop off"
        val onion = if (draw.onion) "Onion on" else "Onion off"
        val rate = "${draw.fps} fps +"
        Row(Modifier.horizontalScroll(rememberScrollState())) {
            TextButton({ draw.play() }) { Text(play) }
            TextButton({ draw.loop = !draw.loop; draw.changed() }) { Text(loop) }
            TextButton({ draw.onion = !draw.onion; draw.changed() }) { Text(onion) }
            TextButton({ draw.fps = (draw.fps - 1).coerceAtLeast(1); draw.changed() }) { Text("−") }
            TextButton({ draw.fps = (draw.fps + 1).coerceAtMost(30); draw.changed() }) { Text(rate) }
        }
        Row(Modifier.horizontalScroll(rememberScrollState())) {
            repeat(draw.frames) { f ->
                val label = "${f + 1}" + if (draw.isKey(f)) " ●" else ""
                FilterChip(f == draw.frame, { draw.show(f) }, { Text(label) }, Modifier.padding(horizontal = 2.dp))
            }
        }
        if (!draw.playing) Row(Modifier.horizontalScroll(rememberScrollState())) {
            TextButton({ draw.addHold() }) { Text("+Hold") }
            TextButton({ draw.key(false) }) { Text("Keyframe") }
            TextButton({ draw.key(true) }) { Text("Blank key") }
            TextButton({ draw.duplicateFrame() }) { Text("Duplicate") }
            TextButton({ draw.moveFrame(-1) }) { Text("Move left") }
            TextButton({ draw.moveFrame(1) }) { Text("Move right") }
            TextButton({ draw.deleteFrame() }) { Text("Delete frame") }
        }
    }

    @Composable
    private fun ColorDialog(start: Color, set: (Color) -> Unit, close: () -> Unit) {
        val first = remember { FloatArray(3).also { android.graphics.Color.colorToHSV(start.toArgb(), it) } }
        var h by remember { mutableFloatStateOf(first[0]) }
        var s by remember { mutableFloatStateOf(first[1]) }
        var v by remember { mutableFloatStateOf(first[2]) }
        var hex by remember { mutableStateOf("%06X".format(start.toArgb() and 0xFFFFFF)) }
        fun apply() {
            val c = Color.hsv(h, s, v)
            hex = "%06X".format(c.toArgb() and 0xFFFFFF)
            set(c)
        }
        fun at(p: Offset, side: Float) {
            val r = side / 2
            h = (Math.toDegrees(atan2(p.y - r, p.x - r).toDouble()).toFloat() + 360) % 360
            s = (hypot(p.x - r, p.y - r) / r).coerceAtMost(1f)
            if (v < 0.05f) v = 1f
            apply()
        }
        AlertDialog(onDismissRequest = close, confirmButton = { TextButton(close) { Text("Done") } }, text = {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Canvas(Modifier.size(220.dp)
                    .pointerInput(Unit) { detectTapGestures { at(it, size.width.toFloat()) } }
                    .pointerInput(Unit) { detectDragGestures { c, _ -> at(c.position, size.width.toFloat()) } }) {
                    drawCircle(GradientBrush.sweepGradient(listOf(Color.Red, Color.Yellow, Color.Green, Color.Cyan, Color.Blue, Color.Magenta, Color.Red)))
                    drawCircle(GradientBrush.radialGradient(listOf(Color.White, Color.Transparent)))
                }
                LabeledSlider("Value", v, 0f..1f) { v = it; apply() }
                OutlinedTextField(hex, { text ->
                    hex = text.removePrefix("#").take(6)
                    val n = hex.toIntOrNull(16)
                    if (hex.length == 6 && n != null) {
                        val out = FloatArray(3)
                        android.graphics.Color.colorToHSV(n or (0xFF shl 24), out)
                        h = out[0]; s = out[1]; v = out[2]
                        set(Color(n or (0xFF shl 24)))
                    }
                }, label = { Text("HEX") }, singleLine = true)
            }
        })
    }

    @Composable
    private fun LayerDialog(close: () -> Unit) {
        var rev by remember { mutableIntStateOf(0) }
        fun change(block: () -> Unit) { block(); rev++; draw.invalidate() }
        AlertDialog(onDismissRequest = close, confirmButton = { TextButton(close) { Text("Done") } }, text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                rev.let { _ ->
                    draw.layers.indices.reversed().forEach { i ->
                        val l = draw.layers[i]
                        val name = (if (i == draw.current) "● " else "") + l.name
                        val lock = if (l.locked) "Locked" else "Lock"
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(l.visible, { change { l.visible = it } })
                            TextButton({ change { draw.current = i } }, Modifier.weight(1f)) { Text(name) }
                            TextButton({ change { l.locked = !l.locked } }) { Text(lock) }
                        }
                    }
                    val l = draw.layers[draw.current]
                    LabeledSlider("Opacity", l.opacity, 0f..1f) { change { l.opacity = it } }
                    val modes = listOf(BlendMode.SRC_OVER, BlendMode.MULTIPLY, BlendMode.SCREEN, BlendMode.OVERLAY, BlendMode.PLUS)
                    val mode = "Blend: " + if (l.mode == BlendMode.SRC_OVER) "NORMAL" else l.mode.name
                    TextButton({ change { l.mode = modes[(modes.indexOf(l.mode) + 1) % modes.size] } }) { Text(mode) }
                    Row(Modifier.horizontalScroll(rememberScrollState())) {
                        TextButton({ change { draw.addLayer() } }) { Text("Add") }
                        TextButton({ change { draw.moveLayer(1) } }) { Text("Up") }
                        TextButton({ change { draw.moveLayer(-1) } }) { Text("Down") }
                        TextButton({ change { draw.deleteLayer() } }) { Text("Delete") }
                    }
                }
            }
        })
    }

    @Composable
    private fun LabeledSlider(label: String, value: Float, range: ClosedFloatingPointRange<Float>, set: (Float) -> Unit) {
        Row(Modifier.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(label, Modifier.width(72.dp))
            Slider(value, set, valueRange = range)
        }
    }
}
