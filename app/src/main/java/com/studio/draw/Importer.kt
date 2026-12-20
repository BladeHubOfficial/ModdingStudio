package com.studio.draw

import android.content.Context
import android.graphics.*
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Xml
import org.json.JSONArray
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import java.io.ByteArrayInputStream
import java.io.File
import java.io.StringReader
import java.util.zip.ZipInputStream
import kotlin.math.max
import kotlin.math.min

// Turns outside files into a new project: images, sprite sheets (with Sparrow XML), GIFs, videos and ZIPs.
object Importer {
    private const val MAX = 2048

    private class Sink(val dir: File) {
        val ids = mutableListOf<String>()
        var thumb: Bitmap? = null
        var maxW = 1
        var maxH = 1
        fun add(src: Bitmap) {
            val k = min(1f, MAX / max(src.width, src.height).toFloat())
            val b = if (k < 1f) Bitmap.createScaledBitmap(src, (src.width * k).toInt().coerceAtLeast(1), (src.height * k).toInt().coerceAtLeast(1), true) else src
            val id = "f${ids.size}"
            File(dir, "$id.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
            maxW = max(maxW, b.width)
            maxH = max(maxH, b.height)
            if (ids.isEmpty()) thumb = Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888).also { t ->
                val s = 256f / max(b.width, b.height)
                Canvas(t).apply {
                    drawColor(Color.WHITE)
                    translate((256 - b.width * s) / 2f, (256 - b.height * s) / 2f)
                    scale(s, s)
                    drawBitmap(b, 0f, 0f, Paint(Paint.FILTER_BITMAP_FLAG))
                }
            }
            ids.add(id)
            if (b !== src) b.recycle()
            src.recycle()
        }
    }

    // Frames keep their own pixels: no scaling, so imported art stays sharp.
    private fun framed(w: Int, h: Int, draw: (Canvas, Paint) -> Unit): Bitmap {
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        draw(Canvas(out), Paint())
        return out
    }

    class Result(val kept: Int, val message: String)

    fun run(context: Context, files: File, uris: List<Uri>, name: String, cols: Int, rows: Int): Result {
        val fps = context.getSharedPreferences("ui", Context.MODE_PRIVATE).getInt("fps", 12)
        val project = Projects.create(files, name.ifBlank { "Imported" })
        val doc = File(project, "doc").apply { mkdirs() }
        val sink = Sink(doc)
        try {
            val cr = context.contentResolver
            var xml: String? = null
            val images = mutableListOf<Pair<String, ByteArray>>()
            fun label(u: Uri) = cr.query(u, null, null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(c.getColumnIndexOrThrow(OpenableColumns.DISPLAY_NAME)) else null
            } ?: u.lastPathSegment ?: "file"
            for (u in uris) {
                val n = label(u).lowercase()
                if (cr.getType(u).orEmpty().startsWith("video/") || n.endsWith(".mp4") || n.endsWith(".mov")) { video(context, u, sink, fps); continue }
                val bytes = cr.openInputStream(u)!!.use { it.readBytes() }
                when {
                    n.endsWith(".zip") -> ZipInputStream(ByteArrayInputStream(bytes)).use { z ->
                        var e = z.nextEntry
                        while (e != null) {
                            val en = e.name.lowercase()
                            if (!e.isDirectory && !en.startsWith("frames/")) {
                                val data = z.readBytes()
                                if (en.endsWith(".xml")) xml = text(data)
                                else if (en.endsWith(".png") || en.endsWith(".jpg") || en.endsWith(".webp")) images.add(en to data)
                            }
                            e = z.nextEntry
                        }
                    }
                    n.endsWith(".xml") -> xml = text(bytes)
                    n.endsWith(".gif") -> gif(bytes, sink, fps)
                    else -> images.add(n to bytes)
                }
            }
            val sheetXml = xml
            require(!(sheetXml != null && images.isEmpty())) { "Select the sprite sheet image together with its XML" }
            if (sheetXml != null && images.isNotEmpty()) sheet(sheetXml, images.first().second, sink)
            else if (images.size == 1) slice(images[0].second, cols.coerceAtLeast(1), rows.coerceAtLeast(1), sink)
            else images.sortedBy { it.first }.forEach { (_, b) ->
                BitmapFactory.decodeByteArray(b, 0, b.size)?.let { bmp ->
                    sink.add(framed(bmp.width, bmp.height) { c, p -> c.drawBitmap(bmp, 0f, 0f, p) })
                }
            }
            require(sink.ids.isNotEmpty()) { "Nothing could be imported from those files" }
            val layer = JSONObject().put("name", "Layer 1").put("visible", true).put("locked", false).put("opacity", 1.0)
                .put("mode", "SRC_OVER").put("alphaLock", false).put("clip", false).put("cels", JSONArray(sink.ids))
            File(doc, "anim.json").writeText(JSONObject().put("frames", sink.ids.size).put("fps", fps).put("width", sink.maxW).put("height", sink.maxH).put("size", max(sink.maxW, sink.maxH))
                .put("layers", JSONArray().put(layer)).toString())
            sink.thumb?.let { t -> File(project, "thumb.png").outputStream().use { t.compress(Bitmap.CompressFormat.PNG, 100, it) } }
            File(project, "size.txt").writeText("${sink.maxW} ${sink.maxH}")
            return Result(sink.ids.size, "Imported ${sink.ids.size} frames")
        } catch (e: Throwable) {
            project.deleteRecursively()
            throw e
        }
    }

    private fun text(b: ByteArray): String = when {
        b.size >= 3 && b[0] == 0xEF.toByte() && b[1] == 0xBB.toByte() && b[2] == 0xBF.toByte() -> String(b, 3, b.size - 3, Charsets.UTF_8)
        b.size >= 2 && b[0] == 0xFF.toByte() && b[1] == 0xFE.toByte() -> String(b, 2, b.size - 2, Charsets.UTF_16LE)
        b.size >= 2 && b[0] == 0xFE.toByte() && b[1] == 0xFF.toByte() -> String(b, 2, b.size - 2, Charsets.UTF_16BE)
        else -> String(b, Charsets.UTF_8)
    }

    // Reads Sparrow/Starling SubTexture lines and TexturePacker-style sprite lines without a strict XML parser.
    private fun sheet(xml: String, png: ByteArray, sink: Sink) {
        val image = BitmapFactory.decodeByteArray(png, 0, png.size) ?: error("Couldn't read the sprite sheet image")
        class Sub(val x: Int, val y: Int, val w: Int, val h: Int, val fx: Int, val fy: Int, val fw: Int, val fh: Int)
        val subs = mutableListOf<Sub>()
        val attr = Regex("([A-Za-z_][A-Za-z0-9_]*)\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)')")
        Regex("<(?:SubTexture|sprite)\\b[^>]*>").findAll(xml).forEach { tag ->
            val a = attr.findAll(tag.value).associate { m -> m.groupValues[1] to m.groupValues[2].ifEmpty { m.groupValues[3] } }
            fun n(vararg keys: String): Int? = keys.firstNotNullOfOrNull { a[it]?.toDoubleOrNull()?.toInt() }
            val w = n("width", "w") ?: return@forEach
            val h = n("height", "h") ?: return@forEach
            val x = n("x") ?: return@forEach
            val y = n("y") ?: return@forEach
            subs.add(Sub(x, y, w, h, n("frameX") ?: -(n("oX", "offsetX") ?: 0), n("frameY") ?: -(n("oY", "offsetY") ?: 0),
                n("frameWidth", "oW", "originalWidth")?.takeIf { it > 0 } ?: w,
                n("frameHeight", "oH", "originalHeight")?.takeIf { it > 0 } ?: h))
        }
        require(subs.isNotEmpty()) { "Couldn't find frame entries in that XML. It should list SubTexture lines." }
        val gw = subs.maxOf { it.fw }
        val gh = subs.maxOf { it.fh }
        subs.forEach { s ->
            if (s.w <= 0 || s.h <= 0 || s.x < 0 || s.y < 0 || s.x + s.w > image.width || s.y + s.h > image.height) return@forEach
            val part = Bitmap.createBitmap(image, s.x, s.y, s.w, s.h)
            sink.add(framed(gw, gh) { c, p -> c.drawBitmap(part, (-s.fx).toFloat(), (-s.fy).toFloat(), p) })
        }
    }

    private fun slice(png: ByteArray, cols: Int, rows: Int, sink: Sink) {
        val image = BitmapFactory.decodeByteArray(png, 0, png.size) ?: error("Couldn't read that image")
        val cw = image.width / cols
        val ch = image.height / rows
        require(cw > 0 && ch > 0) { "Too many columns or rows for this image" }
        for (r in 0 until rows) for (c in 0 until cols) {
            val part = Bitmap.createBitmap(image, c * cw, r * ch, cw, ch)
            sink.add(framed(cw, ch) { canvas, p -> canvas.drawBitmap(part, 0f, 0f, p) })
        }
    }

    // GIF and video frames are sampled at the project speed, so the whole clip is imported.
    private fun plan(durationMs: Long, fps: Int): Int =
        if (durationMs <= 0) 1 else (durationMs * fps / 1000).toInt().coerceAtLeast(1)

    @Suppress("DEPRECATION")
    private fun gif(bytes: ByteArray, sink: Sink, fps: Int) {
        val movie = Movie.decodeByteArray(bytes, 0, bytes.size) ?: error("Couldn't read that GIF")
        val total = movie.duration()
        val count = plan(total.toLong(), fps)
        for (i in 0 until count) {
            movie.setTime(if (total <= 0) 0 else (i * total.toLong() / count).toInt())
            val frame = Bitmap.createBitmap(movie.width(), movie.height(), Bitmap.Config.ARGB_8888)
            movie.draw(Canvas(frame), 0f, 0f)
            sink.add(framed(frame.width, frame.height) { c, p -> c.drawBitmap(frame, 0f, 0f, p) })
            frame.recycle()
        }
    }

    private fun video(context: Context, uri: Uri, sink: Sink, fps: Int) {
        val r = MediaMetadataRetriever()
        try {
            r.setDataSource(context, uri)
            val ms = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLong() ?: 0L
            val count = plan(ms, fps)
            for (i in 0 until count) {
                r.getFrameAtTime(i * ms * 1000 / count, MediaMetadataRetriever.OPTION_CLOSEST)?.let { frame ->
                    sink.add(framed(frame.width, frame.height) { c, p -> c.drawBitmap(frame, 0f, 0f, p) })
                    frame.recycle()
                }
            }
        } finally { r.release() }
    }
}
