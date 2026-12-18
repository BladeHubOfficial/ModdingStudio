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
import kotlin.math.min

// Turns outside files into a new project: images, sprite sheets (with Sparrow XML), GIFs, videos and ZIPs.
object Importer {
    private const val SIZE = 1024
    private const val LIMIT = 80

    private class Sink(val dir: File) {
        val ids = mutableListOf<String>()
        var thumb: Bitmap? = null
        fun add(b: Bitmap) {
            if (ids.size >= LIMIT) return
            val id = "f${ids.size}"
            File(dir, "$id.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
            if (ids.isEmpty()) thumb = Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888).also {
                Canvas(it).apply { drawColor(Color.WHITE); drawBitmap(Bitmap.createScaledBitmap(b, 256, 256, true), 0f, 0f, null) }
            }
            ids.add(id)
            b.recycle()
        }
    }

    private fun framed(w: Int, h: Int, draw: (Canvas, Paint) -> Unit): Bitmap {
        val s = min(SIZE.toFloat() / w, SIZE.toFloat() / h).coerceAtMost(4f)
        val out = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.translate((SIZE - w * s) / 2f, (SIZE - h * s) / 2f)
        canvas.scale(s, s)
        draw(canvas, Paint().apply { isFilterBitmap = s < 1f })
        return out
    }

    fun run(context: Context, files: File, uris: List<Uri>, name: String, cols: Int, rows: Int): Int {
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
                if (cr.getType(u).orEmpty().startsWith("video/") || n.endsWith(".mp4")) { video(context, u, sink); continue }
                val bytes = cr.openInputStream(u)!!.use { it.readBytes() }
                when {
                    n.endsWith(".zip") -> ZipInputStream(ByteArrayInputStream(bytes)).use { z ->
                        var e = z.nextEntry
                        while (e != null) {
                            val en = e.name.lowercase()
                            if (!e.isDirectory && !en.startsWith("frames/")) {
                                val data = z.readBytes()
                                if (en.endsWith(".xml")) xml = String(data)
                                else if (en.endsWith(".png") || en.endsWith(".jpg") || en.endsWith(".webp")) images.add(en to data)
                            }
                            e = z.nextEntry
                        }
                    }
                    n.endsWith(".xml") -> xml = String(bytes)
                    n.endsWith(".gif") -> gif(bytes, sink)
                    else -> images.add(n to bytes)
                }
            }
            val sheetXml = xml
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
            File(doc, "anim.json").writeText(JSONObject().put("frames", sink.ids.size).put("fps", 12)
                .put("layers", JSONArray().put(layer)).toString())
            sink.thumb?.let { t -> File(project, "thumb.png").outputStream().use { t.compress(Bitmap.CompressFormat.PNG, 100, it) } }
            return sink.ids.size
        } catch (e: Throwable) {
            project.deleteRecursively()
            throw e
        }
    }

    private fun sheet(xml: String, png: ByteArray, sink: Sink) {
        val image = BitmapFactory.decodeByteArray(png, 0, png.size) ?: error("Couldn't read the sprite sheet image")
        class Sub(val x: Int, val y: Int, val w: Int, val h: Int, val fx: Int, val fy: Int, val fw: Int, val fh: Int)
        val subs = mutableListOf<Sub>()
        val parser = Xml.newPullParser().apply { setInput(StringReader(xml)) }
        while (parser.next() != XmlPullParser.END_DOCUMENT) {
            if (parser.eventType == XmlPullParser.START_TAG && parser.name == "SubTexture") {
                fun n(k: String) = parser.getAttributeValue(null, k)?.toDoubleOrNull()?.toInt() ?: 0
                val w = n("width")
                val h = n("height")
                subs.add(Sub(n("x"), n("y"), w, h, n("frameX"), n("frameY"),
                    n("frameWidth").takeIf { it > 0 } ?: w, n("frameHeight").takeIf { it > 0 } ?: h))
            }
        }
        require(subs.isNotEmpty()) { "That XML has no SubTexture entries" }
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

    @Suppress("DEPRECATION")
    private fun gif(bytes: ByteArray, sink: Sink) {
        val movie = Movie.decodeByteArray(bytes, 0, bytes.size) ?: error("Couldn't read that GIF")
        val total = movie.duration()
        val count = if (total <= 0) 1 else (total * 12 / 1000).coerceIn(1, LIMIT)
        for (i in 0 until count) {
            movie.setTime(if (total <= 0) 0 else (i * total.toLong() / count).toInt())
            val frame = Bitmap.createBitmap(movie.width(), movie.height(), Bitmap.Config.ARGB_8888)
            movie.draw(Canvas(frame), 0f, 0f)
            sink.add(framed(frame.width, frame.height) { c, p -> c.drawBitmap(frame, 0f, 0f, p) })
        }
    }

    private fun video(context: Context, uri: Uri, sink: Sink) {
        val r = MediaMetadataRetriever()
        try {
            r.setDataSource(context, uri)
            val ms = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLong() ?: 0L
            val count = (ms * 12 / 1000).toInt().coerceIn(1, LIMIT)
            for (i in 0 until count) {
                r.getFrameAtTime(i * ms * 1000 / count, MediaMetadataRetriever.OPTION_CLOSEST)?.let { frame ->
                    sink.add(framed(frame.width, frame.height) { c, p -> c.drawBitmap(frame, 0f, 0f, p) })
                }
            }
        } finally { r.release() }
    }
}
