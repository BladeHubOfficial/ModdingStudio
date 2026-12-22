package com.studio.draw

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

private class LibraryItem(val preset: Preset, val category: String, val mine: Boolean)

private fun built(name: String, base: Brush, size: Float, alpha: Float, s: BrushSettings) = Preset(name, base, size, alpha, s)

// Ready-made brushes that come with the app. They use the same settings as any custom brush.
private val BUILT_IN: List<Pair<String, Preset>> = listOf(
    "Basic" to built("Pen", Brush.PEN, 12f, 1f, BrushSettings()),
    "Basic" to built("Ink liner", Brush.PEN, 6f, 1f, BrushSettings(startSize = 0.3f, startLength = 60f, endSize = 0.2f, endLength = 90f, minSize = 0.2f)),
    "Basic" to built("Marker", Brush.MARKER, 24f, 0.8f, BrushSettings()),
    "Basic" to built("Soft airbrush", Brush.AIR, 40f, 0.6f, BrushSettings(hardness = 0.1f)),
    "Basic" to built("Watercolor wash", Brush.WATERCOLOR, 50f, 0.5f, BrushSettings(hardness = 0.75f)),
    "Textured" to built("Paper pencil", Brush.PENCIL, 10f, 0.9f, BrushSettings(texture = 1f, textureStrength = 0.7f)),
    "Textured" to built("Canvas marker", Brush.MARKER, 30f, 0.9f, BrushSettings(texture = 2f, textureStrength = 0.6f, textureScale = 1.5f)),
    "Textured" to built("Grain crayon", Brush.CRAYON, 22f, 0.9f, BrushSettings(texture = 3f, textureStrength = 0.5f)),
    "Textured" to built("Hatch pen", Brush.PEN, 14f, 1f, BrushSettings(texture = 4f, textureStrength = 0.8f, textureScale = 1.2f)),
    "Textured" to built("Halftone spray", Brush.AIR, 50f, 1f, BrushSettings(hardness = 0.4f, texture = 5f, textureStrength = 1f)),
    "Textured" to built("Charcoal", Brush.CHALK, 26f, 0.9f, BrushSettings(scatter = 0.1f, texture = 1f, textureStrength = 0.85f, textureScale = 0.8f)),
    "Blend" to built("Multiply shader", Brush.AIR, 60f, 0.35f, BrushSettings(hardness = 0.2f, blend = 1f)),
    "Blend" to built("Screen glow", Brush.AIR, 50f, 0.4f, BrushSettings(hardness = 0.2f, blend = 2f)),
    "Blend" to built("Overlay tint", Brush.AIR, 80f, 0.3f, BrushSettings(hardness = 0.2f, blend = 3f)),
    "Blend" to built("Dodge highlight", Brush.AIR, 40f, 0.3f, BrushSettings(hardness = 0.2f, blend = 6f)),
    "Blend" to built("Darken pen", Brush.PEN, 14f, 1f, BrushSettings(blend = 4f)),
    "Tilt" to built("Tilt pencil", Brush.PENCIL, 14f, 0.9f, BrushSettings(pressureOpacity = 0.3f, texture = 1f, textureStrength = 0.6f, tiltSize = 1f, tiltOpacity = 0.5f)),
    "Tilt" to built("Tilt chalk", Brush.CHALK, 20f, 0.9f, BrushSettings(tiltSize = 0.8f, tiltOpacity = 0.3f)),
)

@Composable
fun BrushLibraryDialog(
    mine: List<Preset>, change: (List<Preset>) -> Unit, use: (Preset) -> Unit,
    saveCurrent: () -> Unit, importQr: () -> Unit, close: () -> Unit,
) {
    var query by remember { mutableStateOf("") }
    var category by remember { mutableStateOf("All") }
    var renaming by remember { mutableStateOf<Preset?>(null) }
    val categories = listOf("All", "Basic", "Textured", "Blend", "Tilt", "Mine")
    val items = BUILT_IN.map { LibraryItem(it.second, it.first, false) } + mine.map { LibraryItem(it, "Mine", true) }
    val q = query.trim().lowercase()
    val shown = items.filter { item ->
        val s = item.preset.settings
        val words = listOf(item.preset.name, item.preset.base.label, item.category,
            BRUSH_TEXTURES.getOrElse(s.texture.toInt()) { "" }, BRUSH_BLENDS.getOrNull(s.blend.toInt())?.first ?: "").joinToString(" ").lowercase()
        (category == "All" || item.category == category) && (q.isEmpty() || words.contains(q))
    }
    renaming?.let { target ->
        var text by remember(target) { mutableStateOf(target.name) }
        AlertDialog(onDismissRequest = { renaming = null }, title = { Text("Rename brush") },
            text = { OutlinedTextField(text, { text = it }, singleLine = true) },
            confirmButton = {
                TextButton({
                    if (text.isNotBlank()) change(mine.map { if (it === target) it.copy(name = text.trim()) else it })
                    renaming = null
                }) { Text("OK") }
            },
            dismissButton = { TextButton({ renaming = null }) { Text("Cancel") } })
    }
    Dialog(close, DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxWidth().padding(12.dp), MaterialTheme.shapes.large) {
            Column(Modifier.padding(12.dp)) {
                Text("Brush library", style = MaterialTheme.typography.titleMedium)
                OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth().padding(top = 6.dp), singleLine = true,
                    label = { Text("Search brushes, textures, blends") })
                Row(Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 4.dp)) {
                    categories.forEach { c -> FilterChip(category == c, { category = c }, { Text(c) }, Modifier.padding(end = 4.dp)) }
                }
                Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
                    shown.forEach { item ->
                        Row(Modifier.fillMaxWidth().clickable { use(item.preset); close() }.padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            StrokePreview(item.preset.base, item.preset.settings, minOf(item.preset.size, 24f), item.preset.alpha,
                                Color.Black, Modifier.width(120.dp).height(42.dp))
                            Column(Modifier.weight(1f).padding(start = 10.dp)) {
                                Text(item.preset.name, maxLines = 1)
                                Text(item.category + " · " + item.preset.base.label, style = MaterialTheme.typography.labelSmall)
                            }
                            if (item.mine) {
                                IconButton({ renaming = item.preset }) { Icon(Icons.Filled.Edit, "Rename") }
                                IconButton({ change(mine.filter { it !== item.preset }) }) { Icon(Icons.Filled.Delete, "Delete") }
                            }
                        }
                    }
                    if (shown.isEmpty()) Text("No brushes match that search.", Modifier.padding(8.dp))
                }
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), Arrangement.SpaceBetween) {
                    TextButton({ saveCurrent() }) { Text("Save current brush") }
                    TextButton({ importQr(); close() }) { Text("Import ibisPaint QR") }
                    TextButton(close) { Text("Close") }
                }
            }
        }
    }
}
