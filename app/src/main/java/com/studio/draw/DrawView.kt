package com.studio.draw

import android.content.Context
import android.graphics.*
import android.view.MotionEvent
import android.view.View
import android.media.MediaPlayer
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject
import kotlin.random.Random
import java.io.File
import java.util.Collections
import java.util.UUID
import java.util.WeakHashMap
import java.util.concurrent.Executors
import java.io.FileOutputStream
import kotlin.math.*

private const val UNDO_LIMIT = 160L * 1024 * 1024

enum class Tool { BRUSH, ERASER, FILL, PICK, LINE, RECT, OVAL, BOX, LASSO, GRADIENT, WAND, POLY, CURVE }
enum class Brush(val label: String) { PEN("Pen"), DIP("Dip pen"), PENCIL("Pencil"), MARKER("Marker"), FELT("Felt-tip pen"), CRAYON("Crayon"), CHALK("Chalk"), AIR("Airbrush"), WATERCOLOR("Watercolor") }

private fun blankCel(side: Int) = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)

class Layer(initialName: String) {
    // One entry per frame. A held frame repeats the same bitmap.
    val cels = mutableListOf<Bitmap>()
    var name by mutableStateOf(initialName)
    var visible by mutableStateOf(true)
    var locked by mutableStateOf(false)
    var opacity by mutableFloatStateOf(1f)
    var mode by mutableStateOf(BlendMode.SRC_OVER)
    var alphaLock by mutableStateOf(false)
    var clip by mutableStateOf(false)
}

data class BrushSettings(
    val startSize: Float = 1f, val endSize: Float = 1f, val startOpacity: Float = 1f, val endOpacity: Float = 1f,
    val startLength: Float = 0f, val endLength: Float = 0f,
    val roundness: Float = 1f, val angle: Float = 0f,
    val sizeJitter: Float = 0f, val opacityJitter: Float = 0f, val scatter: Float = 0f,
    val pressureSize: Float = 1f, val pressureOpacity: Float = 0f, val minSize: Float = 0.1f,
    val spacing: Float = 0.12f, val hardness: Float = 0.3f, val stabilizer: Float = 0f,
)

class DrawView(context: Context, private val root: File, val cw: Int, val ch: Int, defaultFps: Int) : View(context) {
    val side = max(cw, ch)
    var padTop = 0
    var padBottom = 0
    var tool = Tool.BRUSH
        set(v) { if (field != v && v != Tool.POLY && v != Tool.CURVE) poly.clear(); field = v }
    var ruler = false
    private val poly = mutableListOf<FloatArray>()
    val polyCount get() = poly.size
    var brush = Brush.PEN
    val layers = mutableListOf<Layer>()
    var current by mutableIntStateOf(0)
    var onPick: (Int) -> Unit = {}
    private val eraser get() = tool == Tool.ERASER
    private val active get() = layers[current]
    var frames = 1
    var frame = 0
    var fps = defaultFps
    var loop = true
    var onion = true
    var playing = false
    var onChange: () -> Unit = {}
    var edits = 0
    private val Layer.bitmap get() = cels[frame]
    private val tick = object : Runnable {
        override fun run() {
            if (!playing) return
            var done = false
            if (playMode == 1 && frames > 1) {
                if (direction > 0 && frame == frames - 1) direction = -1 else if (direction < 0 && frame == 0) direction = 1
                frame += direction
            } else if (frame == frames - 1) {
                if (playMode == 2) done = true else frame = 0
            } else frame++
            if (done) playing = false else postDelayed(this, 1000L / fps)
            if (!playing) player?.pause() else if (frame == 0) player?.seekTo(0)
            changed()
        }
    }

    fun changed() { if (!playing) { edits++; persist() }; invalidate(); onChange() }

    fun addFrame() {
        place()
        if (!room(1)) return
        addHold()
        if (!active.locked) key(true)
    }

    fun thumbnail(f: Int): Bitmap = Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888).also { out ->
        val c = Canvas(out)
        val k = 96f / max(cw, ch)
        c.translate((96 - cw * k) / 2f, (96 - ch * k) / 2f)
        c.scale(k, k)
        c.clipRect(0, 0, cw, ch)
        c.drawColor(Color.WHITE)
        layers.forEach { l ->
            if (l.visible) c.drawBitmap(l.cels[f], 0f, 0f,
                Paint(Paint.FILTER_BITMAP_FLAG).apply { alpha = (l.opacity * 255).toInt(); blendMode = l.mode })
        }
    }

    fun show(f: Int) {
        place()
        if (drawing) return
        frame = f.coerceIn(0, frames - 1)
        changed()
    }

    fun play() {
        place()
        playing = !playing
        direction = 1
        removeCallbacks(tick)
        if (playing) { player?.seekTo((frame * 1000L / fps).toInt()); player?.start() } else player?.pause()
        if (playing) {
            if (frame == frames - 1) frame = 0
            postDelayed(tick, 1000L / fps)
        }
        changed()
    }

    fun isKey(f: Int) = f == 0 || active.cels[f] !== active.cels[f - 1]

    // There is no limit on the number of drawings. Very large projects can run out of memory on small devices.
    @Suppress("UNUSED_PARAMETER")
    private fun room(extra: Int): Boolean = true

    private fun copyOf(b: Bitmap) = b.copy(Bitmap.Config.ARGB_8888, true)

    fun addHold() {
        place()
        layers.forEach { it.cels.add(frame + 1, it.cels[frame]) }
        frames++
        show(frame + 1)
    }

    fun duplicateFrame() {
        place()
        if (!room(layers.size)) return
        layers.forEach { it.cels.add(frame + 1, copyOf(it.cels[frame])) }
        frames++
        show(frame + 1)
    }

    fun deleteFrame() {
        place()
        if (frames == 1) return toast("An animation needs one frame")
        layers.forEach { it.cels.removeAt(frame) }
        frames--
        show(frame)
    }

    fun key(blank: Boolean) {
        place()
        if (active.locked) return toast("Layer is locked")
        if (!room(1)) return
        val old = active.cels[frame]
        val new = if (blank) blankCel(side) else copyOf(old)
        var i = frame
        while (i < frames && active.cels[i] === old) active.cels[i++] = new
        changed()
    }

    fun moveFrame(by: Int) {
        place()
        val to = frame + by
        if (to !in 0 until frames) return
        layers.forEach { Collections.swap(it.cels, frame, to) }
        // A drawing split apart by the move gets its own copy.
        layers.forEach { l ->
            var i = 1
            while (i < frames) {
                val c = l.cels[i]
                if (c !== l.cels[i - 1] && l.cels.subList(0, i).any { it === c }) {
                    val copy = copyOf(c)
                    var j = i
                    while (j < frames && l.cels[j] === c) l.cels[j++] = copy
                }
                i++
            }
        }
        show(to)
    }
    var brushSize = 16f
    var brushAlpha = 1f
    var color = Color.BLACK

    var settings = BrushSettings()
    var mirror = false
    var grid = false
    var playMode = 0
    var onionMode = 1
    var onionFirst = 50
    var onionLast = 25
    var pastColor = Color.RED
    var futureColor = Color.GREEN
    private var direction = 1
    var radial = 0
    var reference: Bitmap? = null
    var referenceAlpha = 100
    private val refPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private var frameClip: List<Bitmap>? = null
    var backdrop = Color.rgb(38, 40, 46)
        set(v) { field = v; invalidate() }
    private var player: MediaPlayer? = null
    val hasAudio get() = player != null
    var onionAlpha = 70
    var onionRange = 1
    private val gridPaint = Paint().apply { style = Paint.Style.STROKE; strokeWidth = 0f; color = Color.argb(110, 128, 128, 128) }
    private val clipPaint = Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN) }
    private class Lifted(val layer: Layer, val target: Bitmap, val before: Bitmap, val image: Bitmap, val matrix: Matrix)
    private var lifted: Lifted? = null
    val selecting get() = lifted != null
    private var clip: Pair<Bitmap, Matrix>? = null
    private val outline = Path()
    private var marking = false
    private var dragging = false
    private val smooth = Paint(Paint.FILTER_BITMAP_FLAG)
    private val guide = Paint().apply {
        style = Paint.Style.STROKE; strokeWidth = 3f; color = Color.rgb(90, 110, 255)
        pathEffect = DashPathEffect(floatArrayOf(14f, 10f), 0f)
    }
    private var startX = 0f
    private var startY = 0f
    private val shaped get() = tool == Tool.LINE || tool == Tool.RECT || tool == Tool.OVAL || tool == Tool.GRADIENT
    private val points = mutableListOf<FloatArray>()
    private var length = 0f
    private var seed = 0
    private var rng = Random(0)
    private val stroke = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
    private val strokeCanvas = Canvas(stroke)
    private val dab = Paint(Paint.ANTI_ALIAS_FLAG)
    private var travelled = 0f
    private var tap = false

    private class Patch(val layer: Layer, val target: Bitmap, val x: Int, val y: Int, var pixels: Bitmap)
    private val undos = ArrayDeque<Patch>()
    private val redos = ArrayDeque<Patch>()

    private val view = Matrix()
    private val inverse = Matrix()
    private val pen = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val composite = Paint(Paint.FILTER_BITMAP_FLAG)
    private val replace = Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC) }
    private val paper = Paint().apply { color = Color.WHITE }

    private var drawing = false
    private var lastX = 0f
    private var lastY = 0f
    private val dirty = RectF()
    private var midX = 0f
    private var midY = 0f
    private var span = 0f
    private var angle = 0f

    private val io = Executors.newSingleThreadExecutor()
    private val ids = WeakHashMap<Bitmap, String>()
    private val written = HashSet<String>()
    private var loadFailed = false
    private val changedCels = HashSet<Bitmap>()
    private val dir = File(root, "doc")
    private val journal = File(root, "recovery").apply { mkdirs() }
    private val marker = File(root, "running")
    val recovered = marker.exists()

    init {
        val source = dir.takeIf { File(it, "anim.json").exists() } ?: File(root, "doc.old")
        runCatching {
            val json = JSONObject(File(source, "anim.json").readText())
            frames = json.getInt("frames")
            fps = json.getInt("fps")
            playMode = json.optInt("play", 0)
            onionMode = json.optInt("onion", 1)
            onionRange = json.optInt("onionN", 1)
            onionFirst = json.optInt("onionA", 50)
            onionLast = json.optInt("onionB", 25)
            pastColor = json.optInt("past", Color.RED)
            futureColor = json.optInt("future", Color.GREEN)
            val list = json.getJSONArray("layers")
            val cache = mutableMapOf<String, Bitmap>()
            for (i in 0 until list.length()) {
                val o = list.getJSONObject(i)
                val l = Layer(o.getString("name"))
                l.visible = o.getBoolean("visible")
                l.locked = o.getBoolean("locked")
                l.opacity = o.getDouble("opacity").toFloat()
                l.mode = BlendMode.valueOf(o.getString("mode"))
                l.alphaLock = o.optBoolean("alphaLock")
                l.clip = o.optBoolean("clip")
                val index = o.getJSONArray("cels")
                for (f in 0 until frames) {
                    val v = index.get(f)
                    val id = if (v is Int) "${i}_$v" else v as String
                    l.cels.add(cache.getOrPut(id) {
                        load(File(source, "$id.png")).also { ids[it] = id; if (source == dir) written.add(id) }
                    })
                }
                layers.add(l)
            }
        }.onFailure {
            layers.clear(); frames = 1; written.clear()
            loadFailed = true
            post { toast("Couldn't load this project (not enough memory?). It was left untouched and won't be saved over.") }
        }
        if (layers.isEmpty()) layers.add(Layer("Layer 1").also { it.cels.add(blankCel(side)) })
        current = layers.lastIndex
        start()
        File(root, "audio.txt").takeIf { it.exists() }?.let { setAudio(Uri.parse(it.readText())) }
    }

    fun setAudio(uri: Uri?) {
        player?.release()
        player = null
        val note = File(root, "audio.txt")
        if (uri == null) { note.delete(); return }
        player = runCatching { MediaPlayer().apply { setDataSource(context, uri); prepare() } }.getOrNull()
        if (player == null) toast("Couldn't open that audio") else note.writeText(uri.toString())
    }

    private fun load(f: File) = blankCel(side).also { cel ->
        BitmapFactory.decodeFile(f.path)!!.let { Canvas(cel).drawBitmap(it, 0f, 0f, null); it.recycle() }
    }

    private fun idOf(b: Bitmap) = ids.getOrPut(b) { UUID.randomUUID().toString() }

    // Write beside the target and rename, so a crash never leaves half a file.
    private fun atomic(f: File, write: (java.io.OutputStream) -> Unit) {
        val temp = File(f.path + ".tmp")
        FileOutputStream(temp).use { write(it); it.fd.sync() }
        check(temp.renameTo(f))
    }

    private fun persist() {
        if (loadFailed) return
        val used = HashSet<String>()
        val pending = mutableListOf<Pair<String, Bitmap>>()
        val list = JSONArray()
        layers.forEach { l ->
            list.put(JSONObject().put("name", l.name).put("visible", l.visible).put("locked", l.locked)
                .put("opacity", l.opacity.toDouble()).put("mode", l.mode.name).put("alphaLock", l.alphaLock).put("clip", l.clip)
                .put("cels", JSONArray(l.cels.map { cel ->
                    val id = idOf(cel)
                    if (used.add(id) && (written.add(id) || cel in changedCels))
                        pending.add(id to cel.copy(Bitmap.Config.ARGB_8888, false))
                    id
                })))
        }
        changedCels.clear()
        written.retainAll(used)
        val manifest = JSONObject().put("frames", frames).put("fps", fps).put("size", side).put("width", cw).put("height", ch).put("play", playMode).put("onion", onionMode)
            .put("onionN", onionRange).put("onionA", onionFirst).put("onionB", onionLast).put("past", pastColor).put("future", futureColor)
            .put("layers", list).toString()
        io.execute {
            runCatching {
                dir.mkdirs()
                pending.forEach { (id, b) -> atomic(File(dir, "$id.png")) { b.compress(Bitmap.CompressFormat.PNG, 100, it) } }
                atomic(File(dir, "anim.json")) { it.write(manifest.toByteArray()) }
                dir.listFiles()?.forEach { if (it.extension == "png" && it.nameWithoutExtension !in used) it.delete() }
            }.onFailure { post { toast("Autosave failed. Check free storage.") } }
        }
    }

    fun close() {
        playing = false
        removeCallbacks(tick)
        save()
        if (!loadFailed) File(root, "thumb.png").outputStream().use {
            val full = Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888)
            val k = 256f / max(cw, ch)
            val first = render(0)
            Canvas(full).apply {
                drawColor(Color.WHITE)
                translate((256 - cw * k) / 2f, (256 - ch * k) / 2f)
                scale(k, k)
                drawBitmap(first, 0f, 0f, Paint(Paint.FILTER_BITMAP_FLAG))
            }
            full.compress(Bitmap.CompressFormat.PNG, 100, it)
        }
        root.setLastModified(System.currentTimeMillis())
        player?.release()
        io.shutdown()
    }

    fun start() { marker.writeText("1") }

    fun save() {
        place()
        persist()
        io.submit {}.get()
        marker.delete()
    }

    fun history(): List<File> = journal.listFiles { f -> f.extension == "json" }?.sortedByDescending { it.name }.orEmpty()

    fun preview(entry: File): Bitmap? = BitmapFactory.decodeFile(entry.path.removeSuffix("json") + "png")

    private fun remove(entry: File) {
        entry.delete()
        File(entry.path.removeSuffix("json") + "png").delete()
    }

    private fun record(p: Patch) {
        val name = "%015d".format(System.currentTimeMillis())
        val info = JSONObject().put("cel", idOf(p.target)).put("x", p.x).put("y", p.y).toString()
        val before = p.pixels
        io.execute {
            runCatching {
                atomic(File(journal, "$name.png")) { before.compress(Bitmap.CompressFormat.PNG, 100, it) }
                atomic(File(journal, "$name.json")) { it.write(info.toByteArray()) }
                history().drop(5).forEach { remove(it) }
            }
        }
    }

    fun discardHistory() { io.submit { history().forEach { remove(it) } }.get() }

    fun antiCrashUndo() {
        place()
        if (playing || drawing) return
        io.submit {}.get()
        val entry = history().firstOrNull() ?: return toast("Nothing to recover")
        val done = runCatching {
            val o = JSONObject(entry.readText())
            val target = layers.flatMap { it.cels }.first { ids[it] == o.getString("cel") }
            val before = preview(entry)!!
            Canvas(target).drawBitmap(before, o.getInt("x").toFloat(), o.getInt("y").toFloat(), replace)
            changedCels.add(target)
        }.isSuccess
        remove(entry)
        undos.clear()
        redos.clear()
        if (!done) toast("That drawing no longer exists")
        changed()
    }

    fun render(f: Int): Bitmap {
        val old = frame
        frame = f
        return flatten().also { frame = old }
    }

    fun addLayer() {
        place()
        if (layers.size >= 10) return toast("Layer limit is 10")
        var n = layers.size + 1
        while (layers.any { it.name == "Layer $n" }) n++
        if (!room(1)) return
        val blank = blankCel(side)
        layers.add(++current, Layer("Layer $n").also { l -> repeat(frames) { l.cels.add(blank) } })
        invalidate()
    }

    fun deleteLayer() {
        place()
        if (layers.size == 1 || active.locked) return toast("Can't delete a locked or only layer")
        val gone = layers.removeAt(current)
        undos.removeAll { it.layer == gone }
        redos.removeAll { it.layer == gone }
        current = current.coerceAtMost(layers.lastIndex)
        invalidate()
    }

    fun moveLayer(by: Int) {
        place()
        val to = current + by
        if (to !in layers.indices) return
        layers.add(to, layers.removeAt(current))
        current = to
        invalidate()
    }

    private fun toast(text: String) = Toast.makeText(context, text, Toast.LENGTH_SHORT).show()

    private fun compose(canvas: Canvas, live: Boolean = false) {
        var base: Layer? = null
        layers.forEach { l ->
            val under = base
            if (!l.clip) base = l
            if (!l.visible) return@forEach
            val group = Paint().apply { alpha = (l.opacity * 255).toInt(); blendMode = l.mode }
            canvas.saveLayer(0f, 0f, side.toFloat(), side.toFloat(), group)
            canvas.drawBitmap(l.bitmap, 0f, 0f, null)
            val held = lifted
            if (live && held != null && held.target === l.bitmap) canvas.drawBitmap(held.image, held.matrix, smooth)
            if (live && drawing && l == active) {
                canvas.drawBitmap(stroke, 0f, 0f, compositePaint())
                if (mirror) canvas.drawBitmap(stroke, flip(), compositePaint())
                for (k in 1 until radial) canvas.drawBitmap(stroke, Matrix().apply { setRotate(360f * k / radial, cw / 2f, ch / 2f) }, compositePaint())
            }
            if (l.clip && under != null) canvas.drawBitmap(under.bitmap, 0f, 0f, clipPaint)
            canvas.restore()
        }
    }

    private fun ghost(canvas: Canvas, f: Int, tint: Int, level: Int) {
        if (f !in 0 until frames) return
        val paint = Paint().apply { colorFilter = PorterDuffColorFilter(tint, PorterDuff.Mode.SRC_IN); alpha = level }
        layers.forEach { if (it.visible && it.cels[f] !== it.bitmap) canvas.drawBitmap(it.cels[f], 0f, 0f, paint) }
    }

    fun flatten(): Bitmap = Bitmap.createBitmap(cw, ch, Bitmap.Config.ARGB_8888).also { compose(Canvas(it)) }

    fun setPads(top: Int, bottom: Int) {
        val first = padTop == 0 && padBottom == 0 && (top > 0 || bottom > 0)
        padTop = top
        padBottom = bottom
        if (first) fit()
    }

    fun fit() {
        if (width == 0 || height == 0) return
        val room = (height - padTop - padBottom).coerceAtLeast(1)
        val s = min(width.toFloat() / cw, room.toFloat() / ch) * 0.95f
        view.setScale(s, s)
        view.postTranslate((width - cw * s) / 2, padTop + (room - ch * s) / 2)
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        if (w != oldw) fit()
    }

    private fun compositePaint() = composite.apply {
        alpha = (brushAlpha * 255).toInt()
        xfermode = when {
            eraser -> PorterDuffXfermode(PorterDuff.Mode.DST_OUT)
            active.alphaLock -> PorterDuffXfermode(PorterDuff.Mode.SRC_ATOP)
            else -> null
        }
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(backdrop)
        canvas.save()
        canvas.concat(view)
        canvas.clipRect(0, 0, cw, ch)
        canvas.drawRect(0f, 0f, cw.toFloat(), ch.toFloat(), paper)
        if (onionMode != 0 && !playing) {
            for (k in onionRange downTo 1) {
                val level = onionFirst + (onionLast - onionFirst) * (k - 1) / max(onionRange - 1, 1)
                val a = 255 * level / 100
                if (onionMode != 3) ghost(canvas, frame - k, pastColor, a)
                if (onionMode != 2) ghost(canvas, frame + k, futureColor, a)
            }
        }
        compose(canvas, true)
        reference?.let { r ->
            val s = min(cw.toFloat() / r.width, ch.toFloat() / r.height)
            refPaint.alpha = referenceAlpha
            canvas.save()
            canvas.translate((cw - r.width * s) / 2f, (ch - r.height * s) / 2f)
            canvas.scale(s, s)
            canvas.drawBitmap(r, 0f, 0f, refPaint)
            canvas.restore()
        }
        if (grid) {
            for (i in 0..cw step 64) canvas.drawLine(i.toFloat(), 0f, i.toFloat(), ch.toFloat(), gridPaint)
            for (i in 0..ch step 64) canvas.drawLine(0f, i.toFloat(), cw.toFloat(), i.toFloat(), gridPaint)
        }
        if (marking) canvas.drawPath(outline, guide)
        if (poly.isNotEmpty()) {
            val path = Path()
            poly.forEachIndexed { i, q -> if (i == 0) path.moveTo(q[0], q[1]) else path.lineTo(q[0], q[1]) }
            canvas.drawPath(path, guide)
            poly.forEach { canvas.drawCircle(it[0], it[1], 7f, guide) }
        }
        lifted?.let {
            val w = it.image.width.toFloat()
            val h = it.image.height.toFloat()
            val c = floatArrayOf(0f, 0f, w, 0f, w, h, 0f, h)
            it.matrix.mapPoints(c)
            canvas.drawPath(Path().apply { moveTo(c[0], c[1]); lineTo(c[2], c[3]); lineTo(c[4], c[5]); lineTo(c[6], c[7]); close() }, guide)
        }
        canvas.restore()
    }

    private fun active() = if (eraser) BrushSettings() else settings

    private fun segment(sx: Float, sy: Float, pressure: Float) {
        val p = toDoc(sx, sy)
        val follow = 1f - active().stabilizer
        val last = points.lastOrNull()
        val x = if (last == null) p[0] else last[0] + (p[0] - last[0]) * follow
        val y = if (last == null) p[1] else last[1] + (p[1] - last[1]) * follow
        val next = floatArrayOf(x, y, pressure)
        points.add(next)
        length = line(last ?: next, next, length, null)
    }

    private fun isLine(k: Brush) = k == Brush.PEN || k == Brush.DIP || k == Brush.MARKER || k == Brush.FELT

    // Draws one input segment in short pieces so size and opacity can change along it.
    private fun line(a: FloatArray, b: FloatArray, start: Float, total: Float?): Float {
        val set = active()
        val kind = if (eraser) Brush.PEN else brush
        val paint = if (eraser) Color.BLACK else color
        val solid = isLine(kind) && set.roundness >= 1f && set.sizeJitter == 0f && set.opacityJitter == 0f && set.scatter == 0f
        val whole = hypot(b[0] - a[0], b[1] - a[1])
        val count = max(1, ceil(whole / max(2f, brushSize * 0.2f)).toInt())
        for (n in 1..count) {
            val t0 = (n - 1f) / count
            val t1 = n.toFloat() / count
            val x0 = a[0] + (b[0] - a[0]) * t0
            val y0 = a[1] + (b[1] - a[1]) * t0
            val x1 = a[0] + (b[0] - a[0]) * t1
            val y1 = a[1] + (b[1] - a[1]) * t1
            val d = start + whole * t1
            val left = if (total == null) Float.MAX_VALUE else (total - d).coerceAtLeast(0f)
            var taper = 1f
            var fade = 1f
            if (d < set.startLength) {
                taper *= set.startSize + (1 - set.startSize) * d / set.startLength
                fade *= set.startOpacity + (1 - set.startOpacity) * d / set.startLength
            }
            if (left < set.endLength) {
                taper *= set.endSize + (1 - set.endSize) * left / set.endLength
                fade *= set.endOpacity + (1 - set.endOpacity) * left / set.endLength
            }
            val press = a[2]
            val force = if (kind == Brush.FELT) 1f else (1 - set.pressureSize * (1 - press)).coerceIn(set.minSize, 1f)
            var w = brushSize * taper * if (kind == Brush.DIP) force * force else force
            var level = fade * (1 - set.pressureOpacity * (1 - press))
            if (!solid) {
                w *= 1 - set.sizeJitter * rng.nextFloat()
                level *= 1 - set.opacityJitter * rng.nextFloat()
            }
            if (w < 0.3f) continue
            val alpha = (255 * level).toInt().coerceIn(0, 255)
            if (solid) {
                pen.color = paint
                pen.alpha = alpha
                pen.xfermode = if (alpha < 255) PorterDuffXfermode(PorterDuff.Mode.SRC) else null
                pen.strokeWidth = w
                pen.strokeCap = if (kind == Brush.MARKER) Paint.Cap.SQUARE else Paint.Cap.ROUND
                strokeCanvas.drawLine(x0, y0, x1, y1, pen)
                pen.xfermode = null
            } else {
                val piece = whole / count
                val step = max(w * set.spacing, 1f)
                var at = (step - travelled).coerceAtLeast(0f)
                while (at <= piece && piece > 0) {
                    stamp(kind, x0 + (x1 - x0) * at / piece, y0 + (y1 - y0) * at / piece, w / 2, paint, alpha, set)
                    at += step
                }
                travelled = (travelled + piece) % step
            }
            val r = w / 2 + 2 + if (solid) 0f else set.scatter * w
            dirty.union(min(x0, x1) - r, min(y0, y1) - r, max(x0, x1) + r, max(y0, y1) + r)
        }
        return start + whole
    }

    // The end of a stroke is only known on release, so redraw it with the end taper.
    private fun finishStroke() {
        val set = active()
        if (points.isNotEmpty() && set.endLength > 0 && (set.endSize != 1f || set.endOpacity != 1f)) {
            stroke.eraseColor(0)
            travelled = 0f
            rng = Random(seed)
            var d = 0f
            for (i in points.indices) d = line(points[max(i - 1, 0)], points[i], d, length)
        }
        if (mirror) {
            val copy = stroke.copy(Bitmap.Config.ARGB_8888, false)
            strokeCanvas.drawBitmap(copy, flip(), null)
            dirty.union(cw - dirty.right, dirty.top, cw - dirty.left, dirty.bottom)
        }
        if (radial > 1) {
            val copy = stroke.copy(Bitmap.Config.ARGB_8888, false)
            for (k in 1 until radial) strokeCanvas.drawBitmap(copy, Matrix().apply { setRotate(360f * k / radial, cw / 2f, ch / 2f) }, null)
            dirty.set(0f, 0f, side.toFloat(), side.toFloat())
        }
        commit()
    }

    private fun flip() = Matrix().apply { setScale(-1f, 1f, cw / 2f, 0f) }

    private fun shape(sx: Float, sy: Float) {
        val (x, y) = toDoc(sx, sy).let { it[0] to it[1] }
        stroke.eraseColor(0)
        pen.color = color
        pen.strokeWidth = brushSize
        pen.strokeCap = Paint.Cap.ROUND
        val box = RectF(min(startX, x), min(startY, y), max(startX, x), max(startY, y))
        when (tool) {
            Tool.LINE -> strokeCanvas.drawLine(startX, startY, x, y, pen)
            Tool.RECT -> strokeCanvas.drawRect(box, pen)
            Tool.GRADIENT -> {
                val c = color
                strokeCanvas.drawRect(0f, 0f, side.toFloat(), side.toFloat(), Paint().apply {
                    shader = LinearGradient(startX, startY, x, y, c, c and 0xFFFFFF, Shader.TileMode.CLAMP)
                })
            }
            else -> strokeCanvas.drawOval(box, pen)
        }
        dirty.set(box)
        dirty.inset(-brushSize, -brushSize)
        if (tool == Tool.GRADIENT) dirty.set(0f, 0f, side.toFloat(), side.toFloat())
    }

    private fun lift() {
        marking = false
        outline.close()
        val bounds = RectF().also { outline.computeBounds(it, true) }
        val r = Rect().also { bounds.roundOut(it) }
        if (!r.intersect(0, 0, side, side) || r.width() < 4 || r.height() < 4) return
        val before = active.bitmap.copy(Bitmap.Config.ARGB_8888, false)
        val image = Bitmap.createBitmap(r.width(), r.height(), Bitmap.Config.ARGB_8888)
        Canvas(image).apply {
            translate(-r.left.toFloat(), -r.top.toFloat())
            clipPath(outline)
            drawBitmap(before, 0f, 0f, null)
        }
        Canvas(active.bitmap).drawPath(outline, Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR) })
        lifted = Lifted(active, active.bitmap, before, image, Matrix().apply { setTranslate(r.left.toFloat(), r.top.toFloat()) })
        changed()
    }

    private fun finish(stamp: Boolean) {
        val held = lifted ?: return
        lifted = null
        if (stamp) Canvas(held.target).drawBitmap(held.image, held.matrix, smooth)
        undos.addLast(Patch(held.layer, held.target, 0, 0, held.before))
        redos.clear()
        while (undos.size > 1 && undos.sumOf { it.pixels.byteCount.toLong() } > UNDO_LIMIT) undos.removeFirst()
        record(undos.last())
        changedCels.add(held.target)
        changed()
    }

    fun place() = finish(true)
    fun erase() = finish(false)

    fun cancelSelection() {
        val held = lifted ?: return
        lifted = null
        Canvas(held.target).drawBitmap(held.before, 0f, 0f, replace)
        changedCels.add(held.target)
        changed()
    }

    private fun adjust(change: Matrix.(Float, Float) -> Unit) {
        val held = lifted ?: return
        held.matrix.change(held.image.width / 2f, held.image.height / 2f)
        invalidate()
    }

    fun mirrorSelection() = adjust { x, y -> preScale(-1f, 1f, x, y) }
    fun flipSelection() = adjust { x, y -> preScale(1f, -1f, x, y) }
    fun rotateSelection() = adjust { x, y -> preRotate(90f, x, y) }
    fun scaleSelection(f: Float) = adjust { x, y -> preScale(f, f, x, y) }

    fun copySelection() {
        lifted?.let { clip = it.image to Matrix(it.matrix); toast("Copied") }
    }

    fun paste() {
        place()
        val (image, matrix) = clip ?: return toast("Copy a selection first")
        if (!writable()) return
        lifted = Lifted(active, active.bitmap, active.bitmap.copy(Bitmap.Config.ARGB_8888, false), image, Matrix(matrix))
        changed()
    }

    fun float(image: Bitmap) {
        place()
        if (!writable()) return
        val s = min(1f, min(cw * 0.9f / image.width, ch * 0.9f / image.height))
        val m = Matrix().apply {
            setScale(s, s)
            postTranslate((cw - image.width * s) / 2, (ch - image.height * s) / 2)
        }
        lifted = Lifted(active, active.bitmap, active.bitmap.copy(Bitmap.Config.ARGB_8888, false), image, m)
        changed()
    }

    fun addText(text: String, px: Float) {
        val ink = color
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = px; color = ink }
        val lines = text.lines()
        val h = (px * 1.25f).toInt()
        val w = ceil(lines.maxOf { p.measureText(it) }).toInt() + 4
        if (w > 4096 || h * lines.size > 4096) return toast("Text is too large")
        val image = Bitmap.createBitmap(w, h * lines.size + 4, Bitmap.Config.ARGB_8888)
        val c = Canvas(image)
        lines.forEachIndexed { i, line -> c.drawText(line, 2f, 2f + (i + 1) * h - px * 0.25f, p) }
        float(image)
    }

    // Bakes a motion tween: later frames of this layer become moved, turned, scaled and faded copies of this frame.
    fun tween(count: Int, dx: Float, dy: Float, turn: Float, scale: Float, endAlpha: Float, ease: Int) {
        place()
        if (active.locked) return toast("Layer is locked")
        if (!room(count)) return
        val src = active.cels[frame]
        while (frame + count >= frames) { layers.forEach { it.cels.add(it.cels.last()) }; frames++ }
        val px = IntArray(side * side)
        src.getPixels(px, 0, side, 0, 0, side, side)
        var l = side; var t = side; var r = -1; var u = -1
        for (i in px.indices) if (px[i] ushr 24 != 0) { l = min(l, i % side); r = max(r, i % side); t = min(t, i / side); u = max(u, i / side) }
        val cx = if (r < 0) side / 2f else (l + r) / 2f
        val cy = if (r < 0) side / 2f else (t + u) / 2f
        for (i in 1..count) {
            val k = i / count.toFloat()
            val e = when (ease) { 1 -> k * k; 2 -> 1 - (1 - k) * (1 - k); 3 -> k * k * (3 - 2 * k); else -> k }
            val s = 1 + (scale - 1) * e
            val m = Matrix().apply {
                postScale(s, s, cx, cy)
                postRotate(turn * e, cx, cy)
                postTranslate(dx * e, dy * e)
            }
            val paint = Paint(Paint.FILTER_BITMAP_FLAG).apply { alpha = (255 * (1 + (endAlpha - 1) * e)).toInt().coerceIn(0, 255) }
            active.cels[frame + i] = blankCel(side).also { Canvas(it).drawBitmap(src, m, paint) }
        }
        changed()
    }

    // Magic wand: lifts the connected area of similar color on this layer as a selection.
    private fun wand(x: Int, y: Int) {
        if (!writable()) return
        val src = active.bitmap
        val before = src.copy(Bitmap.Config.ARGB_8888, false)
        val px = IntArray(side * side)
        before.getPixels(px, 0, side, 0, 0, side, side)
        val seed = px[y * side + x]
        fun near(c: Int) = abs((c ushr 24) - (seed ushr 24)) + abs(Color.red(c) - Color.red(seed)) +
            abs(Color.green(c) - Color.green(seed)) + abs(Color.blue(c) - Color.blue(seed)) <= 64
        val mask = BooleanArray(px.size)
        val queue = IntArray(px.size)
        var head = 0
        var tail = 0
        queue[tail++] = y * side + x
        mask[queue[0]] = true
        var l = side; var t = side; var r = -1; var u = -1
        while (head < tail) {
            val i = queue[head++]
            val cx = i % side
            val cy = i / side
            l = min(l, cx); r = max(r, cx); t = min(t, cy); u = max(u, cy)
            fun visit(n: Int) { if (!mask[n] && near(px[n])) { mask[n] = true; queue[tail++] = n } }
            if (cx > 0) visit(i - 1)
            if (cx < side - 1) visit(i + 1)
            if (cy > 0) visit(i - side)
            if (cy < side - 1) visit(i + side)
        }
        val w = r - l + 1
        val h = u - t + 1
        val out = IntArray(w * h)
        for (yy in 0 until h) for (xx in 0 until w) {
            val i = (t + yy) * side + l + xx
            if (mask[i]) { out[yy * w + xx] = px[i]; px[i] = 0 }
        }
        val image = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        image.setPixels(out, 0, w, 0, 0, w, h)
        src.setPixels(px, 0, side, 0, 0, side, side)
        lifted = Lifted(active, src, before, image, Matrix().apply { setTranslate(l.toFloat(), t.toFloat()) })
        changed()
    }

    // Ruler: the stroke becomes a straight line from where you touched, snapped to 15 degree steps.
    private fun rulerLine(sx: Float, sy: Float) {
        val first = points.firstOrNull() ?: return
        val end = toDoc(sx, sy)
        val dx = (end[0] - first[0]).toDouble()
        val dy = (end[1] - first[1]).toDouble()
        val len = hypot(dx, dy)
        val rad = Math.toRadians(Math.round(Math.toDegrees(atan2(dy, dx)) / 15.0) * 15.0)
        val last = floatArrayOf(first[0] + (cos(rad) * len).toFloat(), first[1] + (sin(rad) * len).toFloat(), first[2])
        points.clear()
        points.add(first)
        points.add(last)
        stroke.eraseColor(0)
        dirty.setEmpty()
        travelled = 0f
        rng = Random(seed)
        length = line(first, last, 0f, null)
    }

    private fun addPoint(x: Int, y: Int) {
        if (!writable()) return
        poly.add(floatArrayOf(x.toFloat(), y.toFloat()))
        if (tool == Tool.CURVE && poly.size == 3) drawPoly(false) else changed()
    }

    fun polyUndo() { if (poly.isNotEmpty()) poly.removeAt(poly.lastIndex); changed() }
    fun polyCancel() { poly.clear(); changed() }
    fun polyApply(fill: Boolean) = drawPoly(fill)

    // Polygon: every tap adds a corner. Curve: start, end, then the bend point.
    private fun drawPoly(fill: Boolean) {
        if (poly.size < 2 || !writable()) return
        val path = Path()
        if (tool == Tool.CURVE && poly.size >= 3) {
            path.moveTo(poly[0][0], poly[0][1])
            path.quadTo(poly[2][0], poly[2][1], poly[1][0], poly[1][1])
        } else {
            poly.forEachIndexed { i, q -> if (i == 0) path.moveTo(q[0], q[1]) else path.lineTo(q[0], q[1]) }
            path.close()
        }
        stroke.eraseColor(0)
        pen.color = color
        pen.alpha = 255
        pen.xfermode = null
        pen.strokeWidth = brushSize
        pen.strokeCap = Paint.Cap.ROUND
        pen.strokeJoin = Paint.Join.ROUND
        pen.style = if (fill) Paint.Style.FILL else Paint.Style.STROKE
        strokeCanvas.drawPath(path, pen)
        pen.style = Paint.Style.STROKE
        dirty.set(0f, 0f, side.toFloat(), side.toFloat())
        poly.clear()
        commit()
    }

    fun copyFrame() { frameClip = layers.map { copyOf(it.cels[frame]) } }

    fun pasteFrame() {
        place()
        val clip = frameClip ?: return toast("Copy a frame first")
        if (clip.size != layers.size) return toast("The layer count changed since you copied")
        if (!room(layers.size)) return
        layers.forEachIndexed { i, l -> if (!l.locked) l.cels[frame] = copyOf(clip[i]) }
        changed()
    }

    fun flipView() {
        view.postScale(-1f, 1f, width / 2f, 0f)
        invalidate()
    }

    fun duplicateLayer() {
        place()
        val src = active
        if (!room(src.cels.distinct().size)) return
        val copies = HashMap<Bitmap, Bitmap>()
        val l = Layer(src.name + " copy").also {
            it.visible = src.visible; it.opacity = src.opacity; it.mode = src.mode
            it.alphaLock = src.alphaLock; it.clip = src.clip
            src.cels.forEach { c -> it.cels.add(copies.getOrPut(c) { copyOf(c) }) }
        }
        layers.add(++current, l)
        changed()
    }

    fun mergeDown() {
        place()
        if (current == 0) return toast("There is no layer below")
        val upper = layers[current]
        val lower = layers[current - 1]
        if (lower.locked || upper.locked) return toast("Unlock both layers first")
        val done = HashMap<Pair<Bitmap, Bitmap>, Bitmap>()
        for (f in 0 until frames) {
            val a = lower.cels[f]
            val b = upper.cels[f]
            lower.cels[f] = done.getOrPut(a to b) {
                copyOf(a).also { out ->
                    if (upper.visible) Canvas(out).drawBitmap(b, 0f, 0f,
                        Paint().apply { alpha = (upper.opacity * 255).toInt(); blendMode = upper.mode })
                }
            }
        }
        undos.removeAll { it.layer === upper || it.layer === lower }
        redos.removeAll { it.layer === upper || it.layer === lower }
        layers.removeAt(current--)
        changed()
    }

    private fun editLayer(paint: (Bitmap, Canvas) -> Unit) {
        place()
        if (drawing || playing || !writable()) return
        val before = active.bitmap.copy(Bitmap.Config.ARGB_8888, false)
        undos.addLast(Patch(active, active.bitmap, 0, 0, before))
        redos.clear()
        while (undos.size > 1 && undos.sumOf { it.pixels.byteCount.toLong() } > UNDO_LIMIT) undos.removeFirst()
        active.bitmap.eraseColor(0)
        paint(before, Canvas(active.bitmap))
        record(undos.last())
        changedCels.add(active.bitmap)
        changed()
    }

    fun filter(matrix: ColorMatrix) = editLayer { b, c ->
        c.drawBitmap(b, 0f, 0f, Paint().apply { colorFilter = ColorMatrixColorFilter(matrix) })
    }

    fun blur(radius: Int) = editLayer { b, c ->
        val n = side
        val px = IntArray(n * n)
        b.getPixels(px, 0, n, 0, 0, n, n)
        val ch = Array(4) { FloatArray(n * n) }
        for (i in px.indices) {
            val a = px[i] ushr 24
            ch[0][i] = a.toFloat()
            ch[1][i] = (px[i] shr 16 and 255) * a / 255f
            ch[2][i] = (px[i] shr 8 and 255) * a / 255f
            ch[3][i] = (px[i] and 255) * a / 255f
        }
        ch.forEach { plane -> repeat(2) { boxBlur(plane, n, radius, true); boxBlur(plane, n, radius, false) } }
        for (i in px.indices) {
            val a = ch[0][i]
            val k = if (a > 0.5f) 255f / a else 0f
            px[i] = (a.toInt().coerceIn(0, 255) shl 24) or ((ch[1][i] * k).toInt().coerceIn(0, 255) shl 16) or
                ((ch[2][i] * k).toInt().coerceIn(0, 255) shl 8) or (ch[3][i] * k).toInt().coerceIn(0, 255)
        }
        val out = Bitmap.createBitmap(n, n, Bitmap.Config.ARGB_8888)
        out.setPixels(px, 0, n, 0, 0, n, n)
        c.drawBitmap(out, 0f, 0f, null)
    }

    private fun boxBlur(a: FloatArray, n: Int, r: Int, horizontal: Boolean) {
        val tmp = FloatArray(n)
        val stride = if (horizontal) 1 else n
        for (line in 0 until n) {
            val start = if (horizontal) line * n else line
            var sum = 0f
            for (k in -r..r) sum += a[start + k.coerceIn(0, n - 1) * stride]
            for (i in 0 until n) {
                tmp[i] = sum / (2 * r + 1)
                sum += a[start + (i + r + 1).coerceAtMost(n - 1) * stride] - a[start + (i - r).coerceAtLeast(0) * stride]
            }
            for (i in 0 until n) a[start + i * stride] = tmp[i]
        }
    }

    private fun stamp(kind: Brush, px: Float, py: Float, r: Float, c: Int, level: Int, set: BrushSettings) {
        val x = px + (rng.nextFloat() - 0.5f) * 4 * set.scatter * r
        val y = py + (rng.nextFloat() - 0.5f) * 4 * set.scatter * r
        if (isLine(kind)) {
            dab.shader = null
            dab.color = c
            dab.alpha = level
            strokeCanvas.save()
            strokeCanvas.rotate(set.angle, x, y)
            strokeCanvas.scale(1f, set.roundness, x, y)
            strokeCanvas.drawCircle(x, y, r, dab)
            strokeCanvas.restore()
        } else if (kind == Brush.PENCIL || kind == Brush.CRAYON || kind == Brush.CHALK) {
            val dots = when (kind) { Brush.CRAYON -> 14; Brush.CHALK -> 10; else -> 6 }
            dab.shader = null
            dab.color = c
            dab.alpha = (when (kind) { Brush.CRAYON -> 90; Brush.CHALK -> 60; else -> 110 }) * level / 255
            repeat(dots) {
                val a = rng.nextFloat() * 6.283f
                val d = sqrt(rng.nextFloat()) * r
                strokeCanvas.drawCircle(x + cos(a) * d, y + sin(a) * d, max(r * if (kind == Brush.PENCIL) 0.12f else 0.2f, 0.6f), dab)
            }
        } else {
            val water = kind == Brush.WATERCOLOR
            val solid = c or (0xFF shl 24)
            val clear = c and 0xFFFFFF
            dab.color = Color.BLACK
            dab.alpha = (if (water) 22 else 30) * level / 255
            dab.shader = RadialGradient(x, y, max(r, 1f), intArrayOf(solid, solid, clear),
                floatArrayOf(0f, set.hardness * 0.95f, 1f), Shader.TileMode.CLAMP)
            strokeCanvas.save()
            strokeCanvas.rotate(set.angle, x, y)
            strokeCanvas.scale(1f, set.roundness, x, y)
            strokeCanvas.drawCircle(x, y, r, dab)
            strokeCanvas.restore()
        }
    }

    private fun toDoc(x: Float, y: Float): FloatArray {
        view.invert(inverse)
        return floatArrayOf(x, y).also { inverse.mapPoints(it) }
    }

    private fun fill(x: Int, y: Int) {
        val flat = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
        Canvas(flat).apply { drawColor(Color.WHITE); compose(this) }
        val px = IntArray(side * side)
        flat.getPixels(px, 0, side, 0, 0, side, side)
        flat.recycle()
        val seed = px[y * side + x]
        fun near(c: Int) = abs(Color.red(c) - Color.red(seed)) + abs(Color.green(c) - Color.green(seed)) +
            abs(Color.blue(c) - Color.blue(seed)) <= 96
        val out = IntArray(px.size)
        val queue = IntArray(px.size)
        var head = 0
        var tail = 0
        queue[tail++] = y * side + x
        out[queue[0]] = color
        while (head < tail) {
            val i = queue[head++]
            fun visit(n: Int) {
                if (out[n] != 0) return
                out[n] = color // edge pixels are painted too, to cover anti-aliasing
                if (near(px[n])) queue[tail++] = n
            }
            if (i % side > 0) visit(i - 1)
            if (i % side < side - 1) visit(i + 1)
            if (i >= side) visit(i - side)
            if (i < px.size - side) visit(i + side)
        }
        stroke.setPixels(out, 0, side, 0, 0, side, side)
        dirty.set(0f, 0f, side.toFloat(), side.toFloat())
        commit()
    }

    private fun release(e: MotionEvent) {
        if (drawing) return finishStroke()
        if (!tap) return
        tap = false
        val (x, y) = toDoc(e.x, e.y).map { floor(it).toInt() }
        if (x !in 0 until cw || y !in 0 until ch) return
        if (tool == Tool.PICK) {
            val one = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
            Canvas(one).apply { drawColor(Color.WHITE); translate(-x.toFloat(), -y.toFloat()); compose(this) }
            onPick(one.getPixel(0, 0))
        } else if (tool == Tool.WAND) wand(x, y) else if (tool == Tool.POLY || tool == Tool.CURVE) addPoint(x, y) else if (writable()) fill(x, y)
    }

    private fun writable(): Boolean {
        val ok = active.visible && !active.locked
        if (!ok) toast("Layer is hidden or locked")
        return ok
    }

    private fun begin(e: MotionEvent) {
        val at = toDoc(e.x, e.y)
        if (lifted != null) {
            dragging = true
            startX = at[0]; startY = at[1]
            return
        }
        if (tool == Tool.BOX || tool == Tool.LASSO) {
            if (!writable()) return
            marking = true
            startX = at[0]; startY = at[1]
            outline.reset()
            outline.moveTo(startX, startY)
            return
        }
        tap = tool == Tool.FILL || tool == Tool.PICK || tool == Tool.WAND || tool == Tool.POLY || tool == Tool.CURVE
        if (tap || !writable()) return
        if (shaped) {
            val p = toDoc(e.x, e.y)
            startX = p[0]; startY = p[1]
            points.clear()
            stroke.eraseColor(0)
            dirty.setEmpty()
            drawing = true
            return
        }
        travelled = 0f
        length = 0f
        points.clear()
        seed = Random.nextInt()
        rng = Random(seed)
        stroke.eraseColor(0)
        dirty.setEmpty()
        drawing = true
        segment(e.x, e.y, pressureOf(e, e.pressure))
    }

    private fun pressureOf(e: MotionEvent, raw: Float) =
        if (e.getToolType(0) == MotionEvent.TOOL_TYPE_STYLUS) raw else 1f

    private fun commit() {
        drawing = false
        val r = Rect().also { dirty.roundOut(it) }
        if (!r.intersect(0, 0, side, side)) return
        undos.addLast(Patch(active, active.bitmap, r.left, r.top, Bitmap.createBitmap(active.bitmap, r.left, r.top, r.width(), r.height())))
        redos.clear()
        while (undos.size > 1 && undos.sumOf { it.pixels.byteCount.toLong() } > UNDO_LIMIT) undos.removeFirst()
        Canvas(active.bitmap).drawBitmap(stroke, 0f, 0f, compositePaint())
        record(undos.last())
        changedCels.add(undos.last().target)
        changed()
    }

    private fun swap(from: ArrayDeque<Patch>, to: ArrayDeque<Patch>) {
        place()
        if (drawing) return
        if (from.lastOrNull()?.layer?.locked == true) return toast("Unlock the layer first")
        val p = from.removeLastOrNull() ?: return
        val current = Bitmap.createBitmap(p.target, p.x, p.y, p.pixels.width, p.pixels.height)
        Canvas(p.target).drawBitmap(p.pixels, p.x.toFloat(), p.y.toFloat(), replace)
        p.pixels = current
        to.addLast(p)
        changedCels.add(p.target)
        if (from === undos) io.execute { history().firstOrNull()?.let { remove(it) } } else record(p)
        changed()
    }

    fun undo() = swap(undos, redos)
    fun redo() = swap(redos, undos)

    fun clear() {
        place()
        if (!writable()) return
        undos.addLast(Patch(active, active.bitmap, 0, 0, active.bitmap.copy(Bitmap.Config.ARGB_8888, false)))
        redos.clear()
        active.bitmap.eraseColor(0)
        record(undos.last())
        changedCels.add(active.bitmap)
        changed()
    }

    private fun gesture(e: MotionEvent, apply: Boolean) {
        val mx = (e.getX(0) + e.getX(1)) / 2
        val my = (e.getY(0) + e.getY(1)) / 2
        val dx = e.getX(1) - e.getX(0)
        val dy = e.getY(1) - e.getY(0)
        val d = max(hypot(dx, dy), 1f)
        val a = Math.toDegrees(atan2(dy, dx).toDouble()).toFloat()
        if (apply) {
            val change = Matrix().apply {
                postTranslate(-midX, -midY)
                postScale(d / span, d / span)
                postRotate(a - angle)
                postTranslate(mx, my)
            }
            val held = lifted
            if (held == null) view.postConcat(change) else {
                view.invert(inverse)
                held.matrix.postConcat(Matrix(view).apply { postConcat(change); postConcat(inverse) })
            }
        }
        midX = mx; midY = my; span = d; angle = a
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (playing) return true
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> begin(e)
            MotionEvent.ACTION_POINTER_DOWN -> { drawing = false; tap = false; marking = false; dragging = false; gesture(e, false) }
            MotionEvent.ACTION_MOVE ->
                if (e.pointerCount >= 2) gesture(e, span > 0f)
                else if (marking) {
                    val q = toDoc(e.x, e.y)
                    if (tool == Tool.LASSO) outline.lineTo(q[0], q[1]) else {
                        outline.reset()
                        outline.addRect(min(startX, q[0]), min(startY, q[1]), max(startX, q[0]), max(startY, q[1]), Path.Direction.CW)
                    }
                } else if (dragging) {
                    val q = toDoc(e.x, e.y)
                    lifted?.matrix?.postTranslate(q[0] - startX, q[1] - startY)
                    startX = q[0]; startY = q[1]
                }
                else if (drawing && shaped) shape(e.x, e.y)
                else if (drawing && ruler) rulerLine(e.x, e.y)
                else if (drawing) {
                    for (i in 0 until e.historySize)
                        segment(e.getHistoricalX(i), e.getHistoricalY(i), pressureOf(e, e.getHistoricalPressure(i)))
                    segment(e.x, e.y, pressureOf(e, e.pressure))
                }
            // Re-baseline when a third finger changes which two are tracked.
            MotionEvent.ACTION_POINTER_UP -> if (e.pointerCount > 2) span = 0f
            MotionEvent.ACTION_UP -> { dragging = false; if (marking) lift() else release(e) }
            MotionEvent.ACTION_CANCEL -> { drawing = false; marking = false; dragging = false }
        }
        invalidate()
        return true
    }
}
