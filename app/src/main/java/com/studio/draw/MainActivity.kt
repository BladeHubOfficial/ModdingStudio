package com.studio.draw

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import java.io.File
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.*
import androidx.compose.material.icons.filled.*
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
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
    private var project by mutableStateOf<File?>(null)
    private var gallery by mutableStateOf(false)

    private fun openProject(dir: File, play: Boolean) {
        draw = DrawView(this, dir)
        if (play) draw.play()
        project = dir
    }

    private fun closeProject() {
        draw.close()
        project = null
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Projects.migrate(filesDir)
        setContent { MaterialTheme(colorScheme = darkColorScheme(primary = Color(0xFFBCAFFF), onPrimary = Color(0xFF091A4F),
            surface = Color(0xFF0E1530), surfaceVariant = Color(0xFF1C2650))) { Surface(Modifier.fillMaxSize()) {
            val open = project
            BackHandler(open != null || gallery) { if (open != null) closeProject() else gallery = false }
            when {
                open != null -> key(open) { Studio() }
                gallery -> Gallery(filesDir, { gallery = false }, ::openProject)
                else -> Home { gallery = true }
            }
        } } }
    }

    override fun onStart() {
        super.onStart()
        if (project != null) draw.start()
    }

    override fun onStop() {
        if (project != null) draw.save()
        super.onStop()
    }

    @Composable
    private fun Studio() {
        var tool by remember { mutableStateOf(Tool.BRUSH) }
        var brush by remember { mutableStateOf(Brush.PEN) }
        var size by remember { mutableFloatStateOf(16f) }
        var alpha by remember { mutableFloatStateOf(1f) }
        var color by remember { mutableStateOf(Color.Black) }
        var picking by remember { mutableStateOf(false) }
        var showLayers by remember { mutableStateOf(false) }
        var panels by remember { mutableStateOf(true) }
        var brushes by remember { mutableStateOf(false) }
        var tuning by remember { mutableStateOf(false) }
        val prefs = remember { getSharedPreferences("brushes", MODE_PRIVATE) }
        var settings by remember(brush) { mutableStateOf(loadBrush(prefs, brush)) }
        var exporting by remember { mutableStateOf(false) }
        var rescue by remember { mutableStateOf(draw.recovered) }
        var version by remember { mutableIntStateOf(0) }
        draw.onChange = { version++ }
        val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/png")) { uri ->
            if (uri != null) {
                val ok = runCatching {
                    contentResolver.openOutputStream(uri)!!.use { check(draw.flatten().compress(Bitmap.CompressFormat.PNG, 100, it)) }
                }.isSuccess
                Toast.makeText(this, if (ok) "PNG exported" else "Export failed. Try another folder.", Toast.LENGTH_SHORT).show()
            }
        }
        version.let { _ ->
            Column(Modifier.fillMaxSize().safeDrawingPadding()) {
                Row(Modifier.fillMaxWidth().padding(4.dp), Arrangement.SpaceBetween) {
                    Round(Icons.AutoMirrored.Filled.Undo, "Undo") { draw.undo() }
                    Round(Icons.AutoMirrored.Filled.Redo, "Redo") { draw.redo() }
                    Round(Icons.Filled.FormatColorFill, "Fill", tool == Tool.FILL) { tool = Tool.FILL }
                    Round(Icons.Filled.Colorize, "Eyedropper", tool == Tool.PICK) { tool = Tool.PICK }
                    Round(Icons.Filled.FitScreen, "Fit canvas") { draw.fit() }
                    Round(Icons.Filled.Delete, "Clear drawing") { draw.clear() }
                    Round(Icons.Filled.FileDownload, "Export") { exporting = true }
                    Round(Icons.Filled.Shield, "AntiCrash Undo") { rescue = true }
                }
                Box(Modifier.weight(1f).fillMaxWidth().clipToBounds()) {
                    AndroidView({ draw }, Modifier.fillMaxSize()) {
                        it.settings = settings; it.tool = tool; it.brush = brush; it.brushSize = size; it.brushAlpha = alpha; it.color = color.toArgb()
                        it.onPick = { c -> color = Color(c); tool = Tool.BRUSH }
                    }
                    if (panels) Column(Modifier.align(Alignment.BottomCenter)) {
                        Stepper("%.0f".format(size), size, 1f..200f, 1f) { size = it }
                        Stepper("%.0f".format(alpha * 100), alpha, 0.05f..1f, 0.01f) { alpha = it }
                    }
                }
                if (panels) Frames(draw.frame, draw.frames, draw.edits, draw.playing)
                Row(Modifier.fillMaxWidth().padding(4.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    val erasing = tool == Tool.ERASER
                    Round(if (erasing) Icons.Filled.AutoFixNormal else Icons.Filled.SwapHoriz, "Switch brush and eraser", erasing) {
                        tool = if (erasing) Tool.BRUSH else Tool.ERASER
                    }
                    Box {
                        Round(Icons.Filled.Brush, "Brushes", tool == Tool.BRUSH) { brushes = true }
                        DropdownMenu(brushes, { brushes = false }) {
                            Brush.entries.forEach { b ->
                                DropdownMenuItem({ Text(b.label) }, { brush = b; tool = Tool.BRUSH; brushes = false })
                            }
                            DropdownMenuItem({ Text("Brush settings…") }, { brushes = false; tuning = true })
                        }
                    }
                    Box(Modifier.size(44.dp).border(2.dp, Color.Gray, CircleShape).clickable { tuning = true }, Alignment.Center) {
                        Text("%.0f".format(size))
                    }
                    Box(Modifier.size(40.dp).background(color).border(2.dp, Color.Gray).clickable { picking = true })
                    Round(if (panels) Icons.Filled.ArrowDownward else Icons.Filled.ArrowUpward, "Show or hide panels") { panels = !panels }
                    TextButton({ showLayers = true }) {
                        Icon(Icons.Filled.Layers, "Layers")
                        Text(" ${draw.layers.size}")
                    }
                    Round(Icons.AutoMirrored.Filled.ArrowBack, "Save and close") { closeProject() }
                }
            }
        }
        if (picking) ColorDialog(color, { color = it }) { picking = false }
        if (exporting) ExportDialog(draw, { export.launch("drawing.png") }) { exporting = false }
        if (rescue) RescueDialog { rescue = false }
        if (tuning) BrushDialog(brush.label, settings, { settings = it; saveBrush(prefs, brush, it) }) { tuning = false }
        if (showLayers) LayerDialog { showLayers = false; draw.changed() }
    }

    @Composable
    private fun RescueDialog(close: () -> Unit) {
        var rev by remember { mutableIntStateOf(0) }
        val items = remember(rev) { draw.history().mapNotNull { draw.preview(it)?.asImageBitmap() } }
        AlertDialog(onDismissRequest = close,
            title = { Text("AntiCrash Undo") },
            text = {
                Column {
                    if (draw.recovered) Text("The last session didn't close normally. Your latest saved work was restored.")
                    Text(if (items.isEmpty()) "No recovery steps yet." else "Newest first. Each picture is how that area looked before the action.")
                    Row(Modifier.horizontalScroll(rememberScrollState())) {
                        items.forEach { Image(it, "Recovery step", Modifier.padding(4.dp).size(56.dp).background(Color.White)) }
                    }
                    TextButton({ draw.discardHistory(); rev++ }) { Text("Discard history") }
                }
            },
            confirmButton = { TextButton({ draw.antiCrashUndo(); rev++ }) { Text("Undo latest") } },
            dismissButton = { TextButton(close) { Text("Close") } })
    }

    @Composable
    private fun Round(icon: ImageVector, label: String, on: Boolean = false, click: () -> Unit) {
        val colors = MaterialTheme.colorScheme
        IconButton(click, Modifier.size(44.dp).background(if (on) colors.primary else colors.surfaceVariant, CircleShape)) {
            Icon(icon, label, tint = if (on) colors.onPrimary else colors.onSurface)
        }
    }

    @Composable
    private fun Stepper(text: String, value: Float, range: ClosedFloatingPointRange<Float>, step: Float, set: (Float) -> Unit) {
        Row(Modifier.padding(horizontal = 6.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(text, Modifier.width(36.dp), color = Color.White)
            Round(Icons.Filled.Remove, "Decrease") { set((value - step).coerceIn(range)) }
            Slider(value, set, Modifier.weight(1f).padding(horizontal = 8.dp), valueRange = range)
            Round(Icons.Filled.Add, "Increase") { set((value + step).coerceIn(range)) }
        }
    }

    @Composable
    private fun Frames(frame: Int, frames: Int, edits: Int, playing: Boolean) {
        var menu by remember { mutableStateOf(false) }
        Column(Modifier.background(MaterialTheme.colorScheme.surfaceVariant).padding(4.dp)) {
            Text("${frame + 1}/$frames", style = MaterialTheme.typography.labelSmall)
            Row(verticalAlignment = Alignment.CenterVertically) {
                LazyRow(Modifier.weight(1f)) {
                    items(frames) { f ->
                        val thumb = remember(f, edits) { draw.thumbnail(f).asImageBitmap() }
                        val edge = if (f == frame) MaterialTheme.colorScheme.primary else Color.Transparent
                        Image(thumb, "Frame ${f + 1}", Modifier.padding(2.dp).size(52.dp).border(3.dp, edge).clickable { draw.show(f) })
                    }
                }
                Round(Icons.Filled.Add, "New frame") { if (!playing) draw.addFrame() }
                Round(if (playing) Icons.Filled.Stop else Icons.Filled.PlayArrow, "Play or stop") { draw.play() }
                Box {
                    Round(Icons.Filled.MoreVert, "Frame options") { menu = true }
                    DropdownMenu(menu && !playing, { menu = false }) {
                        val options = listOf<Pair<String, () -> Unit>>(
                            "Hold frame" to { draw.addHold() },
                            "Keyframe" to { draw.key(false) },
                            "Blank keyframe" to { draw.key(true) },
                            "Duplicate" to { draw.duplicateFrame() },
                            "Move left" to { draw.moveFrame(-1) },
                            "Move right" to { draw.moveFrame(1) },
                            "Delete frame" to { draw.deleteFrame() },
                            (if (draw.loop) "Loop: on" else "Loop: off") to { draw.loop = !draw.loop },
                            (if (draw.onion) "Onion skin: on" else "Onion skin: off") to { draw.onion = !draw.onion },
                            "Faster (${draw.fps} fps)" to { draw.fps = (draw.fps + 1).coerceAtMost(30) },
                            "Slower (${draw.fps} fps)" to { draw.fps = (draw.fps - 1).coerceAtLeast(1) },
                        )
                        options.forEach { (name, run) ->
                            DropdownMenuItem({ Text(name) }, { menu = false; run(); draw.changed() })
                        }
                    }
                }
            }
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
