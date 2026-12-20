package com.studio.draw

import android.graphics.*
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.ui.Alignment
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color as UiColor
import androidx.compose.ui.platform.LocalContext
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.math.*

private class Cut(val image: Bitmap, val dx: Int, val dy: Int)

private fun cut(source: Bitmap, scale: Float, trim: Boolean): Cut {
    val w = (source.width * scale).toInt().coerceAtLeast(1)
    val h = (source.height * scale).toInt().coerceAtLeast(1)
    val b = if (w == source.width && h == source.height) source else Bitmap.createScaledBitmap(source, w, h, true)
    if (!trim) return Cut(b, 0, 0)
    val px = IntArray(w * h)
    b.getPixels(px, 0, w, 0, 0, w, h)
    var l = w; var t = h; var r = -1; var u = -1
    for (i in px.indices) if (px[i] ushr 24 != 0) {
        l = min(l, i % w); r = max(r, i % w); t = min(t, i / w); u = max(u, i / w)
    }
    return if (r < 0) Cut(Bitmap.createBitmap(b, 0, 0, 1, 1), 0, 0)
    else Cut(Bitmap.createBitmap(b, l, t, r - l + 1, u - t + 1), l, t)
}

private class Frame(val anim: String, val name: String, val source: Int)

// "idle:1-4, singLEFT:5-8" becomes one Frame per listed frame.
private fun names(text: String, frames: Int): List<Frame> = text.split(",").flatMap { part ->
    val m = requireNotNull(Regex("\\s*([A-Za-z0-9 _-]+?)\\s*(?::\\s*(\\d+)\\s*-\\s*(\\d+))?\\s*").matchEntire(part)) { "Check the animation names" }
    val (name, a, b) = m.destructured
    val range = if (a.isEmpty()) 1..frames else a.toInt()..b.toInt()
    require(range.first >= 1 && range.last <= frames && !range.isEmpty()) { "Frame range is outside 1-$frames" }
    range.mapIndexed { n, f -> Frame(name, name + "%04d".format(n), f - 1) }
}

private class Atlas(val sheet: Bitmap, val xml: String, val cells: List<Rect>, val frames: List<Frame>)

private fun layout(draw: DrawView, cuts: List<Cut>, file: String, text: String, columns: Int,
                   pad: Int, scale: Float, format: Int, template: List<String>): Atlas {
    val list = names(text, draw.frames)
    val unique = mutableListOf<Cut>()
    val slot = list.map { it.source }.distinct().associateWith { f ->
        val c = cuts[f]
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
    val cells = unique.mapIndexed { i, c ->
        canvas.drawBitmap(c.image, x(i).toFloat(), y(i).toFloat(), null)
        Rect(x(i), y(i), x(i) + c.image.width, y(i) + c.image.height)
    }
    val fullW = (draw.cw * scale).toInt()
    val fullH = (draw.ch * scale).toInt()
    val xml = StringBuilder("<?xml version=\"1.0\" encoding=\"utf-8\"?>\n")
    if (format == 0) {
        xml.append("<TextureAtlas imagePath=\"$file.png\">\n")
        list.forEach { f ->
            val i = slot.getValue(f.source)
            val c = unique[i]
            xml.append("  <SubTexture name=\"${f.name}\" x=\"${x(i)}\" y=\"${y(i)}\" width=\"${c.image.width}\" height=\"${c.image.height}\"" +
                " frameX=\"${-c.dx}\" frameY=\"${-c.dy}\" frameWidth=\"$fullW\" frameHeight=\"$fullH\"/>\n")
        }
        xml.append("</TextureAtlas>\n")
    } else if (format == 1) {
        xml.append("<atlas image=\"$file.png\" width=\"$width\" height=\"$height\" fps=\"${draw.fps}\">\n")
        list.forEachIndexed { n, f ->
            val i = slot.getValue(f.source)
            val c = unique[i]
            xml.append("  <sprite name=\"${f.name}\" index=\"$n\" x=\"${x(i)}\" y=\"${y(i)}\" w=\"${c.image.width}\" h=\"${c.image.height}\"" +
                " offsetX=\"${c.dx}\" offsetY=\"${c.dy}\" originalWidth=\"$fullW\" originalHeight=\"$fullH\" duration=\"${1000 / draw.fps}\"/>\n")
        }
        list.map { it.anim }.distinct().forEach { anim ->
            xml.append("  <animation name=\"$anim\" fps=\"${draw.fps}\">\n")
            list.filter { it.anim == anim }.forEach { xml.append("    <frame ref=\"${it.name}\"/>\n") }
            xml.append("  </animation>\n")
        }
        xml.append("</atlas>\n")
    }
    else {
        fun fill(t: String) = t.replace("{image}", "$file.png").replace("{sheetW}", "$width").replace("{sheetH}", "$height")
            .replace("{fps}", "${draw.fps}")
        xml.setLength(0)
        xml.append(fill(template[0])).append('\n')
        list.forEachIndexed { n, f ->
            val i = slot.getValue(f.source)
            val c = unique[i]
            xml.append(fill(template[1]).replace("{name}", f.name).replace("{anim}", f.anim).replace("{index}", "$n")
                .replace("{x}", "${x(i)}").replace("{y}", "${y(i)}").replace("{w}", "${c.image.width}").replace("{h}", "${c.image.height}")
                .replace("{offsetX}", "${c.dx}").replace("{offsetY}", "${c.dy}").replace("{frameX}", "${-c.dx}").replace("{frameY}", "${-c.dy}")
                .replace("{frameW}", "$fullW").replace("{frameH}", "$fullH").replace("{duration}", "${1000 / draw.fps}")).append('\n')
        }
        xml.append(fill(template[2])).append('\n')
    }
    return Atlas(sheet, xml.toString(), cells, list)
}

private fun writeAtlas(out: OutputStream, draw: DrawView, atlas: Atlas, file: String, pngs: Boolean): String {
    ZipOutputStream(out).use { zip ->
        fun entry(name: String, write: () -> Unit) { zip.putNextEntry(ZipEntry(name)); write(); zip.closeEntry() }
        entry("$file.png") { atlas.sheet.compress(Bitmap.CompressFormat.PNG, 100, zip) }
        entry("$file.xml") { zip.write(atlas.xml.toByteArray()) }
        if (pngs) atlas.frames.forEach { f ->
            entry("frames/${f.name}.png") { draw.render(f.source).compress(Bitmap.CompressFormat.PNG, 100, zip) }
        }
    }
    return "Exported ${atlas.sheet.width} x ${atlas.sheet.height} sheet, ${atlas.frames.size} frames"
}

private fun lzw(data: ByteArray, out: OutputStream) {
    out.write(8)
    val bytes = java.io.ByteArrayOutputStream()
    var acc = 0
    var bits = 0
    var size = 9
    var next = 258
    val dict = HashMap<Int, Int>()
    fun put(code: Int) {
        acc = acc or (code shl bits)
        bits += size
        while (bits >= 8) { bytes.write(acc and 255); acc = acc ushr 8; bits -= 8 }
        if (next > (1 shl size) - 1 && size < 12) size++
    }
    put(256)
    var prefix = data[0].toInt() and 255
    for (i in 1 until data.size) {
        val c = data[i].toInt() and 255
        val key = (prefix shl 8) or c
        val hit = dict[key]
        if (hit != null) { prefix = hit; continue }
        put(prefix)
        if (next < 4096) dict[key] = next++ else { put(256); dict.clear(); next = 258; size = 9 }
        prefix = c
    }
    put(prefix)
    put(257)
    if (bits > 0) bytes.write(acc and 255)
    val all = bytes.toByteArray()
    var p = 0
    while (p < all.size) { val n = min(255, all.size - p); out.write(n); out.write(all, p, n); p += n }
    out.write(0)
}

// Animated GIF with a fixed 216-color palette. Pixels under 50% opacity become transparent.
private fun writeGif(out: OutputStream, frames: List<Bitmap>, fps: Int) {
    val w = frames[0].width
    val h = frames[0].height
    fun short(v: Int) { out.write(v and 255); out.write(v shr 8 and 255) }
    out.write("GIF89a".toByteArray()); short(w); short(h); out.write(0xF7); out.write(0); out.write(0)
    for (i in 0 until 256) {
        if (i < 216) { out.write(i / 36 * 51); out.write(i / 6 % 6 * 51); out.write(i % 6 * 51) }
        else repeat(3) { out.write(i) }
    }
    out.write(byteArrayOf(0x21, 0xFF.toByte(), 0x0B)); out.write("NETSCAPE2.0".toByteArray()); out.write(byteArrayOf(3, 1, 0, 0, 0))
    frames.forEach { b ->
        val px = IntArray(w * h)
        b.getPixels(px, 0, w, 0, 0, w, h)
        val index = ByteArray(w * h) { i ->
            val c = px[i]
            if (c ushr 24 < 128) 255.toByte()
            else (((c shr 16 and 255) * 5 + 127) / 255 * 36 + ((c shr 8 and 255) * 5 + 127) / 255 * 6 + ((c and 255) * 5 + 127) / 255).toByte()
        }
        out.write(byteArrayOf(0x21, 0xF9.toByte(), 4, 0x09)); short(max(100 / fps, 2)); out.write(255); out.write(0)
        out.write(0x2C); short(0); short(0); short(w); short(h); out.write(0)
        lzw(index, out)
    }
    out.write(0x3B)
}

private fun writeMp4(file: java.io.File, frames: List<Bitmap>, fps: Int) {
    val w = frames[0].width
    val h = frames[0].height
    val format = MediaFormat.createVideoFormat("video/avc", w, h).apply {
        setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
        setInteger(MediaFormat.KEY_BIT_RATE, w * h * 6)
        setInteger(MediaFormat.KEY_FRAME_RATE, fps)
        setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
    }
    val codec = MediaCodec.createEncoderByType("video/avc")
    codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
    val surface = codec.createInputSurface()
    codec.start()
    val muxer = MediaMuxer(file.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
    val info = MediaCodec.BufferInfo()
    var track = -1
    var written = 0L
    fun drain(end: Boolean) {
        if (end) codec.signalEndOfInputStream()
        while (true) {
            val i = codec.dequeueOutputBuffer(info, 10_000)
            if (i == MediaCodec.INFO_TRY_AGAIN_LATER) { if (!end) return }
            else if (i == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) { track = muxer.addTrack(codec.outputFormat); muxer.start() }
            else if (i >= 0) {
                val data = codec.getOutputBuffer(i)!!
                if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) info.size = 0
                if (info.size > 0 && track >= 0) {
                    info.presentationTimeUs = written++ * 1_000_000L / fps
                    muxer.writeSampleData(track, data, info)
                }
                codec.releaseOutputBuffer(i, false)
                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
            }
        }
    }
    try {
        frames.forEach { b ->
            val canvas = surface.lockHardwareCanvas()
            canvas.drawColor(Color.WHITE)
            canvas.drawBitmap(b, 0f, 0f, null)
            surface.unlockCanvasAndPost(canvas)
            drain(false)
        }
        drain(true)
    } finally {
        codec.stop(); codec.release(); surface.release()
        if (track >= 0) muxer.stop()
        muxer.release()
    }
}

@Composable
fun ExportDialog(draw: DrawView, png: () -> Unit, jpg: () -> Unit, close: () -> Unit) {
    val context = LocalContext.current
    var file by remember { mutableStateOf("character") }
    var anims by remember { mutableStateOf("idle") }
    var pickingFrames by remember { mutableStateOf(false) }
    var pickStart by remember { mutableStateOf<Int?>(null) }
    var pickPrefix by remember { mutableStateOf("idle") }
    val hiddenLayers = remember { mutableStateMapOf<Layer, Boolean>().apply { draw.layers.forEach { put(it, false) } } }
    var columns by remember { mutableStateOf("0") }
    var padding by remember { mutableStateOf("2") }
    var scale by remember { mutableFloatStateOf(0.5f) }
    var trim by remember { mutableStateOf(true) }
    var pngs by remember { mutableStateOf(false) }
    var format by remember { mutableIntStateOf(0) }
    var tHead by remember { mutableStateOf("<?xml version=\"1.0\"?>\n<atlas image=\"{image}\" width=\"{sheetW}\" height=\"{sheetH}\">") }
    var tFrame by remember { mutableStateOf("  <sprite n=\"{name}\" x=\"{x}\" y=\"{y}\" w=\"{w}\" h=\"{h}\" pX=\"{offsetX}\" pY=\"{offsetY}\" oW=\"{frameW}\" oH=\"{frameH}\"/>") }
    var tFoot by remember { mutableStateOf("</atlas>") }
    val safe = file.filter { it.isLetterOrDigit() || it == '-' || it == '_' }.ifEmpty { "sprite" }
    val excluded = hiddenLayers.filterValues { it }.keys
    val cuts = remember(scale, trim, excluded) {
        try { (0 until draw.frames).map { cut(draw.renderExcluding(it, excluded), scale, trim) } } catch (e: OutOfMemoryError) { null }
    }
    val atlas = remember(cuts, anims, columns, padding, scale, format, safe, tHead, tFrame, tFoot) {
        runCatching { layout(draw, cuts ?: error("Not enough memory. Lower the scale."), safe, anims,
            columns.toIntOrNull() ?: 0, (padding.toIntOrNull() ?: 0).coerceIn(0, 64), scale, format, listOf(tHead, tFrame, tFoot)) }
    }
    val preview = remember(atlas) {
        atlas.getOrNull()?.let { a ->
            a.sheet.copy(Bitmap.Config.ARGB_8888, true).also { copy ->
                val line = Paint().apply { style = Paint.Style.STROKE; color = android.graphics.Color.RED; strokeWidth = 1f }
                a.cells.forEach { Canvas(copy).drawRect(it, line) }
            }.asImageBitmap()
        }
    }
    fun saveSheet() {
        val subfolder = "Spritesheets/$safe"
        val uri = ExportPaths.create(context, subfolder, "$safe.zip", "application/zip")
        val message = try {
            if (uri == null) "Export failed" else {
                context.contentResolver.openOutputStream(uri)!!.use { writeAtlas(it, draw, atlas.getOrThrow(), safe, pngs) }
                ExportPaths.finish(context, uri)
                "Saved to ${ExportPaths.label(subfolder)}"
            }
        } catch (e: Exception) { "Export failed: ${e.message}" }
          catch (e: OutOfMemoryError) { "Not enough memory. Lower the scale." }
        Toast.makeText(context, message, Toast.LENGTH_LONG).show()
    }
    fun animation(mp4: Boolean) {
        val subfolder = if (mp4) "Video" else "Images"
        val ext = if (mp4) "mp4" else "gif"
        val uri = ExportPaths.create(context, subfolder, "$safe.$ext", if (mp4) "video/mp4" else "image/gif")
        if (uri == null) { Toast.makeText(context, "Export failed", Toast.LENGTH_LONG).show(); return }
        val frames = (0 until draw.frames).map { f ->
            val b = draw.render(f)
            val tw = ((b.width * scale).toInt() / 2 * 2).coerceAtLeast(2)
            val th = ((b.height * scale).toInt() / 2 * 2).coerceAtLeast(2)
            if (tw == b.width && th == b.height) b else Bitmap.createScaledBitmap(b, tw, th, true)
        }
        val fps = draw.fps
        val handler = android.os.Handler(android.os.Looper.getMainLooper())
        Toast.makeText(context, "Exporting…", Toast.LENGTH_SHORT).show()
        Thread {
            val message = try {
                if (mp4) {
                    val temp = java.io.File(context.cacheDir, "export.mp4")
                    writeMp4(temp, frames, fps)
                    context.contentResolver.openOutputStream(uri)!!.use { o -> temp.inputStream().use { it.copyTo(o) } }
                    temp.delete()
                } else context.contentResolver.openOutputStream(uri)!!.buffered().use { writeGif(it, frames, fps) }
                ExportPaths.finish(context, uri)
                "Saved to ${ExportPaths.label(subfolder)}"
            } catch (e: Exception) { "Export failed: ${e.message}" }
            handler.post { Toast.makeText(context, message, Toast.LENGTH_LONG).show() }
        }.start()
    }
    AlertDialog(onDismissRequest = close, title = { Text("Export") },
        confirmButton = { TextButton({ saveSheet() }, enabled = atlas.isSuccess) { Text("Sprite sheet + XML") } },
        dismissButton = {
            Row {
                TextButton(png) { Text("PNG") }
                TextButton(jpg) { Text("JPG") }
            }
        },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                val ready = atlas.getOrNull()
                if (preview != null && ready != null) {
                    Image(preview, "Sprite sheet preview", Modifier.fillMaxWidth().height(180.dp).background(UiColor.LightGray),
                        contentScale = ContentScale.Fit)
                    Text("${ready.sheet.width} x ${ready.sheet.height} px, ${ready.cells.size} drawings, ${ready.frames.size} frames")
                } else Text(atlas.exceptionOrNull()?.message ?: "No preview")
                Row {
                    FilterChip(format == 0, { format = 0 }, { Text("Sparrow / Starling XML") }, Modifier.padding(end = 4.dp))
                    FilterChip(format == 1, { format = 1 }, { Text("Generic XML") }, Modifier.padding(end = 4.dp))
                    FilterChip(format == 2, { format = 2 }, { Text("Custom") })
                }
                if (format == 2) {
                    Text("Placeholders: {image} {sheetW} {sheetH} {fps}, and per frame {name} {anim} {index} {x} {y} {w} {h} {offsetX} {offsetY} {frameX} {frameY} {frameW} {frameH} {duration}")
                    OutlinedTextField(tHead, { tHead = it }, label = { Text("Start of file") })
                    OutlinedTextField(tFrame, { tFrame = it }, label = { Text("One line per frame") })
                    OutlinedTextField(tFoot, { tFoot = it }, label = { Text("End of file") })
                }
                OutlinedTextField(file, { file = it }, label = { Text("File name") })
                OutlinedTextField(anims, { anims = it }, label = { Text("Animations (name:start-end, comma separated)") })
                TextButton({ pickingFrames = true; pickStart = null }) { Text("Pick frames and name an animation") }
                if (hiddenLayers.size > 1) {
                    Text("Layers to include in this export")
                    hiddenLayers.keys.toList().forEach { l ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(hiddenLayers[l] != true, { hiddenLayers[l] = !it })
                            Text(l.name)
                        }
                    }
                }
                OutlinedTextField(columns, { columns = it }, label = { Text("Columns (0 = auto, 1 = vertical)") })
                OutlinedTextField(padding, { padding = it }, label = { Text("Padding in pixels") })
                val percent = "Scale ${(scale * 100).toInt()}%"
                TextButton({ scale = if (scale == 1f) 0.25f else scale * 2 }) { Text(percent) }
                Row { Checkbox(trim, { trim = it }); Text("Trim transparent edges") }
                Row { Checkbox(pngs, { pngs = it }); Text("Include each frame as PNG") }
                Row {
                    TextButton({ animation(false) }) { Text("Animated GIF") }
                    TextButton({ animation(true) }) { Text("MP4 video") }
                }
            }
        })
    if (pickingFrames) AlertDialog(onDismissRequest = { pickingFrames = false }, title = { Text("Pick frames") },
        text = {
            Column {
                Text(if (pickStart == null) "Tap the first frame" else "Tap the last frame")
                OutlinedTextField(pickPrefix, { pickPrefix = it }, label = { Text("Animation name") })
                Row(Modifier.horizontalScroll(rememberScrollState())) {
                    repeat(draw.frames) { f ->
                        val thumb = remember(f) { draw.thumbnail(f).asImageBitmap() }
                        val from = pickStart
                        val on = from != null && f == from
                        Image(thumb, "Frame ${f + 1}", Modifier.padding(2.dp).size(44.dp)
                            .border(if (on) 3.dp else 1.dp, if (on) UiColor.Red else UiColor.Gray)
                            .clickable {
                                if (from == null) pickStart = f else {
                                    val a = minOf(from, f) + 1
                                    val b = maxOf(from, f) + 1
                                    val entry = "$pickPrefix:$a-$b"
                                    anims = if (anims.isBlank()) entry else "$anims, $entry"
                                    pickingFrames = false
                                }
                            })
                    }
                }
            }
        },
        confirmButton = { TextButton({ pickingFrames = false }) { Text("Cancel") } })
}
