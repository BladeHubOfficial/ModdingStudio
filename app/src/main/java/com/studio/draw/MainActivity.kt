package com.studio.draw

import android.graphics.Bitmap
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import android.graphics.ColorMatrix
import android.graphics.ImageDecoder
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
import kotlin.math.cos
import kotlin.math.sin
import androidx.compose.ui.graphics.drawscope.Stroke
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
    private var settingsOpen by mutableStateOf(false)
    private var themeId by mutableIntStateOf(0)
    private val light get() = THEMES[themeId].isLight

    private fun chooseTheme(id: Int) {
        themeId = id.coerceIn(THEMES.indices)
        getSharedPreferences("ui", MODE_PRIVATE).edit().putInt("theme", themeId).apply()
    }

    private var exportFirst = false

    private fun openProject(dir: File, play: Boolean, export: Boolean = false) {
        exportFirst = export
        val (w, h) = Projects.dims(dir)
        draw = DrawView(this, dir, w, h, getSharedPreferences("ui", MODE_PRIVATE).getInt("fps", 12))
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
        themeId = getSharedPreferences("ui", MODE_PRIVATE).getInt("theme",
            getSharedPreferences("ui", MODE_PRIVATE).getBoolean("light", false).let { if (it) 1 else 0 }).coerceIn(THEMES.indices)
        setContent { MaterialTheme(colorScheme = THEMES[themeId].colorScheme()) { Surface(Modifier.fillMaxSize()) {
            if (settingsOpen) SettingsDialog { settingsOpen = false }
            val open = project
            BackHandler(open != null || gallery) { if (open != null) closeProject() else gallery = false }
            when {
                open != null -> key(open) { Studio() }
                gallery -> Gallery(filesDir, { gallery = false }) { d, play, export -> openProject(d, play, export) }
                else -> Home(light, { settingsOpen = true }) { gallery = true }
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
        var library by remember { mutableStateOf(false) }
        var tuning by remember { mutableStateOf(false) }
        var toolPopup by remember { mutableStateOf(false) }
        var filterMenu by remember { mutableStateOf(false) }
        var canvasMenu by remember { mutableStateOf(false) }
        var exitMenu by remember { mutableStateOf(false) }
        val uiPrefs = remember { getSharedPreferences("ui", MODE_PRIVATE) }
        val quickPick = remember { uiPrefs.getBoolean("quickPick", false) }
        val smoothZoom = remember { uiPrefs.getBoolean("smoothZoom", false) }
        val refPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
            if (uri != null) try {
                draw.reference = ImageDecoder.decodeBitmap(ImageDecoder.createSource(contentResolver, uri)) { d, info, _ ->
                    d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    val big = maxOf(info.size.width, info.size.height)
                    if (big > 2048) d.setTargetSize(info.size.width * 2048 / big, info.size.height * 2048 / big)
                }
                draw.invalidate()
            } catch (e: Exception) { Toast.makeText(this, "Couldn't open that image", Toast.LENGTH_SHORT).show() }
        }
        var mirror by remember { mutableStateOf(false) }
        var grid by remember { mutableStateOf(false) }
        var radial by remember { mutableIntStateOf(0) }
        var ruler by remember { mutableStateOf(false) }
        var writing by remember { mutableStateOf(false) }
        val importer = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
            if (uri != null) try {
                val image = ImageDecoder.decodeBitmap(ImageDecoder.createSource(contentResolver, uri)) { d, info, _ ->
                    d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    val big = maxOf(info.size.width, info.size.height)
                    if (big > 2048) d.setTargetSize(info.size.width * 2048 / big, info.size.height * 2048 / big)
                }
                draw.float(image.copy(Bitmap.Config.ARGB_8888, true))
                tool = Tool.LASSO
            } catch (e: Exception) { Toast.makeText(this, "Couldn't open that image", Toast.LENGTH_SHORT).show() }
        }
        val prefs = remember { getSharedPreferences("brushes", MODE_PRIVATE) }
        var settings by remember(brush) { mutableStateOf(loadBrush(prefs, brush)) }
        var presets by remember { mutableStateOf(loadPresets(prefs)) }
        fun use(it: Preset) {
            saveBrush(prefs, it.base, it.settings)
            brush = it.base; settings = it.settings; size = it.size; alpha = it.alpha; tool = Tool.BRUSH
        }
        fun keep(it: Preset) { presets = presets + it; savePresets(prefs, presets) }
        val scan = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
            if (uri != null) {
                val message = try {
                    val image = ImageDecoder.decodeBitmap(ImageDecoder.createSource(contentResolver, uri)) { d, info, _ ->
                        d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                        val big = maxOf(info.size.width, info.size.height)
                        if (big > 2000) d.setTargetSize(info.size.width * 2000 / big, info.size.height * 2000 / big)
                    }
                    val preset = importQr(image.copy(Bitmap.Config.ARGB_8888, false))
                    keep(preset); use(preset)
                    "Imported ${preset.name}: ${preset.note}"
                } catch (e: com.google.zxing.ReaderException) { "No readable QR code. Crop to the code and try again." }
                  catch (e: Exception) { e.message ?: "Import failed" }
                Toast.makeText(this, message, Toast.LENGTH_LONG).show()
            }
        }
        var exporting by remember { mutableStateOf(exportFirst.also { exportFirst = false }) }
        var rescue by remember { mutableStateOf(draw.recovered) }
        var version by remember { mutableIntStateOf(0) }
        draw.onChange = { version++ }
        fun exportPng(jpg: Boolean = false) {
            val ext = if (jpg) "jpg" else "png"
            val name = "drawing_${System.currentTimeMillis()}.$ext"
            val uri = ExportPaths.create(this, "Images", name, if (jpg) "image/jpeg" else "image/png")
            val ok = uri != null && runCatching {
                contentResolver.openOutputStream(uri)!!.use {
                    val flat = draw.flatten()
                    // JPEG has no transparency, so flatten onto white first.
                    val forJpg = if (!jpg) flat else Bitmap.createBitmap(flat.width, flat.height, Bitmap.Config.ARGB_8888).also { white ->
                        android.graphics.Canvas(white).apply { drawColor(android.graphics.Color.WHITE); drawBitmap(flat, 0f, 0f, null) }
                    }
                    check(forJpg.compress(if (jpg) Bitmap.CompressFormat.JPEG else Bitmap.CompressFormat.PNG, 92, it))
                }
                ExportPaths.finish(this, uri)
            }.isSuccess
            Toast.makeText(this, if (ok) "Saved to ${ExportPaths.label("Images")}" else "Export failed", Toast.LENGTH_LONG).show()
        }
        var topH by remember { mutableIntStateOf(0) }
        var bottomH by remember { mutableIntStateOf(0) }
        val bar = MaterialTheme.colorScheme.surface.copy(alpha = 0.4f)
        version.let { _ ->
            Box(Modifier.fillMaxSize().safeDrawingPadding()) {
                    AndroidView({ draw }, Modifier.fillMaxSize()) {
                        it.setPads(topH, bottomH)
                        it.settings = settings; it.mirror = mirror; it.radial = radial; it.ruler = ruler; it.grid = grid;
                        it.backdrop = THEMES[themeId].backdrop; it.quickPick = quickPick; it.smoothZoom = smoothZoom; if (tool != Tool.BOX && tool != Tool.LASSO && tool != Tool.WAND) it.place(); it.tool = tool; it.brush = brush; it.brushSize = size; it.brushAlpha = alpha; it.color = color.toArgb()
                        it.onPick = { c -> color = Color(c); tool = Tool.BRUSH }
                    }
                Column(Modifier.align(Alignment.TopCenter).fillMaxWidth().background(bar).blockTouches()
                    .onGloballyPositioned { topH = it.size.height }) {
                Row(Modifier.fillMaxWidth().padding(4.dp), Arrangement.SpaceBetween) {
                    Round(Icons.AutoMirrored.Filled.Undo, "Undo") { draw.undo() }
                    Round(Icons.AutoMirrored.Filled.Redo, "Redo") { draw.redo() }
                    Round(Icons.Filled.FitScreen, "Fit canvas") { draw.fit() }
                    Round(Icons.Filled.FileDownload, "Export") { draw.place(); exporting = true }
                    Round(Icons.Filled.Shield, "AntiCrash Undo") { rescue = true }
                }
                }
                Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(bar).blockTouches()
                    .onGloballyPositioned { bottomH = it.size.height }) {
                    if (panels) Column {
                        Stepper("%.0f".format(size), size, 1f..200f, 1f) { size = it }
                        Stepper("%.0f".format(alpha * 100), alpha, 0.05f..1f, 0.01f) { alpha = it }
                    }
                if ((tool == Tool.POLY || tool == Tool.CURVE) && draw.polyCount > 0) Row(Modifier.horizontalScroll(rememberScrollState()),
                    verticalAlignment = Alignment.CenterVertically) {
                    if (tool == Tool.POLY) {
                        TextButton({ draw.polyApply(false) }) { Text("Outline") }
                        TextButton({ draw.polyApply(true) }) { Text("Fill") }
                    } else Text(if (draw.polyCount == 1) "Tap the end point" else "Tap the bend point", Modifier.padding(8.dp))
                    TextButton({ draw.polyUndo() }) { Text("Undo point") }
                    TextButton({ draw.polyCancel() }) { Text("Cancel") }
                }
                if (draw.selecting) Row(Modifier.horizontalScroll(rememberScrollState())) {
                    TextButton({ draw.place() }) { Text("Apply") }
                    TextButton({ draw.cancelSelection() }) { Text("Cancel") }
                    TextButton({ draw.scaleSelection(1.1f) }) { Text("Bigger") }
                    TextButton({ draw.scaleSelection(0.9f) }) { Text("Smaller") }
                    TextButton({ draw.rotateSelection() }) { Text("Rotate 90°") }
                    TextButton({ draw.mirrorSelection() }) { Text("Flip H") }
                    TextButton({ draw.flipSelection() }) { Text("Flip V") }
                    TextButton({ draw.copySelection() }) { Text("Copy") }
                    TextButton({ draw.erase() }) { Text("Delete") }
                }
                if (panels) Frames(draw.frame, draw.frames, draw.edits, draw.playing) { draw.place(); exporting = true }
                Row(Modifier.fillMaxWidth().padding(4.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    val erasing = tool == Tool.ERASER
                    Round(if (erasing) Icons.Filled.AutoFixNormal else Icons.Filled.SwapHoriz, "Switch brush and eraser", erasing) {
                        tool = if (erasing) Tool.BRUSH else Tool.ERASER
                    }
                    Box {
                        Round(when (tool) {
                            Tool.ERASER -> Icons.Filled.AutoFixNormal
                            Tool.FILL -> Icons.Filled.FormatColorFill
                            Tool.PICK -> Icons.Filled.Colorize
                            Tool.BOX -> Icons.Filled.Crop
                            Tool.LASSO -> Icons.Filled.Gesture
                            Tool.GRADIENT -> Icons.Filled.Gradient
                            Tool.WAND -> Icons.Filled.AutoFixHigh
                            Tool.POLY -> Icons.Filled.Timeline
                            Tool.CURVE -> Icons.Filled.Waves
                            Tool.LINE, Tool.RECT, Tool.OVAL -> Icons.Filled.Edit
                            else -> Icons.Filled.Brush
                        }, "Tools", true) { toolPopup = true }
                        DropdownMenu(toolPopup, { toolPopup = false }) {
                            val tiles = listOf<Triple<ImageVector, String, () -> Unit>>(
                                Triple(Icons.Filled.Brush, "Brush", { tool = Tool.BRUSH; brushes = true }),
                                Triple(Icons.Filled.AutoFixNormal, "Eraser", { tool = Tool.ERASER }),
                                Triple(Icons.Filled.FormatColorFill, "Bucket", { tool = Tool.FILL }),
                                Triple(Icons.Filled.Colorize, "Eyedropper", { tool = Tool.PICK }),
                                Triple(Icons.Filled.Gesture, "Lasso", { tool = Tool.LASSO }),
                                Triple(Icons.Filled.Crop, "Select box", { tool = Tool.BOX }),
                                Triple(Icons.Filled.AutoFixHigh, "Magic wand", { tool = Tool.WAND }),
                                Triple(Icons.Filled.Timeline, "Polygon", { tool = Tool.POLY }),
                                Triple(Icons.Filled.Waves, "Curve", { tool = Tool.CURVE }),
                                Triple(Icons.Filled.Straighten, if (ruler) "Ruler: on" else "Ruler: off", { ruler = !ruler }),
                                Triple(Icons.Filled.ContentPaste, "Paste", { tool = Tool.LASSO; draw.paste() }),
                                Triple(Icons.Filled.TextFields, "Text", { writing = true }),
                                Triple(Icons.Filled.Gradient, "Gradient", { tool = Tool.GRADIENT }),
                                Triple(Icons.Filled.Edit, "Line", { tool = Tool.LINE }),
                                Triple(Icons.Filled.CropSquare, "Rectangle", { tool = Tool.RECT }),
                                Triple(Icons.Filled.RadioButtonUnchecked, "Ellipse", { tool = Tool.OVAL }),
                                Triple(Icons.Filled.Flip, if (mirror) "Mirror: on" else "Mirror: off", { mirror = !mirror }),
                                Triple(Icons.Filled.Flip, if (radial == 0) "Radial: off" else "Radial: $radial", { radial = when (radial) { 0 -> 3; 3 -> 4; 4 -> 6; 6 -> 8; else -> 0 } }),
                                Triple(Icons.Filled.Tune, "Filter", { filterMenu = true }),
                                Triple(Icons.Filled.GridOn, "Canvas", { canvasMenu = true }),
                                Triple(Icons.Filled.Settings, "Brush settings", { tuning = true }),
                                Triple(Icons.Filled.Search, "Brush library", { library = true }),
                            )
                            Column(Modifier.width(260.dp).heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                                tiles.chunked(2).forEach { pair ->
                                    Row {
                                        pair.forEach { (icon, label, run) -> Tile(icon, label) { toolPopup = false; run() } }
                                    }
                                }
                            }
                        }
                        DropdownMenu(brushes, { brushes = false }) {
                            DropdownMenuItem({ Text("Brush library and search…") }, { brushes = false; library = true })
                            Brush.entries.forEach { b ->
                                DropdownMenuItem({ Text(b.label) }, { brush = b; tool = Tool.BRUSH; brushes = false })
                            }
                            presets.forEach { p -> DropdownMenuItem({ Text("★ " + p.name) }, { use(p); brushes = false }) }
                            DropdownMenuItem({ Text("Save as custom brush") }, {
                                keep(Preset("${brush.label} ${presets.size + 1}", brush, size, alpha, settings)); brushes = false })
                            DropdownMenuItem({ Text("Import ibisPaint QR") }, { brushes = false; scan.launch("image/*") })
                            if (presets.isNotEmpty()) DropdownMenuItem({ Text("Delete last custom brush") }, {
                                presets = presets.dropLast(1); savePresets(prefs, presets); brushes = false })
                            DropdownMenuItem({ Text("Brush settings…") }, { brushes = false; tuning = true })
                        }
                    }
                    Box(Modifier.size(44.dp).border(2.dp, Color.Gray, CircleShape).clickable { tuning = true }, Alignment.Center) {
                        Text("%.0f".format(size))
                    }
                    Box(Modifier.size(40.dp).background(color).border(2.dp, Color.Gray).clickable { picking = true })
                    Round(if (panels) Icons.Filled.ArrowDownward else Icons.Filled.ArrowUpward, "Show or hide panels") { panels = !panels }
                    TextButton({ draw.place(); showLayers = true }) {
                        Icon(Icons.Filled.Layers, "Layers")
                        Text(" ${draw.layers.size}")
                    }
                    Box {
                        Round(Icons.AutoMirrored.Filled.ArrowBack, "Menu") { exitMenu = true }
                        DropdownMenu(exitMenu, { exitMenu = false }) {
                            DropdownMenuItem({ Text("Save image") }, { exitMenu = false; draw.place(); exportPng() },
                                leadingIcon = { Icon(Icons.Filled.Save, null) })
                            DropdownMenuItem({ Text("Export animation or sprite sheet") }, { exitMenu = false; draw.place(); exporting = true },
                                leadingIcon = { Icon(Icons.Filled.FileDownload, null) })
                            DropdownMenuItem({ Text("Theme: ${THEMES[themeId].label}") }, { exitMenu = false; settingsOpen = true },
                                leadingIcon = { Icon(Icons.Filled.Settings, null) })
                            DropdownMenuItem({ Text("Back to My Gallery") }, { exitMenu = false; closeProject() },
                                leadingIcon = { Icon(Icons.AutoMirrored.Filled.ArrowBack, null) })
                        }
                    }
                }
                }
            }
        }
        if (picking) ColorDialog(color, { color = it }) { picking = false }
        if (writing) {
            var text by remember { mutableStateOf("") }
            AlertDialog(onDismissRequest = { writing = false }, title = { Text("Add text") },
                text = { OutlinedTextField(text, { text = it }, label = { Text("Text (size follows brush size)") }) },
                confirmButton = {
                    TextButton({
                        writing = false
                        if (text.isNotBlank()) { draw.addText(text, (size * 2).coerceIn(24f, 400f)); tool = Tool.LASSO }
                    }) { Text("Add") }
                },
                dismissButton = { TextButton({ writing = false }) { Text("Cancel") } })
        }
        if (exporting) ExportDialog(draw, { exportPng(false) }, { exportPng(true) }) { exporting = false }
        if (rescue) RescueDialog { rescue = false }
        if (library) BrushLibraryDialog(presets, { presets = it; savePresets(prefs, it) }, { use(it) },
            { keep(Preset("${brush.label} ${presets.size + 1}", brush, size, alpha, settings)) },
            { scan.launch("image/*") }) { library = false }
        if (tuning) BrushDialog(brush, { brush = it; tool = Tool.BRUSH }, size, alpha, color, settings,
            { settings = it; saveBrush(prefs, brush, it) }) { tuning = false }
        if (filterMenu) ListDialog("Filter", listOf(
            "Brightness +" to { draw.filter(brightness(30f)) },
            "Brightness −" to { draw.filter(brightness(-30f)) },
            "Contrast +" to { draw.filter(contrast(1.25f)) },
            "Saturation +" to { draw.filter(ColorMatrix().apply { setSaturation(1.4f) }) },
            "Saturation −" to { draw.filter(ColorMatrix().apply { setSaturation(0.6f) }) },
            "Sepia" to { draw.filter(sepia()) },
            "Black and white" to { draw.filter(blackWhite()) },
            "Grayscale" to { draw.filter(ColorMatrix().apply { setSaturation(0f) }) },
            "Invert colors" to { draw.filter(ColorMatrix(floatArrayOf(-1f, 0f, 0f, 0f, 255f, 0f, -1f, 0f, 0f, 255f, 0f, 0f, -1f, 0f, 255f, 0f, 0f, 0f, 1f, 0f))) },
            "Blur (small)" to { draw.blur(4) },
            "Blur (large)" to { draw.blur(14) },
        )) { filterMenu = false }
        if (canvasMenu) ListDialog("Canvas", listOf(
            (if (grid) "Grid: on" else "Grid: off") to { grid = !grid },
            "Flip canvas view" to { draw.flipView() },
            "Fit canvas to screen" to { draw.fit() },
            "Import image…" to { importer.launch("image/*") },
            "Reference image…" to { refPicker.launch("image/*") },
            "Remove reference" to { draw.reference = null; draw.invalidate() },
            "Reference opacity +" to { draw.referenceAlpha = (draw.referenceAlpha + 40).coerceAtMost(255); draw.invalidate() },
            "Reference opacity −" to { draw.referenceAlpha = (draw.referenceAlpha - 40).coerceAtLeast(20); draw.invalidate() },
            "Clear layer" to { draw.clear() },
        )) { canvasMenu = false }
        if (showLayers) LayerDialog { showLayers = false; draw.changed() }
    }

    private fun brightness(d: Float) = ColorMatrix(floatArrayOf(1f, 0f, 0f, 0f, d, 0f, 1f, 0f, 0f, d, 0f, 0f, 1f, 0f, d, 0f, 0f, 0f, 1f, 0f))

    private fun contrast(c: Float): ColorMatrix {
        val o = 128f * (1 - c)
        return ColorMatrix(floatArrayOf(c, 0f, 0f, 0f, o, 0f, c, 0f, 0f, o, 0f, 0f, c, 0f, o, 0f, 0f, 0f, 1f, 0f))
    }

    private fun sepia() = ColorMatrix(floatArrayOf(.393f, .769f, .189f, 0f, 0f, .349f, .686f, .168f, 0f, 0f,
        .272f, .534f, .131f, 0f, 0f, 0f, 0f, 0f, 1f, 0f))

    private fun blackWhite(): ColorMatrix {
        val k = 100f
        val row = floatArrayOf(k * .3f, k * .59f, k * .11f, 0f, 128f - 128f * k)
        return ColorMatrix(row + row + row + floatArrayOf(0f, 0f, 0f, 1f, 0f))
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
        IconButton(click, Modifier.size(44.dp).background(if (on) colors.primary.copy(alpha = 0.9f) else colors.surfaceVariant.copy(alpha = 0.75f), CircleShape)) {
            Icon(icon, label, tint = if (on) colors.onPrimary else colors.onSurface)
        }
    }

    @Composable
    private fun Stepper(text: String, value: Float, range: ClosedFloatingPointRange<Float>, step: Float, set: (Float) -> Unit) {
        Row(Modifier.padding(horizontal = 6.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(text, Modifier.width(36.dp))
            Round(Icons.Filled.Remove, "Decrease") { set((value - step).coerceIn(range)) }
            Slider(value, set, Modifier.weight(1f).padding(horizontal = 8.dp), valueRange = range)
            Round(Icons.Filled.Add, "Increase") { set((value + step).coerceIn(range)) }
        }
    }

    @Composable
    private fun Frames(frame: Int, frames: Int, edits: Int, playing: Boolean, export: () -> Unit) {
        var menu by remember { mutableStateOf(false) }
        var tweening by remember { mutableStateOf(false) }
        var shaping by remember { mutableStateOf(false) }
        var settings by remember { mutableStateOf(false) }
        var clipSettings by remember { mutableStateOf(false) }
        var audioSettings by remember { mutableStateOf(false) }
        val audio = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) {
                runCatching { contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) }
                draw.setAudio(uri)
            }
        }
        if (tweening) TweenDialog(draw) { tweening = false }
        if (shaping) ShapeTweenDialog(draw) { shaping = false }
        if (settings) AnimationDialog { settings = false }
        if (audioSettings) AudioDialog(draw) { audioSettings = false }
        if (clipSettings) ListDialog("Drawing clip settings", listOf(
            "Hold frame" to { draw.addHold() },
            "Keyframe" to { draw.key(false) },
            "Blank keyframe" to { draw.key(true) },
            "Move left" to { draw.moveFrame(-1) },
            "Move right" to { draw.moveFrame(1) },
            "Copy frame" to { draw.copyFrame() },
            "Paste frame" to { draw.pasteFrame() },
            "Shape tween…" to { shaping = true },
            "Motion tween…" to { tweening = true },
        )) { clipSettings = false }
        Column(Modifier.background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)).padding(4.dp)) {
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
                        DropdownMenuItem({ Text("Animation settings") }, { menu = false; settings = true },
                            leadingIcon = { Icon(Icons.Filled.Settings, null) })
                        DropdownMenuItem({ Text(if (draw.hasAudio) "Remove audio track" else "Add audio track") },
                            { menu = false; if (draw.hasAudio) draw.setAudio(null) else audio.launch(arrayOf("audio/*")) },
                            leadingIcon = { Icon(Icons.Filled.Add, null) })
                        if (draw.hasAudio) DropdownMenuItem({ Text("Audio settings (trim, volume)") }, { menu = false; audioSettings = true },
                            leadingIcon = { Icon(Icons.Filled.Tune, null) })
                        DropdownMenuItem({ Text("Export animation or sprite sheet") }, { menu = false; export() },
                            leadingIcon = { Icon(Icons.Filled.FileDownload, null) })
                        Text("Manipulate clip", Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant).padding(8.dp),
                            style = MaterialTheme.typography.labelLarge)
                        DropdownMenuItem({ Text("Drawing clip settings") }, { menu = false; clipSettings = true },
                            leadingIcon = { Icon(Icons.Filled.Tune, null) })
                        DropdownMenuItem({ Text("Duplicate drawing clip") }, { menu = false; draw.duplicateFrame() },
                            leadingIcon = { Icon(Icons.Filled.ContentCopy, null) })
                        DropdownMenuItem({ Text("Delete drawing clip") }, { menu = false; draw.deleteFrame() },
                            leadingIcon = { Icon(Icons.Filled.Delete, null) })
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
        val prefs = remember { getSharedPreferences("colors", MODE_PRIVATE) }
        var style by remember { mutableIntStateOf(prefs.getInt("style", 0).coerceIn(0, 2)) }
        val history = remember { prefs.getString("h", "").orEmpty().split(",").mapNotNull { it.toIntOrNull() } }
        var palettes by remember { mutableStateOf(loadPalettes(prefs)) }
        var palette by remember { mutableIntStateOf(prefs.getInt("palette", 0).coerceIn(0, palettes.lastIndex)) }
        var naming by remember { mutableStateOf<String?>(null) }
        var renaming by remember { mutableStateOf<String?>(null) }
        var region by remember { mutableIntStateOf(0) }
        fun keepRecent() {
            val now = Color.hsv(h, s, v).toArgb()
            prefs.edit().putString("h", (listOf(now) + history.filter { it != now }).take(14).joinToString(",")).apply()
        }
        fun load(argb: Int) {
            val out = FloatArray(3)
            android.graphics.Color.colorToHSV(argb, out)
            h = out[0]; s = out[1]; v = out[2]
            hex = "%06X".format(argb and 0xFFFFFF)
            set(Color(argb or (0xFF shl 24)))
        }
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
        // ibisPaint style: a hue ring with a saturation and value square inside it.
        fun ringAt(p: Offset, side: Float, begin: Boolean) {
            val c = side / 2
            val ring = side * 0.11f
            val half = (c - ring) * 0.70f
            if (begin) region = if (hypot(p.x - c, p.y - c) >= c - ring - 2f) 1 else 2
            if (region == 1) {
                h = (Math.toDegrees(atan2(p.y - c, p.x - c).toDouble()).toFloat() + 360) % 360
            } else {
                s = ((p.x - (c - half)) / (2 * half)).coerceIn(0f, 1f)
                v = (1f - (p.y - (c - half)) / (2 * half)).coerceIn(0f, 1f)
            }
            apply()
        }
        // Adobe style: a saturation and value square with a hue bar beside it.
        fun squareAt(p: Offset, w: Float, hgt: Float) {
            s = (p.x / w).coerceIn(0f, 1f)
            v = 1f - (p.y / hgt).coerceIn(0f, 1f)
            apply()
        }
        fun barAt(p: Offset, hgt: Float) {
            h = (p.y / hgt).coerceIn(0f, 1f) * 359.9f
            apply()
        }
        fun savePals(list: List<Palette>) { palettes = list; savePalettes(prefs, list) }
        fun pick(i: Int) { palette = i; prefs.edit().putInt("palette", i).apply() }
        val hues = listOf(Color.Red, Color.Yellow, Color.Green, Color.Cyan, Color.Blue, Color.Magenta, Color.Red)
        AlertDialog(onDismissRequest = { keepRecent(); close() }, confirmButton = { TextButton({ keepRecent(); close() }) { Text("Done") } }, text = {
            Column(Modifier.verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
                Row(Modifier.horizontalScroll(rememberScrollState())) {
                    listOf("Legacy", "ibisPaint", "Adobe").forEachIndexed { i, name ->
                        FilterChip(style == i, { style = i; prefs.edit().putInt("style", i).apply() }, { Text(name) }, Modifier.padding(end = 4.dp))
                    }
                }
                when (style) {
                    0 -> {
                        Canvas(Modifier.size(220.dp)
                            .pointerInput(Unit) { detectTapGestures { at(it, size.width.toFloat()) } }
                            .pointerInput(Unit) { detectDragGestures { c, _ -> at(c.position, size.width.toFloat()) } }) {
                            drawCircle(GradientBrush.sweepGradient(hues))
                            drawCircle(GradientBrush.radialGradient(listOf(Color.White, Color.Transparent)))
                        }
                        LabeledSlider("Value", v, 0f..1f) { v = it; apply() }
                    }
                    1 -> Canvas(Modifier.size(240.dp)
                        .pointerInput(Unit) { detectTapGestures { ringAt(it, size.width.toFloat(), true) } }
                        .pointerInput(Unit) { detectDragGestures({ ringAt(it, size.width.toFloat(), true) }, onDrag = { c, _ -> ringAt(c.position, size.width.toFloat(), false) }) }) {
                        val side = size.width
                        val mid = Offset(side / 2, side / 2)
                        val ring = side * 0.11f
                        drawCircle(GradientBrush.sweepGradient(hues), radius = side / 2 - ring / 2, center = mid, style = Stroke(ring))
                        val half = (side / 2 - ring) * 0.70f
                        val corner = Offset(mid.x - half, mid.y - half)
                        val box = androidx.compose.ui.geometry.Size(half * 2, half * 2)
                        drawRect(GradientBrush.horizontalGradient(listOf(Color.White, Color.hsv(h, 1f, 1f)), startX = corner.x, endX = corner.x + box.width), corner, box)
                        drawRect(GradientBrush.verticalGradient(listOf(Color.Transparent, Color.Black), startY = corner.y, endY = corner.y + box.height), corner, box)
                        val dot = Offset(corner.x + s * box.width, corner.y + (1f - v) * box.height)
                        drawCircle(Color.White, 10f, dot, style = Stroke(3f))
                        drawCircle(Color.Black, 12f, dot, style = Stroke(1.5f))
                        val turn = Math.toRadians(h.toDouble())
                        val spot = Offset(mid.x + cos(turn).toFloat() * (side / 2 - ring / 2), mid.y + sin(turn).toFloat() * (side / 2 - ring / 2))
                        drawCircle(Color.White, ring / 2 + 1f, spot, style = Stroke(3f))
                        drawCircle(Color.Black, ring / 2 + 3f, spot, style = Stroke(1.5f))
                    }
                    else -> Row(verticalAlignment = Alignment.CenterVertically) {
                        Canvas(Modifier.size(200.dp)
                            .pointerInput(Unit) { detectTapGestures { squareAt(it, size.width.toFloat(), size.height.toFloat()) } }
                            .pointerInput(Unit) { detectDragGestures { c, _ -> squareAt(c.position, size.width.toFloat(), size.height.toFloat()) } }) {
                            drawRect(GradientBrush.horizontalGradient(listOf(Color.White, Color.hsv(h, 1f, 1f))))
                            drawRect(GradientBrush.verticalGradient(listOf(Color.Transparent, Color.Black)))
                            val dot = Offset(s * size.width, (1f - v) * size.height)
                            drawCircle(Color.White, 10f, dot, style = Stroke(3f))
                            drawCircle(Color.Black, 12f, dot, style = Stroke(1.5f))
                        }
                        Spacer(Modifier.width(12.dp))
                        Canvas(Modifier.width(30.dp).height(200.dp)
                            .pointerInput(Unit) { detectTapGestures { barAt(it, size.height.toFloat()) } }
                            .pointerInput(Unit) { detectDragGestures { c, _ -> barAt(c.position, size.height.toFloat()) } }) {
                            drawRect(GradientBrush.verticalGradient(hues))
                            val y = h / 360f * size.height
                            drawRect(Color.White, Offset(0f, y - 3f), androidx.compose.ui.geometry.Size(size.width, 6f), style = Stroke(2f))
                        }
                    }
                }
                val now = Color.hsv(h, s, v)
                Text("Red ${(now.red * 255).toInt()}  Green ${(now.green * 255).toInt()}  Blue ${(now.blue * 255).toInt()}")
                LabeledSlider("R", now.red, 0f..1f) { load(Color(it, now.green, now.blue).toArgb()) }
                LabeledSlider("G", now.green, 0f..1f) { load(Color(now.red, it, now.blue).toArgb()) }
                LabeledSlider("B", now.blue, 0f..1f) { load(Color(now.red, now.green, it).toArgb()) }
                if (history.isNotEmpty()) Row(Modifier.horizontalScroll(rememberScrollState())) {
                    history.forEach { c -> Box(Modifier.padding(3.dp).size(30.dp).background(Color(c)).border(1.dp, Color.Gray, CircleShape).clickable { load(c) }) }
                }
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
                Text("Palettes", Modifier.padding(top = 10.dp), style = MaterialTheme.typography.titleSmall)
                Row(Modifier.horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
                    palettes.forEachIndexed { i, p -> FilterChip(palette == i, { pick(i) }, { Text(p.name) }, Modifier.padding(end = 4.dp)) }
                    AssistChip({ naming = "" }, { Text("+ New") })
                }
                val current = palettes[palette.coerceIn(0, palettes.lastIndex)]
                Row(Modifier.horizontalScroll(rememberScrollState())) {
                    current.colors.forEach { c ->
                        Box(Modifier.padding(3.dp).size(32.dp).background(Color(c)).border(1.dp, Color.Gray, CircleShape)
                            .pointerInput(c) {
                                detectTapGestures(
                                    onLongPress = { savePals(palettes.mapIndexed { i, p -> if (i == palette) p.copy(colors = p.colors - c) else p }) },
                                    onTap = { load(c) })
                            })
                    }
                }
                Row(Modifier.horizontalScroll(rememberScrollState())) {
                    TextButton({
                        val color = Color.hsv(h, s, v).toArgb()
                        if (color !in current.colors) savePals(palettes.mapIndexed { i, p -> if (i == palette) p.copy(colors = p.colors + color) else p })
                    }) { Text("Add color") }
                    TextButton({ renaming = current.name }) { Text("Rename") }
                    if (palettes.size > 1) TextButton({ savePals(palettes.filterIndexed { i, _ -> i != palette }); pick(0) }) { Text("Delete") }
                }
                Text("Tap a swatch to use it, long-press to remove it.", style = MaterialTheme.typography.labelSmall)
            }
        })
        naming?.let { name ->
            AlertDialog(onDismissRequest = { naming = null }, title = { Text("New palette") },
                text = { OutlinedTextField(name, { naming = it }, singleLine = true, label = { Text("Name") }) },
                confirmButton = {
                    TextButton({
                        if (name.isNotBlank()) {
                            savePals(palettes + Palette(name.trim(), listOf(Color.hsv(h, s, v).toArgb())))
                            pick(palettes.lastIndex)
                        }
                        naming = null
                    }) { Text("Create") }
                },
                dismissButton = { TextButton({ naming = null }) { Text("Cancel") } })
        }
        renaming?.let { name ->
            AlertDialog(onDismissRequest = { renaming = null }, title = { Text("Rename palette") },
                text = { OutlinedTextField(name, { renaming = it }, singleLine = true, label = { Text("Name") }) },
                confirmButton = {
                    TextButton({
                        if (name.isNotBlank()) savePals(palettes.mapIndexed { i, p -> if (i == palette) p.copy(name = name.trim()) else p })
                        renaming = null
                    }) { Text("OK") }
                },
                dismissButton = { TextButton({ renaming = null }) { Text("Cancel") } })
        }
    }

    @Composable
    private fun AnimationDialog(close: () -> Unit) {
        var fps by remember { mutableIntStateOf(draw.fps) }
        var mode by remember { mutableIntStateOf(draw.playMode) }
        var onion by remember { mutableIntStateOf(draw.onionMode) }
        var count by remember { mutableIntStateOf(draw.onionRange) }
        var first by remember { mutableIntStateOf(draw.onionFirst) }
        var last by remember { mutableIntStateOf(draw.onionLast) }
        var past by remember { mutableIntStateOf(draw.pastColor) }
        var future by remember { mutableIntStateOf(draw.futureColor) }
        var picking by remember { mutableIntStateOf(0) }
        fun apply() {
            draw.fps = fps; draw.playMode = mode; draw.onionMode = onion; draw.onionRange = count
            draw.onionFirst = first; draw.onionLast = last; draw.pastColor = past; draw.futureColor = future
            draw.changed()
        }
        if (picking == 1) ColorDialog(Color(past), { past = it.toArgb(); apply() }) { picking = 0 }
        if (picking == 2) ColorDialog(Color(future), { future = it.toArgb(); apply() }) { picking = 0 }
        AlertDialog(onDismissRequest = { apply(); close() }, title = { Text("Animation") },
            confirmButton = { TextButton({ apply(); close() }) { Text("Done") } },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text("Frames per second")
                    Stepper("$fps", fps.toFloat(), 1f..60f, 1f) { fps = it.toInt(); apply() }
                    Text("Play options")
                    Row { listOf("Loop", "Ping-pong", "Once").forEachIndexed { i, name ->
                        FilterChip(mode == i, { mode = i; apply() }, { Text(name) }, Modifier.padding(end = 4.dp)) } }
                    Text("Onion skin: display mode")
                    Row { listOf("None", "Both", "Past", "Future").forEachIndexed { i, name ->
                        FilterChip(onion == i, { onion = i; apply() }, { Text(name) }, Modifier.padding(end = 4.dp)) } }
                    Text("Number of onion skins")
                    Stepper("$count", count.toFloat(), 1f..5f, 1f) { count = it.toInt(); apply() }
                    Text("First opacity")
                    Stepper("$first%", first.toFloat(), 0f..100f, 5f) { first = it.toInt(); apply() }
                    Text("Last opacity")
                    Stepper("$last%", last.toFloat(), 0f..100f, 5f) { last = it.toInt(); apply() }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Past color", Modifier.weight(1f))
                        Box(Modifier.size(44.dp, 28.dp).background(Color(past)).border(1.dp, Color.Gray).clickable { picking = 1 })
                    }
                    Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("Future color", Modifier.weight(1f))
                        Box(Modifier.size(44.dp, 28.dp).background(Color(future)).border(1.dp, Color.Gray).clickable { picking = 2 })
                    }
                }
            })
    }

    @Composable
    private fun SettingsDialog(close: () -> Unit) {
        val prefs = remember { getSharedPreferences("ui", MODE_PRIVATE) }
        var fps by remember { mutableIntStateOf(prefs.getInt("fps", 12)) }
        var quickPick by remember { mutableStateOf(prefs.getBoolean("quickPick", false)) }
        var smoothZoom by remember { mutableStateOf(prefs.getBoolean("smoothZoom", false)) }
        AlertDialog(onDismissRequest = close, title = { Text("Settings") }, confirmButton = { TextButton(close) { Text("Done") } },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text("Default project FPS")
                    Stepper("$fps", fps.toFloat(), 1f..60f, 1f) { fps = it.toInt(); prefs.edit().putInt("fps", fps).apply() }
                    Text("New and imported projects start at this speed. Existing projects keep their own.", style = MaterialTheme.typography.labelSmall)
                    Text("Theme", Modifier.padding(top = 12.dp))
                    THEMES.forEachIndexed { i, t ->
                        Row(Modifier.fillMaxWidth().clickable { chooseTheme(i) }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(themeId == i, { chooseTheme(i) })
                            Box(Modifier.size(20.dp).background(t.primary).padding(end = 4.dp))
                            Text(t.label, Modifier.padding(start = 8.dp))
                        }
                    }
                    Text("Interpolation on zoom in", Modifier.padding(top = 12.dp))
                    Row {
                        FilterChip(!smoothZoom, { smoothZoom = false; prefs.edit().putBoolean("smoothZoom", false).apply() }, { Text("Pixelated") })
                        FilterChip(smoothZoom, { smoothZoom = true; prefs.edit().putBoolean("smoothZoom", true).apply() }, { Text("Smooth") }, Modifier.padding(start = 6.dp))
                    }
                    Row(Modifier.fillMaxWidth().padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(quickPick, { quickPick = it; prefs.edit().putBoolean("quickPick", it).apply() })
                        Text("Quick color picker: hold the brush or eraser briefly to sample a color")
                    }
                }
            })
    }

    @Composable
    private fun Tile(icon: ImageVector, label: String, click: () -> Unit) {
        Column(Modifier.width(120.dp).clickable(onClick = click).padding(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(icon, null, Modifier.size(32.dp))
            Text(label, style = MaterialTheme.typography.labelSmall)
        }
    }

    @Composable
    private fun ListDialog(title: String, items: List<Pair<String, () -> Unit>>, close: () -> Unit) {
        AlertDialog(onDismissRequest = close, title = { Text(title) }, confirmButton = { TextButton(close) { Text("Close") } },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    items.forEach { (name, run) -> TextButton({ close(); run() }, Modifier.fillMaxWidth()) { Text(name) } }
                }
            })
    }

    @Composable
    private fun LayerDialog(close: () -> Unit) {
        var rename by remember { mutableStateOf<String?>(null) }
        var rev by remember { mutableIntStateOf(0) }
        var modeMenu by remember { mutableStateOf(false) }
        var maskMenu by remember { mutableStateOf(false) }
        fun change(block: () -> Unit) { block(); rev++; draw.invalidate() }
        val modes = listOf(BlendMode.SRC_OVER, BlendMode.MULTIPLY, BlendMode.SCREEN, BlendMode.OVERLAY, BlendMode.SOFT_LIGHT,
            BlendMode.HARD_LIGHT, BlendMode.PLUS, BlendMode.COLOR_DODGE, BlendMode.COLOR_BURN, BlendMode.DARKEN,
            BlendMode.LIGHTEN, BlendMode.DIFFERENCE, BlendMode.EXCLUSION, BlendMode.HUE, BlendMode.SATURATION,
            BlendMode.COLOR, BlendMode.LUMINOSITY)
        fun modeName(m: BlendMode) = if (m == BlendMode.SRC_OVER) "Normal" else m.name.lowercase().replace('_', ' ')
        Dialog(close, DialogProperties(usePlatformDefaultWidth = false)) {
            Surface(Modifier.fillMaxWidth().padding(8.dp), MaterialTheme.shapes.large) {
                rev.let { _ ->
                    val l = draw.layers[draw.current]
                    Column(Modifier.padding(12.dp)) {
                        rename?.let { name ->
                            AlertDialog(onDismissRequest = { rename = null }, title = { Text("Rename layer") },
                                text = { OutlinedTextField(name, { rename = it }, singleLine = true) },
                                confirmButton = { TextButton({ if (name.isNotBlank()) change { l.name = name }; rename = null }) { Text("OK") } })
                        }
                        Text("Layer", style = MaterialTheme.typography.titleMedium)
                        Row(Modifier.fillMaxWidth().heightIn(max = 300.dp)) {
                            Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                                draw.layers.indices.reversed().forEach { i ->
                                    val row = draw.layers[i]
                                    val thumb = remember(row, draw.edits, draw.frame) {
                                        val m = maxOf(draw.cw, draw.ch)
                                        Bitmap.createScaledBitmap(Bitmap.createBitmap(draw.cel(row, draw.frame), 0, 0, draw.cw, draw.ch),
                                            (64 * draw.cw / m).coerceAtLeast(1), (64 * draw.ch / m).coerceAtLeast(1), true).asImageBitmap()
                                    }
                                    val selected = i == draw.current
                                    val eye = if (row.visible) Icons.Filled.Visibility else Icons.Filled.VisibilityOff
                                    val lock = if (row.locked) Icons.Filled.Lock else Icons.Filled.LockOpen
                                    Row(Modifier.fillMaxWidth()
                                        .background(if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.25f) else Color.Transparent)
                                        .clickable { change { draw.current = i } }.padding(4.dp),
                                        verticalAlignment = Alignment.CenterVertically) {
                                        Image(thumb, null, Modifier.size(48.dp).background(Color.White).border(1.dp, Color.Gray))
                                        Column(Modifier.weight(1f).padding(start = 8.dp)) {
                                            Text(row.name + listOfNotNull(if (row.clip) "clipped" else null, if (row.guide) "guide" else null,
                                                if (row.hasMask) (if (row.editMask) "editing mask" else "mask") else null).joinToString("") { "  ($it)" }, maxLines = 1)
                                            Text("${(row.opacity * 100).toInt()}%  ${modeName(row.mode)}", style = MaterialTheme.typography.labelSmall)
                                        }
                                        IconButton({ change { row.locked = !row.locked } }) { Icon(lock, "Lock") }
                                        IconButton({ change { row.visible = !row.visible } }) { Icon(eye, "Visibility") }
                                    }
                                }
                            }
                            Column(Modifier.verticalScroll(rememberScrollState())) {
                                Round(Icons.Filled.Add, "Add layer") { change { draw.addLayer() } }
                                Round(Icons.Filled.ContentCopy, "Duplicate layer") { change { draw.duplicateLayer() } }
                                Round(Icons.Filled.MergeType, "Merge down") { change { draw.mergeDown() } }
                                Round(Icons.Filled.ArrowUpward, "Move up") { change { draw.moveLayer(1) } }
                                Round(Icons.Filled.ArrowDownward, "Move down") { change { draw.moveLayer(-1) } }
                                Round(Icons.Filled.Edit, "Rename") { rename = l.name }
                                Round(Icons.Filled.Delete, "Delete layer") { change { draw.deleteLayer() } }
                            }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            FilterChip(l.alphaLock, { change { l.alphaLock = !l.alphaLock } }, { Text("Alpha lock") })
                            FilterChip(l.clip, { change { l.clip = !l.clip } }, { Text("Clipping") }, Modifier.padding(start = 6.dp))
                            Box {
                                TextButton({ modeMenu = true }) { Text(modeName(l.mode)) }
                                DropdownMenu(modeMenu, { modeMenu = false }) {
                                    modes.forEach { m -> DropdownMenuItem({ Text(modeName(m)) }, { change { l.mode = m }; modeMenu = false }) }
                                }
                            }
                        }
                        Row(Modifier.horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
                            FilterChip(l.guide, { change { l.guide = !l.guide } }, { Text("Guide layer") })
                            if (!l.hasMask) {
                                Box {
                                    TextButton({ maskMenu = true }) { Text("Add mask…") }
                                    DropdownMenu(maskMenu, { maskMenu = false }) {
                                        DropdownMenuItem({ Text("Show all (paint to hide)") }, { change { draw.addMask(0) }; maskMenu = false })
                                        DropdownMenuItem({ Text("Hide all (paint to show)") }, { change { draw.addMask(1) }; maskMenu = false })
                                        DropdownMenuItem({ Text("Alpha mask from this layer") }, { change { draw.addMask(2) }; maskMenu = false })
                                    }
                                }
                            } else {
                                FilterChip(l.editMask, { change { l.editMask = !l.editMask } }, { Text("Edit mask") }, Modifier.padding(start = 6.dp))
                                FilterChip(l.maskOn, { change { l.maskOn = !l.maskOn } }, { Text("Mask on") }, Modifier.padding(start = 6.dp))
                                TextButton({ change { draw.invertMask() } }) { Text("Invert") }
                                TextButton({ change { draw.deleteMask() } }) { Text("Delete mask") }
                            }
                        }
                        if (l.guide) Text("Guide layers show while you draw but are left out of every export.", style = MaterialTheme.typography.labelSmall)
                        if (l.hasMask && l.editMask) Text("Editing the mask: the brush shows the layer, the eraser hides it. Hidden parts show faintly.", style = MaterialTheme.typography.labelSmall)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Round(Icons.Filled.Remove, "Less opaque") { change { l.opacity = (l.opacity - 0.05f).coerceAtLeast(0f) } }
                            Slider(l.opacity, { change { l.opacity = it } }, Modifier.weight(1f).padding(horizontal = 8.dp))
                            Round(Icons.Filled.Add, "More opaque") { change { l.opacity = (l.opacity + 0.05f).coerceAtMost(1f) } }
                            Text("${(l.opacity * 100).toInt()}%", Modifier.padding(start = 6.dp))
                        }
                        Row(Modifier.fillMaxWidth(), Arrangement.End) { TextButton(close) { Text("Done") } }
                    }
                }
            }
        }
    }

    @Composable
    private fun LabeledSlider(label: String, value: Float, range: ClosedFloatingPointRange<Float>, set: (Float) -> Unit) {
        Row(Modifier.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(label, Modifier.width(72.dp))
            Slider(value, set, valueRange = range)
        }
    }
}

// Bars are see-through, but touches on them must not start strokes on the canvas underneath.
private fun Modifier.blockTouches() = pointerInput(Unit) {
    awaitPointerEventScope { while (true) awaitPointerEvent().changes.forEach { it.consume() } }
}
