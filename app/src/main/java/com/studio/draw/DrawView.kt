package com.studio.draw

import android.content.Context
import android.graphics.*
import android.view.MotionEvent
import android.view.View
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

private const val SIZE = 1024
private const val MAX_CELS = 80
private const val UNDO_LIMIT = 160L * 1024 * 1024

enum class Tool { BRUSH, ERASER, FILL, PICK }
enum class Brush(val label: String) { PEN("Pen"), DIP("Dip pen"), PENCIL("Pencil"), MARKER("Marker"), AIR("Airbrush"), WATERCOLOR("Watercolor") }

private fun blankCel() = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888)

class Layer(val name: String) {
    // One entry per frame. A held frame repeats the same bitmap.
    val cels = mutableListOf<Bitmap>()
    var visible = true
    var locked = false
    var opacity = 1f
    var mode = BlendMode.SRC_OVER
}

class DrawView(context: Context) : View(context) {
    var tool = Tool.BRUSH
    var brush = Brush.PEN
    val layers = mutableListOf<Layer>()
    var current = 0
    var onPick: (Int) -> Unit = {}
    private val eraser get() = tool == Tool.ERASER
    private val active get() = layers[current]
    var frames = 1
    var frame = 0
    var fps = 12
    var loop = true
    var onion = true
    var playing = false
    var onChange: () -> Unit = {}
    var edits = 0
    private val Layer.bitmap get() = cels[frame]
    private val tick = object : Runnable {
        override fun run() {
            if (!playing) return
            if (frame == frames - 1 && !loop) playing = false else {
                frame = (frame + 1) % frames
                postDelayed(this, 1000L / fps)
            }
            changed()
        }
    }

    fun changed() { if (!playing) { edits++; persist() }; invalidate(); onChange() }

    fun addFrame() {
        if (!room(1)) return
        addHold()
        if (!active.locked) key(true)
    }

    fun thumbnail(f: Int): Bitmap = Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888).also { out ->
        val c = Canvas(out)
        c.drawColor(Color.WHITE)
        c.scale(96f / SIZE, 96f / SIZE)
        layers.forEach { l ->
            if (l.visible) c.drawBitmap(l.cels[f], 0f, 0f,
                Paint(Paint.FILTER_BITMAP_FLAG).apply { alpha = (l.opacity * 255).toInt(); blendMode = l.mode })
        }
    }

    fun show(f: Int) {
        if (drawing) return
        frame = f.coerceIn(0, frames - 1)
        changed()
    }

    fun play() {
        playing = !playing
        removeCallbacks(tick)
        if (playing) {
            if (frame == frames - 1) frame = 0
            postDelayed(tick, 1000L / fps)
        }
        changed()
    }

    fun isKey(f: Int) = f == 0 || active.cels[f] !== active.cels[f - 1]

    private fun room(extra: Int): Boolean {
        val ok = layers.sumOf { it.cels.distinct().size } + extra <= MAX_CELS
        if (!ok) toast("Drawing limit reached ($MAX_CELS)")
        return ok
    }

    private fun copyOf(b: Bitmap) = b.copy(Bitmap.Config.ARGB_8888, true)

    fun addHold() {
        layers.forEach { it.cels.add(frame + 1, it.cels[frame]) }
        frames++
        show(frame + 1)
    }

    fun duplicateFrame() {
        if (!room(layers.size)) return
        layers.forEach { it.cels.add(frame + 1, copyOf(it.cels[frame])) }
        frames++
        show(frame + 1)
    }

    fun deleteFrame() {
        if (frames == 1) return toast("An animation needs one frame")
        layers.forEach { it.cels.removeAt(frame) }
        frames--
        show(frame)
    }

    fun key(blank: Boolean) {
        if (active.locked) return toast("Layer is locked")
        if (!room(1)) return
        val old = active.cels[frame]
        val new = if (blank) blankCel() else copyOf(old)
        var i = frame
        while (i < frames && active.cels[i] === old) active.cels[i++] = new
        changed()
    }

    fun moveFrame(by: Int) {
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

    private val root = context.filesDir
    private val stroke = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888)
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
            val list = json.getJSONArray("layers")
            val cache = mutableMapOf<String, Bitmap>()
            for (i in 0 until list.length()) {
                val o = list.getJSONObject(i)
                val l = Layer(o.getString("name"))
                l.visible = o.getBoolean("visible")
                l.locked = o.getBoolean("locked")
                l.opacity = o.getDouble("opacity").toFloat()
                l.mode = BlendMode.valueOf(o.getString("mode"))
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
        }.onFailure { layers.clear(); frames = 1; written.clear() }
        if (layers.isEmpty()) layers.add(Layer("Layer 1").also { it.cels.add(blankCel()) })
        current = layers.lastIndex
        start()
    }

    private fun load(f: File) = blankCel().also { cel ->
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
        val used = HashSet<String>()
        val pending = mutableListOf<Pair<String, Bitmap>>()
        val list = JSONArray()
        layers.forEach { l ->
            list.put(JSONObject().put("name", l.name).put("visible", l.visible).put("locked", l.locked)
                .put("opacity", l.opacity.toDouble()).put("mode", l.mode.name)
                .put("cels", JSONArray(l.cels.map { cel ->
                    val id = idOf(cel)
                    if (used.add(id) && (written.add(id) || cel in changedCels))
                        pending.add(id to cel.copy(Bitmap.Config.ARGB_8888, false))
                    id
                })))
        }
        changedCels.clear()
        written.retainAll(used)
        val manifest = JSONObject().put("frames", frames).put("fps", fps).put("layers", list).toString()
        io.execute {
            runCatching {
                dir.mkdirs()
                pending.forEach { (id, b) -> atomic(File(dir, "$id.png")) { b.compress(Bitmap.CompressFormat.PNG, 100, it) } }
                atomic(File(dir, "anim.json")) { it.write(manifest.toByteArray()) }
                dir.listFiles()?.forEach { if (it.extension == "png" && it.nameWithoutExtension !in used) it.delete() }
            }.onFailure { post { toast("Autosave failed. Check free storage.") } }
        }
    }

    fun start() { marker.writeText("1") }

    fun save() {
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
        if (layers.size >= 10) return toast("Layer limit is 10")
        var n = layers.size + 1
        while (layers.any { it.name == "Layer $n" }) n++
        if (!room(1)) return
        val blank = blankCel()
        layers.add(++current, Layer("Layer $n").also { l -> repeat(frames) { l.cels.add(blank) } })
        invalidate()
    }

    fun deleteLayer() {
        if (layers.size == 1 || active.locked) return toast("Can't delete a locked or only layer")
        val gone = layers.removeAt(current)
        undos.removeAll { it.layer == gone }
        redos.removeAll { it.layer == gone }
        current = current.coerceAtMost(layers.lastIndex)
        invalidate()
    }

    fun moveLayer(by: Int) {
        val to = current + by
        if (to !in layers.indices) return
        layers.add(to, layers.removeAt(current))
        current = to
        invalidate()
    }

    private fun toast(text: String) = Toast.makeText(context, text, Toast.LENGTH_SHORT).show()

    private fun compose(canvas: Canvas, live: Boolean = false) {
        layers.forEach { l ->
            if (!l.visible) return@forEach
            val group = Paint().apply { alpha = (l.opacity * 255).toInt(); blendMode = l.mode }
            if (live && drawing && l == active) {
                canvas.saveLayer(0f, 0f, SIZE.toFloat(), SIZE.toFloat(), group)
                canvas.drawBitmap(l.bitmap, 0f, 0f, null)
                canvas.drawBitmap(stroke, 0f, 0f, compositePaint())
                canvas.restore()
            } else canvas.drawBitmap(l.bitmap, 0f, 0f, group)
        }
    }

    private fun ghost(canvas: Canvas, f: Int, tint: Int) {
        if (f !in 0 until frames) return
        val paint = Paint().apply { colorFilter = PorterDuffColorFilter(tint, PorterDuff.Mode.SRC_IN); alpha = 70 }
        layers.forEach { if (it.visible && it.cels[f] !== it.bitmap) canvas.drawBitmap(it.cels[f], 0f, 0f, paint) }
    }

    fun flatten(): Bitmap = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888).also { compose(Canvas(it)) }

    fun fit() {
        if (width == 0 || height == 0) return
        val s = min(width, height) / SIZE.toFloat() * 0.95f
        view.setScale(s, s)
        view.postTranslate((width - SIZE * s) / 2, (height - SIZE * s) / 2)
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        if (w != oldw) fit()
    }

    private fun compositePaint() = composite.apply {
        alpha = (brushAlpha * 255).toInt()
        xfermode = if (eraser) PorterDuffXfermode(PorterDuff.Mode.DST_OUT) else null
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(Color.rgb(38, 40, 46))
        canvas.save()
        canvas.concat(view)
        canvas.clipRect(0, 0, SIZE, SIZE)
        canvas.drawRect(0f, 0f, SIZE.toFloat(), SIZE.toFloat(), paper)
        if (onion && !playing) {
            ghost(canvas, frame - 1, Color.RED)
            ghost(canvas, frame + 1, Color.GREEN)
        }
        compose(canvas, true)
        canvas.restore()
    }

    private fun segment(sx: Float, sy: Float, pressure: Float) {
        val p = floatArrayOf(sx, sy)
        view.invert(inverse)
        inverse.mapPoints(p)
        val kind = if (eraser) Brush.PEN else brush
        val force = pressure.coerceIn(0.1f, 1f)
        val w = brushSize * if (kind == Brush.DIP) force * force else force
        val paint = if (eraser) Color.BLACK else color
        val dx = p[0] - lastX
        val dy = p[1] - lastY
        if (kind == Brush.PEN || kind == Brush.DIP || kind == Brush.MARKER) {
            pen.color = paint
            pen.strokeWidth = w
            pen.strokeCap = if (kind == Brush.MARKER) Paint.Cap.SQUARE else Paint.Cap.ROUND
            strokeCanvas.drawLine(lastX, lastY, p[0], p[1], pen)
        } else {
            val length = hypot(dx, dy)
            val step = max(w * 0.12f, 1f)
            var at = step - travelled
            while (at <= length) {
                stamp(kind, lastX + dx * at / length, lastY + dy * at / length, w / 2, paint)
                at += step
            }
            travelled = (travelled + length) % step
        }
        val r = w / 2 + 2
        dirty.union(min(lastX, p[0]) - r, min(lastY, p[1]) - r, max(lastX, p[0]) + r, max(lastY, p[1]) + r)
        lastX = p[0]; lastY = p[1]
    }

    private fun stamp(kind: Brush, x: Float, y: Float, r: Float, c: Int) {
        if (kind == Brush.PENCIL) {
            dab.shader = null
            dab.color = c
            dab.alpha = 110
            repeat(6) {
                val a = Random.nextFloat() * 6.283f
                val d = sqrt(Random.nextFloat()) * r
                strokeCanvas.drawCircle(x + cos(a) * d, y + sin(a) * d, max(r * 0.12f, 0.6f), dab)
            }
        } else {
            val water = kind == Brush.WATERCOLOR
            val solid = c or (0xFF shl 24)
            val clear = c and 0xFFFFFF
            dab.color = Color.BLACK
            dab.alpha = if (water) 22 else 30
            dab.shader = RadialGradient(x, y, max(r, 1f), intArrayOf(solid, solid, clear),
                floatArrayOf(0f, if (water) 0.75f else 0f, 1f), Shader.TileMode.CLAMP)
            strokeCanvas.drawCircle(x, y, r, dab)
        }
    }

    private fun toDoc(x: Float, y: Float): FloatArray {
        view.invert(inverse)
        return floatArrayOf(x, y).also { inverse.mapPoints(it) }
    }

    private fun fill(x: Int, y: Int) {
        val flat = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888)
        Canvas(flat).apply { drawColor(Color.WHITE); compose(this) }
        val px = IntArray(SIZE * SIZE)
        flat.getPixels(px, 0, SIZE, 0, 0, SIZE, SIZE)
        flat.recycle()
        val seed = px[y * SIZE + x]
        fun near(c: Int) = abs(Color.red(c) - Color.red(seed)) + abs(Color.green(c) - Color.green(seed)) +
            abs(Color.blue(c) - Color.blue(seed)) <= 96
        val out = IntArray(px.size)
        val queue = IntArray(px.size)
        var head = 0
        var tail = 0
        queue[tail++] = y * SIZE + x
        out[queue[0]] = color
        while (head < tail) {
            val i = queue[head++]
            fun visit(n: Int) {
                if (out[n] != 0) return
                out[n] = color // edge pixels are painted too, to cover anti-aliasing
                if (near(px[n])) queue[tail++] = n
            }
            if (i % SIZE > 0) visit(i - 1)
            if (i % SIZE < SIZE - 1) visit(i + 1)
            if (i >= SIZE) visit(i - SIZE)
            if (i < px.size - SIZE) visit(i + SIZE)
        }
        stroke.setPixels(out, 0, SIZE, 0, 0, SIZE, SIZE)
        dirty.set(0f, 0f, SIZE.toFloat(), SIZE.toFloat())
        commit()
    }

    private fun release(e: MotionEvent) {
        if (drawing) return commit()
        if (!tap) return
        tap = false
        val (x, y) = toDoc(e.x, e.y).map { floor(it).toInt() }
        if (x !in 0 until SIZE || y !in 0 until SIZE) return
        if (tool == Tool.PICK) {
            val one = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
            Canvas(one).apply { drawColor(Color.WHITE); translate(-x.toFloat(), -y.toFloat()); compose(this) }
            onPick(one.getPixel(0, 0))
        } else if (writable()) fill(x, y)
    }

    private fun writable(): Boolean {
        val ok = active.visible && !active.locked
        if (!ok) toast("Layer is hidden or locked")
        return ok
    }

    private fun begin(e: MotionEvent) {
        tap = tool == Tool.FILL || tool == Tool.PICK
        if (tap || !writable()) return
        travelled = 0f
        val p = floatArrayOf(e.x, e.y)
        view.invert(inverse)
        inverse.mapPoints(p)
        lastX = p[0]; lastY = p[1]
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
        if (!r.intersect(0, 0, SIZE, SIZE)) return
        undos.addLast(Patch(active, active.bitmap, r.left, r.top, Bitmap.createBitmap(active.bitmap, r.left, r.top, r.width(), r.height())))
        redos.clear()
        while (undos.size > 1 && undos.sumOf { it.pixels.byteCount.toLong() } > UNDO_LIMIT) undos.removeFirst()
        Canvas(active.bitmap).drawBitmap(stroke, 0f, 0f, compositePaint())
        record(undos.last())
        changedCels.add(undos.last().target)
        changed()
    }

    private fun swap(from: ArrayDeque<Patch>, to: ArrayDeque<Patch>) {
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
            view.postTranslate(-midX, -midY)
            view.postScale(d / span, d / span)
            view.postRotate(a - angle)
            view.postTranslate(mx, my)
        }
        midX = mx; midY = my; span = d; angle = a
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (playing) return true
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> begin(e)
            MotionEvent.ACTION_POINTER_DOWN -> { drawing = false; tap = false; gesture(e, false) }
            MotionEvent.ACTION_MOVE ->
                if (e.pointerCount >= 2) gesture(e, span > 0f)
                else if (drawing) {
                    for (i in 0 until e.historySize)
                        segment(e.getHistoricalX(i), e.getHistoricalY(i), pressureOf(e, e.getHistoricalPressure(i)))
                    segment(e.x, e.y, pressureOf(e, e.pressure))
                }
            // Re-baseline when a third finger changes which two are tracked.
            MotionEvent.ACTION_POINTER_UP -> if (e.pointerCount > 2) span = 0f
            MotionEvent.ACTION_UP -> release(e)
            MotionEvent.ACTION_CANCEL -> drawing = false
        }
        invalidate()
        return true
    }
}
