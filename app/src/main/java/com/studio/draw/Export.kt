package com.studio.draw

import android.graphics.*
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.math.*

private class Cut(val image: Bitmap, val dx: Int, val dy: Int)

private fun cut(source: Bitmap, scale: Float, trim: Boolean): Cut {
    val size = (source.width * scale).toInt()
    val b = if (size == source.width) source else Bitmap.createScaledBitmap(source, size, size, true)
    if (!trim) return Cut(b, 0, 0)
    val px = IntArray(size * size)
    b.getPixels(px, 0, size, 0, 0, size, size)
    var l = size; var t = size; var r = -1; var u = -1
    for (i in px.indices) if (px[i] ushr 24 != 0) {
        l = min(l, i % size); r = max(r, i % size); t = min(t, i / size); u = max(u, i / size)
    }
    return if (r < 0) Cut(Bitmap.createBitmap(b, 0, 0, 1, 1), 0, 0)
    else Cut(Bitmap.createBitmap(b, l, t, r - l + 1, u - t + 1), l, t)
}

// "idle:1-4, singLEFT:5-8" becomes (frame name, frame index) pairs.
private fun names(text: String, frames: Int): List<Pair<String, Int>> = text.split(",").flatMap { part ->
    val m = requireNotNull(Regex("\\s*([A-Za-z0-9 _-]+?)\\s*(?::\\s*(\\d+)\\s*-\\s*(\\d+))?\\s*").matchEntire(part)) { "Check the animation names" }
    val (name, a, b) = m.destructured
    val range = if (a.isEmpty()) 1..frames else a.toInt()..b.toInt()
    require(range.first >= 1 && range.last <= frames && !range.isEmpty()) { "Frame range is outside 1-$frames" }
    range.mapIndexed { n, f -> name + "%04d".format(n) to f - 1 }
}

private fun writeAtlas(out: OutputStream, draw: DrawView, file: String, text: String, columns: Int,
                       pad: Int, scale: Float, trim: Boolean, pngs: Boolean): String {
    val list = names(text, draw.frames)
    val unique = mutableListOf<Cut>()
    val byFrame = list.map { it.second }.distinct().associateWith { f ->
        val c = cut(draw.render(f), scale, trim)
        unique.indexOfFirst { it.dx == c.dx && it.dy == c.dy && it.image.sameAs(c.image) }
            .takeIf { it >= 0 } ?: unique.size.also { unique.add(c) }
    }
    val cellW = unique.maxOf { it.image.width } + pad
    val cellH = unique.maxOf { it.image.height } + pad
    val cols = (if (columns > 0) columns else ceil(sqrt(unique.size.toFloat())).toInt()).coerceAtMost(unique.size)
    val width = cols * cellW + pad
    val height = (unique.size + cols - 1) / cols * cellH + pad
    require(width <= 8192 && height <= 8192 && width.toLong() * height <= 36_000_000) {
        "Sheet would be $width x $height. Lower the scale or change columns."
    }
    val sheet = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(sheet)
    fun x(i: Int) = pad + i % cols * cellW
    fun y(i: Int) = pad + i / cols * cellH
    unique.forEachIndexed { i, c -> canvas.drawBitmap(c.image, x(i).toFloat(), y(i).toFloat(), null) }
    val full = (1024 * scale).toInt()
    val xml = StringBuilder("<?xml version=\"1.0\" encoding=\"utf-8\"?>\n<TextureAtlas imagePath=\"$file.png\">\n")
    list.forEach { (name, f) ->
        val i = byFrame.getValue(f)
        val c = unique[i]
        xml.append("  <SubTexture name=\"$name\" x=\"${x(i)}\" y=\"${y(i)}\" width=\"${c.image.width}\" height=\"${c.image.height}\"" +
            " frameX=\"${-c.dx}\" frameY=\"${-c.dy}\" frameWidth=\"$full\" frameHeight=\"$full\"/>\n")
    }
    xml.append("</TextureAtlas>\n")
    ZipOutputStream(out).use { zip ->
        fun entry(name: String, write: () -> Unit) { zip.putNextEntry(ZipEntry(name)); write(); zip.closeEntry() }
        entry("$file.png") { sheet.compress(Bitmap.CompressFormat.PNG, 100, zip) }
        entry("$file.xml") { zip.write(xml.toString().toByteArray()) }
        if (pngs) list.forEach { (name, f) ->
            entry("frames/$name.png") { draw.render(f).compress(Bitmap.CompressFormat.PNG, 100, zip) }
        }
    }
    return "Exported $width x $height sheet, ${list.size} frames"
}

@Composable
fun ExportDialog(draw: DrawView, png: () -> Unit, close: () -> Unit) {
    val context = LocalContext.current
    var file by remember { mutableStateOf("character") }
    var anims by remember { mutableStateOf("idle") }
    var columns by remember { mutableStateOf("0") }
    var padding by remember { mutableStateOf("2") }
    var scale by remember { mutableFloatStateOf(0.5f) }
    var trim by remember { mutableStateOf(true) }
    var pngs by remember { mutableStateOf(false) }
    val safe = file.filter { it.isLetterOrDigit() || it == '-' || it == '_' }.ifEmpty { "sprite" }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri != null) {
            val message = try {
                context.contentResolver.openOutputStream(uri)!!.use {
                    writeAtlas(it, draw, safe, anims, columns.toIntOrNull() ?: 0,
                        (padding.toIntOrNull() ?: 0).coerceIn(0, 64), scale, trim, pngs)
                }
            } catch (e: Exception) { "Export failed: ${e.message}" }
              catch (e: OutOfMemoryError) { "Not enough memory. Lower the scale." }
            Toast.makeText(context, message, Toast.LENGTH_LONG).show()
        }
    }
    AlertDialog(onDismissRequest = close, title = { Text("Export") },
        confirmButton = { TextButton({ save.launch("$safe.zip") }) { Text("Sprite sheet + XML") } },
        dismissButton = { TextButton(png) { Text("This frame as PNG") } },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(file, { file = it }, label = { Text("File name") })
                OutlinedTextField(anims, { anims = it }, label = { Text("Animations, e.g. idle:1-4, singUP:5-8") })
                OutlinedTextField(columns, { columns = it }, label = { Text("Columns (0 = auto, 1 = vertical)") })
                OutlinedTextField(padding, { padding = it }, label = { Text("Padding in pixels") })
                val percent = "Scale ${(scale * 100).toInt()}%"
                TextButton({ scale = if (scale == 1f) 0.25f else scale * 2 }) { Text(percent) }
                Row { Checkbox(trim, { trim = it }); Text("Trim transparent edges") }
                Row { Checkbox(pngs, { pngs = it }); Text("Include each frame as PNG") }
            }
        })
}
