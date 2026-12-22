package com.studio.draw

import android.content.Context
import android.graphics.*
import android.view.MotionEvent
import android.view.View
import android.media.MediaPlayer
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.view.ViewConfiguration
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
import java.util.IdentityHashMap
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.WeakHashMap
import java.util.concurrent.Executors
import java.io.FileOutputStream
import kotlin.math.*

private const val UNDO_LIMIT = 160L * 1024 * 1024
// Drawings held in memory at once. Others stay on disk and are loaded when needed.
private const val CEL_BUDGET = 192L * 1024 * 1024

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
    // Guide layers are seen while drawing but left out of every export.
    var guide by mutableStateOf(false)
    // A layer mask is one picture for the whole layer: opaque pixels show the layer, clear pixels hide it.
    var hasMask by mutableStateOf(false)
    var maskOn by mutableStateOf(true)
    var editMask by mutableStateOf(false)
    var mask: Bitmap? = null
    var maskId = ""
    var maskDirty = false
}

val BRUSH_BLENDS: List<Pair<String, BlendMode>> = listOf(
    "Normal" to BlendMode.SRC_OVER, "Multiply" to BlendMode.MULTIPLY, "Screen" to BlendMode.SCREEN,
    "Overlay" to BlendMode.OVERLAY, "Darken" to BlendMode.DARKEN, "Lighten" to BlendMode.LIGHTEN,
    "Color dodge" to BlendMode.COLOR_DODGE, "Color burn" to BlendMode.COLOR_BURN, "Soft light" to BlendMode.SOFT_LIGHT,
    "Hard light" to BlendMode.HARD_LIGHT, "Difference" to BlendMode.DIFFERENCE, "Add" to BlendMode.PLUS,
)
val BRUSH_TEXTURES = listOf("None", "Paper", "Canvas", "Grain", "Hatch", "Halftone")

data class BrushSettings(
    val startSize: Float = 1f, val endSize: Float = 1f, val startOpacity: Float = 1f, val endOpacity: Float = 1f,
    val startLength: Float = 0f, val endLength: Float = 0f,
    val roundness: Float = 1f, val angle: Float = 0f,
    val sizeJitter: Float = 0f, val opacityJitter: Float = 0f, val scatter: Float = 0f,
    val pressureSize: Float = 1f, val pressureOpacity: Float = 0f, val minSize: Float = 0.1f,
    val spacing: Float = 0.12f, val hardness: Float = 0.3f, val stabilizer: Float = 0f,
    // Phase 23. texture and blend are list positions stored as numbers, so they save like every other setting.
    val texture: Float = 0f, val textureStrength: Float = 0.6f, val textureScale: Float = 1f,
    val blend: Float = 0f, val tiltSize: Float = 0f, val tiltOpacity: Float = 0f,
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
    private val Layer.bitmap get() = real(cels[frame])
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
            if (!playing) player?.pause()
            else {
                if (frame == 0) player?.seekTo(audioStartMs)
                val end = audioEndMs
                if (end in 0..Int.MAX_VALUE && player?.let { it.isPlaying && it.currentPosition >= end } == true) player?.seekTo(audioStartMs)
            }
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
            if (l.visible) {
                val paint = Paint(Paint.FILTER_BITMAP_FLAG).apply { alpha = (l.opacity * 255).toInt(); blendMode = l.mode }
                val raw = l.cels[f]
                val saved = if (isStub(raw)) ids[raw]?.let { sampled(it) } else null
                if (saved != null) { c.drawBitmap(saved.first, null, saved.second, paint); saved.first.recycle() }
                else if (!isStub(raw)) c.drawBitmap(raw, 0f, 0f, paint)
            }
        }
    }

    fun show(f: Int) {
        place()
        if (drawing) return
        frame = f.coerceIn(0, frames - 1)
        if (!playing) player?.let { p -> runCatching { p.seekTo((audioStartMs + frame * 1000L / fps).toInt().coerceIn(0, p.duration.coerceAtLeast(0))) } }
        changed()
    }

    fun play() {
        place()
        playing = !playing
        direction = 1
        removeCallbacks(tick)
        if (playing) { player?.seekTo((audioStartMs + frame * 1000L / fps).toInt()); player?.start() } else player?.pause()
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

    private fun copyOf(b: Bitmap): Bitmap = real(b).copy(Bitmap.Config.ARGB_8888, true)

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
        val new = if (blank) blankCel(side) else copyOf(active.cels[frame])
        val old = active.cels[frame]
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
                    val now = l.cels[i]
                    var j = i
                    while (j < frames && l.cels[j] === now) l.cels[j++] = copy
                }
                i++
            }
        }
        show(to)
    }
    var brushSize = 16f
        set(v) { if (field != v) { field = v; invalidate() } }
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
    val audioDurationMs get() = player?.duration ?: 0
    var audioStartMs = 0
        private set
    var audioEndMs = -1
        private set
    var audioVol = 1f
        private set
    var audioWaveform: FloatArray? = null
        private set
    var quickPick = false
    var smoothZoom = false
    private val zoomPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private var longPress: Runnable? = null
    private var downPX = 0f
    private var downPY = 0f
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
    // The stabilized input points of a freehand stroke. `points` holds the smooth path drawn through them.
    private val raw = mutableListOf<FloatArray>()
    // Area (in drawing coordinates) changed since the last repaint, so only that part of the screen is redrawn.
    private val fresh = RectF()
    private val srcMode = PorterDuffXfermode(PorterDuff.Mode.SRC)
    private val matrixValues = FloatArray(9)
    private var curX = 0f
    private var curY = 0f
    private var curOn = false
    private val ringArea = Rect()
    // A hollow ring the size of the brush that inverts what is under it, so it can be seen on any color.
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.WHITE
        blendMode = BlendMode.DIFFERENCE
        strokeWidth = 1.6f * resources.displayMetrics.density
    }
    private val cursorTool get() = tool == Tool.BRUSH || tool == Tool.ERASER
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
    private val celLock = Any()
    private val live = LinkedHashMap<Bitmap, Boolean>(16, 0.75f, true)
    private val inFlight = ConcurrentHashMap<String, Int>()
    private var loadSource: File = File(root, "doc")
    private val changedCels = HashSet<Bitmap>()
    private val dir = File(root, "doc")
    private val maskDir = File(root, "masks")
    private val journal = File(root, "recovery").apply { mkdirs() }
    private val marker = File(root, "running")
    val recovered = marker.exists()

    init {
        val manifestFile = File(dir, "anim.json").takeIf { it.exists() } ?: File(File(root, "doc.old"), "anim.json").takeIf { it.exists() }
        loadSource = manifestFile?.parentFile ?: dir
        if (manifestFile == null) {
            // Brand-new project: nothing to load, and nothing wrong either.
            layers.add(Layer("Layer 1").also { it.cels.add(blankCel(side)) })
        } else runCatching {
            val json = JSONObject(manifestFile.readText())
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
                l.guide = o.optBoolean("guide")
                l.maskOn = o.optBoolean("maskOn", true)
                o.optString("mask", "").takeIf { it.isNotEmpty() }?.let { id ->
                    loadMask(id)?.let { m -> l.mask = m; l.maskId = id; l.hasMask = true }
                }
                val index = o.getJSONArray("cels")
                for (f in 0 until frames) {
                    val v = index.get(f)
                    val id = if (v is Int) "${i}_$v" else v as String
                    // Drawings are loaded from disk when first needed, so a big project opens without using much memory.
                    l.cels.add(cache.getOrPut(id) {
                        Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888).also { ids[it] = id; if (loadSource == dir) written.add(id) }
                    })
                }
                layers.add(l)
            }
        }.onFailure {
            layers.clear(); frames = 1; written.clear()
            loadFailed = true
            post { toast("Couldn't load this project (not enough memory?). It was left untouched and won't be saved over.") }
        }
        if (layers.isEmpty() && !loadFailed) layers.add(Layer("Layer 1").also { it.cels.add(blankCel(side)) })
        current = layers.lastIndex.coerceAtLeast(0)
        start()
        File(root, "audio.txt").takeIf { it.exists() }?.let {
            runCatching { setAudio(Uri.parse(it.readText()), fresh = false) }
            runCatching {
                File(root, "audio_meta.txt").takeIf { m -> m.exists() }?.readText()?.split(",")?.let { parts ->
                    audioStartMs = parts[0].toInt(); audioEndMs = parts[1].toInt(); audioVol = parts[2].toFloat()
                    player?.setVolume(audioVol, audioVol)
                }
            }
        }
    }

    // fresh = true when the user picks a new track (trim and volume reset); false when reopening a saved project.
    fun setAudio(uri: Uri?, fresh: Boolean = true) {
        player?.release()
        player = null
        audioWaveform = null
        if (fresh) { audioStartMs = 0; audioEndMs = -1; audioVol = 1f }
        val note = File(root, "audio.txt")
        val meta = File(root, "audio_meta.txt")
        val wave = File(root, "audio_wave.txt")
        if (uri == null) { note.delete(); meta.delete(); wave.delete(); audioStartMs = 0; audioEndMs = -1; audioVol = 1f; return }
        player = runCatching { MediaPlayer().apply { setDataSource(context, uri); prepare(); setVolume(audioVol, audioVol) } }.getOrNull()
        if (player == null) { toast("Couldn't open that audio"); return }
        note.writeText(uri.toString())
        if (fresh) meta.delete()
        if (wave.exists()) runCatching { audioWaveform = wave.readText().split(",").map { it.toFloat() }.toFloatArray() }
        else io.execute {
            val samples = decodePcmEnvelope(context, uri, 120)
            if (samples != null) runCatching { wave.writeText(samples.joinToString(",")) }
            post { audioWaveform = samples; changed() }
        }
    }

    // Trim and volume are kept outside the project's main save file, since they only affect one audio track.
    fun audioTrim(startMs: Int, endMs: Int) {
        audioStartMs = startMs.coerceAtLeast(0)
        audioEndMs = endMs
        runCatching { File(root, "audio_meta.txt").writeText("$audioStartMs,$audioEndMs,$audioVol") }
    }

    fun audioVolume(v: Float) {
        audioVol = v.coerceIn(0f, 1f)
        player?.setVolume(audioVol, audioVol)
        runCatching { File(root, "audio_meta.txt").writeText("$audioStartMs,$audioEndMs,$audioVol") }
    }

    // Best-effort amplitude envelope for the waveform preview. Returns null rather than crashing
    // if the device's codec or the file's format doesn't cooperate.
    private fun decodePcmEnvelope(context: Context, uri: Uri, buckets: Int): FloatArray? {
        val extractor = MediaExtractor()
        return try {
            extractor.setDataSource(context, uri, null)
            var track = -1
            var format: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val f = extractor.getTrackFormat(i)
                if (f.getString(MediaFormat.KEY_MIME).orEmpty().startsWith("audio/")) { track = i; format = f; break }
            }
            if (track < 0 || format == null) return null
            extractor.selectTrack(track)
            val durationUs = format.getLong(MediaFormat.KEY_DURATION, 0L)
            if (durationUs <= 0) return null
            val bucketUs = (durationUs / buckets).coerceAtLeast(1)
            val sums = DoubleArray(buckets)
            val counts = LongArray(buckets)
            val codec = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
            codec.configure(format, null, null, 0)
            codec.start()
            val info = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false
            var idle = 0
            while (!outputDone && idle < 300) {
                if (!inputDone) {
                    val inIndex = codec.dequeueInputBuffer(10_000)
                    if (inIndex >= 0) {
                        val buf = codec.getInputBuffer(inIndex)!!
                        val size = extractor.readSampleData(buf, 0)
                        if (size < 0) { codec.queueInputBuffer(inIndex, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); inputDone = true }
                        else { codec.queueInputBuffer(inIndex, 0, size, extractor.sampleTime, 0); extractor.advance() }
                    }
                }
                val outIndex = codec.dequeueOutputBuffer(info, 10_000)
                if (outIndex < 0) idle++ else idle = 0
                if (outIndex >= 0) {
                    if (info.size > 0) {
                        val out = codec.getOutputBuffer(outIndex)!!
                        out.position(info.offset); out.limit(info.offset + info.size)
                        val shorts = out.order(java.nio.ByteOrder.nativeOrder()).asShortBuffer()
                        val n = shorts.remaining()
                        val bucket = (info.presentationTimeUs / bucketUs).toInt().coerceIn(0, buckets - 1)
                        var sum = 0.0
                        for (i in 0 until n) sum += abs(shorts.get(i).toInt())
                        sums[bucket] += sum
                        counts[bucket] += n
                    }
                    codec.releaseOutputBuffer(outIndex, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputDone = true
                }
            }
            codec.stop(); codec.release()
            FloatArray(buckets) { i -> if (counts[i] > 0) (sums[i] / counts[i] / 32768.0).toFloat().coerceIn(0f, 1f) else 0f }
        } catch (e: Exception) { null } finally { runCatching { extractor.release() } }
    }

    private fun load(f: File): Bitmap {
        val options = BitmapFactory.Options().apply { inMutable = true; inPreferredConfig = Bitmap.Config.ARGB_8888 }
        val decoded = BitmapFactory.decodeFile(f.path, options) ?: return blankCel(side)
        if (decoded.width == side && decoded.height == side && decoded.isMutable) return decoded
        return blankCel(side).also { Canvas(it).drawBitmap(decoded, 0f, 0f, null); decoded.recycle() }
    }

    private fun loadMask(id: String): Bitmap? = runCatching {
        val f = File(maskDir, "$id.png")
        if (!f.exists()) return@runCatching null
        val options = BitmapFactory.Options().apply { inMutable = true; inPreferredConfig = Bitmap.Config.ARGB_8888 }
        val decoded = BitmapFactory.decodeFile(f.path, options) ?: return@runCatching null
        if (decoded.width == side && decoded.height == side && decoded.isMutable) decoded
        else blankCel(side).also { Canvas(it).drawBitmap(decoded, 0f, 0f, null); decoded.recycle() }
    }.getOrNull()

    // A drawing that is not in memory is a 1 x 1 stand-in that remembers its file name.
    private fun isStub(b: Bitmap) = b.width == 1 && side > 1

    private fun fileFor(id: String) = File(dir, "$id.png").takeIf { it.exists() } ?: File(loadSource, "$id.png")

    // Returns the real pixels for a drawing, loading them if needed. Every use of the stand-in is swapped for the real bitmap,
    // so drawings held across several frames stay one shared drawing.
    private fun real(b: Bitmap): Bitmap = synchronized(celLock) { realLocked(b) }

    private fun realLocked(b: Bitmap): Bitmap {
        if (!isStub(b)) { live[b] = true; return b }
        val id = ids[b] ?: return b
        val loaded = load(fileFor(id))
        ids[loaded] = id
        swapCel(b, loaded)
        live[loaded] = true
        trim(loaded)
        return loaded
    }

    private fun swapCel(old: Bitmap, new: Bitmap) {
        layers.forEach { l -> for (i in l.cels.indices) if (l.cels[i] === old) l.cels[i] = new }
    }

    // Puts saved, unused drawings back on disk when too many are in memory.
    private fun trim(keep: Bitmap) {
        var bytes = live.keys.sumOf { it.allocationByteCount.toLong() }
        if (bytes <= CEL_BUDGET) return
        val present = Collections.newSetFromMap(IdentityHashMap<Bitmap, Boolean>())
        layers.forEach { present.addAll(it.cels) }
        live.keys.filter { it !in present }.forEach { live.remove(it) }
        bytes = live.keys.sumOf { it.allocationByteCount.toLong() }
        if (bytes <= CEL_BUDGET) return
        val pinned = Collections.newSetFromMap(IdentityHashMap<Bitmap, Boolean>())
        pinned.add(keep)
        layers.forEach { l -> for (d in -(onionRange + 1)..(onionRange + 1)) l.cels.getOrNull(frame + d)?.let { pinned.add(it) } }
        undos.forEach { pinned.add(it.target) }
        redos.forEach { pinned.add(it.target) }
        lifted?.let { pinned.add(it.target) }
        for (b in live.keys.toList()) {
            if (bytes <= CEL_BUDGET) break
            if (b in pinned || b in changedCels) continue
            val id = ids[b] ?: continue
            if (inFlight.containsKey(id) || !File(dir, "$id.png").exists()) continue
            val stub = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
            ids[stub] = id
            swapCel(b, stub)
            live.remove(b)
            bytes -= b.allocationByteCount
        }
    }

    // A small picture of a drawing straight from its file, without loading all of it.
    private fun sampled(id: String): Pair<Bitmap, RectF>? {
        val f = fileFor(id)
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(f.path, bounds)
        if (bounds.outWidth <= 0) return null
        var step = 1
        while (max(bounds.outWidth, bounds.outHeight) / (step * 2) >= 192) step *= 2
        val small = BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = step }) ?: return null
        return small to RectF(0f, 0f, bounds.outWidth.toFloat(), bounds.outHeight.toFloat())
    }

    fun cel(l: Layer, f: Int): Bitmap = real(l.cels[f])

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
        val maskPending = mutableListOf<Pair<String, Bitmap>>()
        val maskIds = HashSet<String>()
        val list = JSONArray()
        layers.forEach { l ->
            val m = l.mask
            if (m != null && l.maskId.isNotEmpty()) {
                maskIds.add(l.maskId)
                if (l.maskDirty) { maskPending.add(l.maskId to m.copy(Bitmap.Config.ARGB_8888, false)); l.maskDirty = false }
            }
            list.put(JSONObject().put("name", l.name).put("visible", l.visible).put("locked", l.locked)
                .put("opacity", l.opacity.toDouble()).put("mode", l.mode.name).put("alphaLock", l.alphaLock).put("clip", l.clip)
                .put("guide", l.guide).put("maskOn", l.maskOn).put("mask", if (m != null) l.maskId else "")
                .put("cels", JSONArray(l.cels.map { cel ->
                    val id = idOf(cel)
                    if (used.add(id) && (written.add(id) || cel in changedCels)) {
                        inFlight.merge(id, 1) { a, b -> a + b }
                        pending.add(id to real(cel).copy(Bitmap.Config.ARGB_8888, false))
                    }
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
                pending.forEach { (id, b) ->
                    try { atomic(File(dir, "$id.png")) { b.compress(Bitmap.CompressFormat.PNG, 100, it) } }
                    finally { inFlight.compute(id) { _, n -> if (n == null || n <= 1) null else n - 1 } }
                }
                maskDir.mkdirs()
                maskPending.forEach { (id, b) -> atomic(File(maskDir, "$id.png")) { b.compress(Bitmap.CompressFormat.PNG, 100, it) } }
                atomic(File(dir, "anim.json")) { it.write(manifest.toByteArray()) }
                dir.listFiles()?.forEach { if (it.extension == "png" && it.nameWithoutExtension !in used) it.delete() }
                maskDir.listFiles()?.forEach { if (it.extension == "png" && it.nameWithoutExtension !in maskIds) it.delete() }
            }.onFailure { post { toast("Autosave failed. Check free storage.") } }
        }
    }

    fun close() {
        playing = false
        removeCallbacks(tick)
        save()
        if (!loadFailed) File(root, "thumb.png").outputStream().use {
            val full = Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888)
            val k = 512f / max(cw, ch)
            val first = render(0)
            Canvas(full).apply {
                drawColor(Color.WHITE)
                translate((512 - cw * k) / 2f, (512 - ch * k) / 2f)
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
            val target = real(layers.flatMap { it.cels }.first { ids[it] == o.getString("cel") })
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

    // Renders a frame leaving out the given layers, without touching their real visibility.
    fun renderExcluding(f: Int, exclude: Set<Layer>): Bitmap {
        exportExclude = exclude
        return try { render(f) } finally { exportExclude = emptySet() }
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

    private val dstOut = Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OUT) }
    private val dstIn = Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN) }
    private val maskTint = Paint().apply { colorFilter = PorterDuffColorFilter(0x99FF2D55.toInt(), PorterDuff.Mode.SRC_IN) }
    private val hiddenGhost = Paint().apply { alpha = 70 }
    private var hidingGuides = false

    private fun maskEditing() = active.editMask && active.mask != null

    // kind: 0 shows the whole layer, 1 hides it all, 2 shows only where this frame of the layer has drawing.
    fun addMask(kind: Int) {
        place()
        val l = active
        if (l.mask != null) return toast("This layer already has a mask")
        val m = try { blankCel(side) } catch (e: OutOfMemoryError) { return toast("Not enough memory for a mask") }
        when (kind) {
            0 -> m.eraseColor(Color.WHITE)
            2 -> Canvas(m).drawBitmap(l.bitmap, 0f, 0f, null)
        }
        l.mask = m
        l.maskId = UUID.randomUUID().toString()
        l.hasMask = true
        l.maskOn = true
        l.maskDirty = true
        l.editMask = kind != 2
        changed()
    }

    fun deleteMask() {
        place()
        val l = active
        val m = l.mask ?: return
        undos.removeAll { it.target === m }
        redos.removeAll { it.target === m }
        l.mask = null
        l.maskId = ""
        l.hasMask = false
        l.editMask = false
        l.maskDirty = false
        changed()
    }

    fun invertMask() {
        place()
        val l = active
        val m = l.mask ?: return
        undos.addLast(Patch(l, m, 0, 0, m.copy(Bitmap.Config.ARGB_8888, false)))
        redos.clear()
        while (undos.size > 1 && undos.sumOf { it.pixels.byteCount.toLong() } > UNDO_LIMIT) undos.removeFirst()
        val inverted = blankCel(side)
        inverted.eraseColor(Color.WHITE)
        Canvas(inverted).drawBitmap(m, 0f, 0f, dstOut)
        Canvas(m).drawBitmap(inverted, 0f, 0f, replace)
        inverted.recycle()
        record(undos.last())
        l.maskDirty = true
        changed()
    }

    var exportExclude: Set<Layer> = emptySet()

    private fun compose(canvas: Canvas, live: Boolean = false) {
        var base: Layer? = null
        layers.forEach { l ->
            val under = base
            if (!l.clip) base = l
            if (!l.visible || l in exportExclude || (l.guide && hidingGuides)) return@forEach
            val editingMask = live && l === active && l.editMask && l.mask != null
            // While a mask is being painted, the hidden part of the layer stays faintly visible.
            if (editingMask) canvas.drawBitmap(l.bitmap, 0f, 0f, hiddenGhost)
            val group = Paint().apply { alpha = (l.opacity * 255).toInt(); blendMode = l.mode }
            canvas.saveLayer(0f, 0f, side.toFloat(), side.toFloat(), group)
            canvas.drawBitmap(l.bitmap, 0f, 0f, if (smoothZoom) zoomPaint else null)
            val held = lifted
            if (live && held != null && held.target === l.bitmap) canvas.drawBitmap(held.image, held.matrix, smooth)
            if (live && drawing && l == active && !editingMask) {
                canvas.drawBitmap(stroke, 0f, 0f, compositePaint())
                if (mirror) canvas.drawBitmap(stroke, flip(), compositePaint())
                for (k in 1 until radial) canvas.drawBitmap(stroke, Matrix().apply { setRotate(360f * k / radial, cw / 2f, ch / 2f) }, compositePaint())
            }
            val mask = l.mask
            if (mask != null && l.maskOn) canvas.drawBitmap(mask, 0f, 0f, dstIn)
            if (l.clip && under != null) canvas.drawBitmap(under.bitmap, 0f, 0f, clipPaint)
            canvas.restore()
            if (live && drawing && editingMask) {
                canvas.drawBitmap(stroke, 0f, 0f, maskTint)
                if (mirror) canvas.drawBitmap(stroke, flip(), maskTint)
            }
        }
    }

    private fun ghost(canvas: Canvas, f: Int, tint: Int, level: Int) {
        if (f !in 0 until frames) return
        val paint = Paint().apply { colorFilter = PorterDuffColorFilter(tint, PorterDuff.Mode.SRC_IN); alpha = level }
        layers.forEach { if (it.visible && !it.guide && it.cels[f] !== it.bitmap) canvas.drawBitmap(real(it.cels[f]), 0f, 0f, paint) }
    }

    // Used for everything that leaves the editor, so guide layers are left out here.
    fun flatten(): Bitmap = Bitmap.createBitmap(cw, ch, Bitmap.Config.ARGB_8888).also { out ->
        val was = hidingGuides
        hidingGuides = true
        try { compose(Canvas(out)) } finally { hidingGuides = was }
    }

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
        val onMask = maskEditing()
        xfermode = when {
            eraser -> PorterDuffXfermode(PorterDuff.Mode.DST_OUT)
            active.alphaLock && !onMask -> PorterDuffXfermode(PorterDuff.Mode.SRC_ATOP)
            else -> null
        }
        val pick = settings.blend.toInt()
        if (!eraser && !onMask && !active.alphaLock && pick in 1 until BRUSH_BLENDS.size) blendMode = BRUSH_BLENDS[pick].second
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
        if (curOn && cursorTool && !playing) canvas.drawCircle(curX, curY, ringRadius(), ringPaint)
    }

    private fun ringRadius(): Float {
        view.getValues(matrixValues)
        val scale = hypot(matrixValues[Matrix.MSCALE_X], matrixValues[Matrix.MSKEW_Y])
        return max(3f, brushSize * scale / 2f)
    }

    private fun active() = if (eraser) BrushSettings() else settings

    private fun addDense(p: FloatArray) {
        val last = points.lastOrNull()
        points.add(p)
        length = line(last ?: p, p, length, null)
    }

    // Takes one input point, applies the stabilizer, and draws a smooth curve through the points so far.
    private fun segment(sx: Float, sy: Float, pressure: Float, tilt: Float = 0f) {
        val p = toDoc(sx, sy)
        val follow = 1f - active().stabilizer
        val last = raw.lastOrNull()
        val x = if (last == null) p[0] else last[0] + (p[0] - last[0]) * follow
        val y = if (last == null) p[1] else last[1] + (p[1] - last[1]) * follow
        raw.add(floatArrayOf(x, y, pressure, tilt))
        val n = raw.size
        if (n == 1) addDense(raw[0]) else if (n >= 3) curve(raw[n - 3], raw[n - 2], raw[n - 1], n == 3)
    }

    // A curve from the middle of a-b to the middle of b-c, bending toward b. Joined end to end these make a smooth line.
    private fun curve(a: FloatArray, b: FloatArray, c: FloatArray, first: Boolean) {
        val sx = if (first) a[0] else (a[0] + b[0]) / 2f
        val sy = if (first) a[1] else (a[1] + b[1]) / 2f
        val sp = if (first) a[2] else (a[2] + b[2]) / 2f
        val st = if (first) a.getOrElse(3) { 0f } else (a.getOrElse(3) { 0f } + b.getOrElse(3) { 0f }) / 2f
        val et = (b.getOrElse(3) { 0f } + c.getOrElse(3) { 0f }) / 2f
        val ex = (b[0] + c[0]) / 2f
        val ey = (b[1] + c[1]) / 2f
        val ep = (b[2] + c[2]) / 2f
        val span = hypot(b[0] - sx, b[1] - sy) + hypot(ex - b[0], ey - b[1])
        val steps = ceil(span / 3f).toInt().coerceIn(1, 48)
        for (i in 1..steps) {
            val t = i / steps.toFloat()
            val u = 1 - t
            addDense(floatArrayOf(u * u * sx + 2 * u * t * b[0] + t * t * ex, u * u * sy + 2 * u * t * b[1] + t * t * ey, sp + (ep - sp) * t, st + (et - st) * t))
        }
    }

    // On release: let the stabilized line catch up with the finger, then finish the last piece.
    private fun finishFreehand(sx: Float, sy: Float, pressure: Float, tilt: Float = 0f) {
        val target = toDoc(sx, sy)
        if (active().stabilizer > 0f) {
            var guard = 0
            while (guard++ < 40) {
                val last = raw.lastOrNull() ?: break
                if (hypot(target[0] - last[0], target[1] - last[1]) < 0.5f) break
                segment(sx, sy, pressure, tilt)
            }
        }
        val n = raw.size
        if (n == 2) addDense(raw[1]) else if (n >= 3) addDense(raw[n - 1])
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
            val lean = a.getOrElse(3) { 0f }
            w *= 1f + set.tiltSize * 2f * lean
            level *= 1f - set.tiltOpacity * 0.7f * lean
            if (!solid) {
                w *= 1 - set.sizeJitter * rng.nextFloat()
                level *= 1 - set.opacityJitter * rng.nextFloat()
            }
            if (w < 0.3f) continue
            val alpha = (255 * level).toInt().coerceIn(0, 255)
            if (solid) {
                pen.color = paint
                pen.alpha = alpha
                pen.xfermode = if (alpha < 255) srcMode else null
                pen.strokeWidth = w
                pen.strokeCap = if (kind == Brush.MARKER) Paint.Cap.SQUARE else Paint.Cap.ROUND
                pen.shader = texInk
                strokeCanvas.drawLine(x0, y0, x1, y1, pen)
                pen.shader = null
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
            fresh.union(min(x0, x1) - r, min(y0, y1) - r, max(x0, x1) + r, max(y0, y1) + r)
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
        pen.shader = null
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
    // ease 0-3 are the fixed presets; 4 is a custom cubic-bezier (CSS-style, x1 y1 x2 y2 in bezier).
    private fun easeValue(k: Float, ease: Int, bezier: FloatArray?): Float = when (ease) {
        1 -> k * k
        2 -> 1 - (1 - k) * (1 - k)
        3 -> k * k * (3 - 2 * k)
        4 -> bezier?.let { bezierEase(it, k) } ?: k
        else -> k
    }

    // Samples a cubic bezier (x1,y1)-(x2,y2) by t, then finds y for the given x=k by a short search.
    // Assumes the curve's x is monotonic in t, as every normal easing curve's is.
    private fun bezierEase(b: FloatArray, k: Float): Float {
        var t = k
        repeat(6) {
            val x = 3 * (1 - t) * (1 - t) * t * b[0] + 3 * (1 - t) * t * t * b[2] + t * t * t
            val dx = 3 * (1 - t) * (1 - t) * b[0] + 6 * (1 - t) * t * (b[2] - b[0]) + 3 * t * t * (1 - b[2])
            if (abs(dx) > 1e-4f) t -= (x - k) / dx
            t = t.coerceIn(0f, 1f)
        }
        return (3 * (1 - t) * (1 - t) * t * b[1] + 3 * (1 - t) * t * t * b[3] + t * t * t).coerceIn(0f, 1f)
    }

    // A motion path's running length at each point, for picking a position by how far along it we are.
    private fun pathLengths(path: List<FloatArray>): FloatArray {
        val out = FloatArray(path.size)
        for (i in 1 until path.size) out[i] = out[i - 1] + hypot(path[i][0] - path[i - 1][0], path[i][1] - path[i - 1][1])
        return out
    }

    private fun pointOnPath(path: List<FloatArray>, lengths: FloatArray, frac: Float): FloatArray {
        val target = lengths.last() * frac
        var i = 1
        while (i < path.size - 1 && lengths[i] < target) i++
        val segLen = (lengths[i] - lengths[i - 1]).takeIf { it > 0f } ?: 1f
        val t = ((target - lengths[i - 1]) / segLen).coerceIn(0f, 1f)
        return floatArrayOf(path[i - 1][0] + (path[i][0] - path[i - 1][0]) * t, path[i - 1][1] + (path[i][1] - path[i - 1][1]) * t)
    }

    fun tween(count: Int, dx: Float, dy: Float, turn: Float, scale: Float, endAlpha: Float, ease: Int,
              bezier: FloatArray? = null, path: List<FloatArray>? = null) {
        place()
        if (active.locked) return toast("Layer is locked")
        if (!room(count)) return
        val src = real(active.cels[frame])
        while (frame + count >= frames) { layers.forEach { it.cels.add(it.cels.last()) }; frames++ }
        val px = IntArray(side * side)
        src.getPixels(px, 0, side, 0, 0, side, side)
        var l = side; var t = side; var r = -1; var u = -1
        for (i in px.indices) if (px[i] ushr 24 != 0) { l = min(l, i % side); r = max(r, i % side); t = min(t, i / side); u = max(u, i / side) }
        val cx = if (r < 0) side / 2f else (l + r) / 2f
        val cy = if (r < 0) side / 2f else (t + u) / 2f
        val lengths = path?.takeIf { it.size >= 2 }?.let { pathLengths(it) }
        for (i in 1..count) {
            val k = i / count.toFloat()
            val e = easeValue(k, ease, bezier)
            val s = 1 + (scale - 1) * e
            val m = Matrix().apply {
                postScale(s, s, cx, cy)
                postRotate(turn * e, cx, cy)
                if (lengths != null && path != null) {
                    val p0 = path[0]
                    val p = pointOnPath(path, lengths, e)
                    postTranslate(p[0] - p0[0], p[1] - p0[1])
                } else postTranslate(dx * e, dy * e)
            }
            val paint = Paint(Paint.FILTER_BITMAP_FLAG).apply { alpha = (255 * (1 + (endAlpha - 1) * e)).toInt().coerceIn(0, 255) }
            active.cels[frame + i] = blankCel(side).also { Canvas(it).drawBitmap(src, m, paint) }
        }
        changed()
    }

    // An approximate "shape tween": cross-dissolves between the two drawings rather than
    // truly morphing their outlines, which this app has no vector shapes to morph between.
    fun shapeTween(toFrame: Int, ease: Int, bezier: FloatArray? = null) {
        place()
        if (active.locked) return toast("Layer is locked")
        val end = toFrame.coerceIn(0, frames - 1)
        if (end == frame) return toast("Pick a different frame to tween to")
        val from = real(active.cels[frame])
        val to = real(active.cels[end])
        val step = if (end > frame) 1 else -1
        val count = abs(end - frame)
        if (!room(count - 1)) return
        var i = frame + step
        var n = 1
        val fromPaint = Paint(Paint.FILTER_BITMAP_FLAG)
        val toPaint = Paint(Paint.FILTER_BITMAP_FLAG)
        while (i != end) {
            val k = n.toFloat() / count
            val e = easeValue(k, ease, bezier)
            fromPaint.alpha = (255 * (1 - e)).toInt().coerceIn(0, 255)
            toPaint.alpha = (255 * e).toInt().coerceIn(0, 255)
            active.cels[i] = blankCel(side).also { c ->
                val canvas = Canvas(c)
                canvas.drawBitmap(from, 0f, 0f, fromPaint)
                canvas.drawBitmap(to, 0f, 0f, toPaint)
            }
            i += step
            n++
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
            it.alphaLock = src.alphaLock; it.clip = src.clip; it.guide = src.guide
            src.mask?.let { m ->
                it.mask = copyOf(m); it.maskId = UUID.randomUUID().toString(); it.hasMask = true
                it.maskOn = src.maskOn; it.maskDirty = true
            }
            src.cels.toList().forEach { c -> val r = real(c); it.cels.add(copies.getOrPut(r) { copyOf(r) }) }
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
        if (lower.mask != null) return toast("Delete the mask on the layer below first")
        val upperMask = upper.mask?.takeIf { upper.maskOn }
        val done = HashMap<Pair<Bitmap, Bitmap>, Bitmap>()
        for (f in 0 until frames) {
            val a = real(lower.cels[f])
            val b = real(upper.cels[f])
            lower.cels[f] = done.getOrPut(a to b) {
                copyOf(a).also { out ->
                    if (upper.visible) {
                        val src = if (upperMask == null) b else copyOf(b).also { Canvas(it).drawBitmap(upperMask, 0f, 0f, dstIn) }
                        Canvas(out).drawBitmap(src, 0f, 0f,
                            Paint().apply { alpha = (upper.opacity * 255).toInt(); blendMode = upper.mode })
                    }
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

    // Texture: the brush color is multiplied by a tiled pattern that stays fixed to the canvas, like paper grain.
    private var texPattern: Shader? = null
    private var texInk: Shader? = null
    private var texKey = ""

    private fun prepareTexture() {
        texInk = null
        val set = active()
        val kind = set.texture.toInt()
        if (kind <= 0 || kind >= BRUSH_TEXTURES.size) { texPattern = null; texKey = ""; return }
        val key = "$kind/${(set.textureStrength * 100).toInt()}/${(set.textureScale * 10).toInt()}"
        if (key != texKey || texPattern == null) { texPattern = makePattern(kind, set.textureStrength, set.textureScale); texKey = key }
        val solid = color or (0xFF shl 24)
        texInk = ComposeShader(LinearGradient(0f, 0f, 1f, 0f, solid, solid, Shader.TileMode.CLAMP), texPattern!!, PorterDuff.Mode.DST_IN)
    }

    private fun makePattern(kind: Int, strength: Float, scale: Float): Shader {
        val n = 128
        val px = IntArray(n * n)
        val r = Random(12345)
        for (y in 0 until n) for (x in 0 until n) {
            val v = when (kind) {
                1 -> 0.35f + 0.65f * r.nextFloat()
                2 -> 0.5f + 0.5f * sin(x * 0.7854f) * sin(y * 0.7854f)
                3 -> if (r.nextFloat() < 0.5f) 0f else 1f
                4 -> if ((x + y) % 8 < 3) 0f else 1f
                else -> { val dx = (x % 8) - 3.5f; val dy = (y % 8) - 3.5f; if (dx * dx + dy * dy < 7f) 1f else 0f }
            }
            val a = (255 * (1f - strength * (1f - v))).toInt().coerceIn(0, 255)
            px[y * n + x] = (a shl 24) or 0xFFFFFF
        }
        val tile = Bitmap.createBitmap(n, n, Bitmap.Config.ARGB_8888)
        tile.setPixels(px, 0, n, 0, 0, n, n)
        return BitmapShader(tile, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT).apply {
            setLocalMatrix(Matrix().apply { setScale(scale, scale) })
        }
    }

    private fun stamp(kind: Brush, px: Float, py: Float, r: Float, c: Int, level: Int, set: BrushSettings) {
        val x = px + (rng.nextFloat() - 0.5f) * 4 * set.scatter * r
        val y = py + (rng.nextFloat() - 0.5f) * 4 * set.scatter * r
        if (isLine(kind)) {
            dab.shader = texInk
            dab.color = c
            dab.alpha = level
            strokeCanvas.save()
            strokeCanvas.rotate(set.angle, x, y)
            strokeCanvas.scale(1f, set.roundness, x, y)
            strokeCanvas.drawCircle(x, y, r, dab)
            strokeCanvas.restore()
        } else if (kind == Brush.PENCIL || kind == Brush.CRAYON || kind == Brush.CHALK) {
            val dots = when (kind) { Brush.CRAYON -> 14; Brush.CHALK -> 10; else -> 6 }
            dab.shader = texInk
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
            val ramp = RadialGradient(x, y, max(r, 1f), intArrayOf(solid, solid, clear),
                floatArrayOf(0f, set.hardness * 0.95f, 1f), Shader.TileMode.CLAMP)
            dab.shader = texPattern?.let { ComposeShader(ramp, it, PorterDuff.Mode.DST_IN) } ?: ramp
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
        if (drawing) {
            if (!shaped && !ruler) finishFreehand(e.x, e.y, pressureOf(e, e.pressure), tiltOf(e))
            return finishStroke()
        }
        if (!tap) return
        tap = false
        val (x, y) = toDoc(e.x, e.y).map { floor(it).toInt() }
        if (x !in 0 until cw || y !in 0 until ch) return
        if (tool == Tool.PICK) onPick(sampleAt(x, y))
        else if (tool == Tool.WAND) wand(x, y) else if (tool == Tool.POLY || tool == Tool.CURVE) addPoint(x, y) else if (writable()) fill(x, y)
    }

    private fun sampleAt(x: Int, y: Int): Int {
        val one = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
        Canvas(one).apply { drawColor(Color.WHITE); translate(-x.toFloat(), -y.toFloat()); compose(this) }
        return one.getPixel(0, 0)
    }

    private fun cancelQuickPick() { longPress?.let { removeCallbacks(it) }; longPress = null }

    private fun scheduleQuickPick(px: Float, py: Float) {
        if (!quickPick || lifted != null || (tool != Tool.BRUSH && tool != Tool.ERASER)) return
        downPX = px; downPY = py
        val r = Runnable {
            longPress = null
            if (!drawing) return@Runnable
            drawing = false
            tap = false
            val (x, y) = toDoc(downPX, downPY).map { floor(it).toInt() }
            if (x in 0 until cw && y in 0 until ch) onPick(sampleAt(x, y))
            invalidate()
        }
        longPress = r
        postDelayed(r, ViewConfiguration.getLongPressTimeout().toLong())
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
            raw.clear()
            stroke.eraseColor(0)
            dirty.setEmpty()
            drawing = true
            return
        }
        travelled = 0f
        length = 0f
        points.clear()
        raw.clear()
        seed = Random.nextInt()
        rng = Random(seed)
        stroke.eraseColor(0)
        dirty.setEmpty()
        drawing = true
        prepareTexture()
        segment(e.x, e.y, pressureOf(e, e.pressure), tiltOf(e))
    }

    private fun pressureOf(e: MotionEvent, raw: Float) =
        if (e.getToolType(0) == MotionEvent.TOOL_TYPE_STYLUS) raw else 1f

    // 0 when the pen stands upright, 1 when it lies flat. Fingers and mice always give 0.
    private fun tiltOf(e: MotionEvent, history: Int = -1): Float {
        if (e.getToolType(0) != MotionEvent.TOOL_TYPE_STYLUS) return 0f
        val angle = if (history < 0) e.getAxisValue(MotionEvent.AXIS_TILT) else e.getHistoricalAxisValue(MotionEvent.AXIS_TILT, history)
        return (angle / 1.5708f).coerceIn(0f, 1f)
    }

    private fun commit() {
        drawing = false
        val r = Rect().also { dirty.roundOut(it) }
        if (!r.intersect(0, 0, side, side)) return
        val target = if (maskEditing()) active.mask!! else active.bitmap
        undos.addLast(Patch(active, target, r.left, r.top, Bitmap.createBitmap(target, r.left, r.top, r.width(), r.height())))
        redos.clear()
        while (undos.size > 1 && undos.sumOf { it.pixels.byteCount.toLong() } > UNDO_LIMIT) undos.removeFirst()
        Canvas(target).drawBitmap(stroke, 0f, 0f, compositePaint())
        if (target === active.mask) active.maskDirty = true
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
        if (p.target === p.layer.mask) p.layer.maskDirty = true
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
        val oldRing = Rect(ringArea)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { curOn = cursorTool; curX = e.x; curY = e.y; begin(e); scheduleQuickPick(e.x, e.y) }
            MotionEvent.ACTION_POINTER_DOWN -> { curOn = false; drawing = false; tap = false; marking = false; dragging = false; cancelQuickPick(); gesture(e, false) }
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
                    if (longPress != null && hypot(e.x - downPX, e.y - downPY) > ViewConfiguration.get(context).scaledTouchSlop) cancelQuickPick()
                    for (i in 0 until e.historySize)
                        segment(e.getHistoricalX(i), e.getHistoricalY(i), pressureOf(e, e.getHistoricalPressure(i)), tiltOf(e, i))
                    segment(e.x, e.y, pressureOf(e, e.pressure), tiltOf(e))
                    curX = e.x; curY = e.y
                }
            // Re-baseline when a third finger changes which two are tracked.
            MotionEvent.ACTION_POINTER_UP -> if (e.pointerCount > 2) span = 0f
            MotionEvent.ACTION_UP -> { curOn = false; dragging = false; cancelQuickPick(); if (marking) lift() else release(e) }
            MotionEvent.ACTION_CANCEL -> { curOn = false; drawing = false; marking = false; dragging = false; cancelQuickPick() }
        }
        val partial = e.actionMasked == MotionEvent.ACTION_MOVE && drawing && !shaped && !ruler && cursorTool && !fresh.isEmpty
        if (curOn && cursorTool) {
            val r = ringRadius() + 4f
            ringArea.set((curX - r).toInt(), (curY - r).toInt(), (curX + r).toInt() + 1, (curY + r).toInt() + 1)
        } else ringArea.setEmpty()
        if (partial) {
            val box = RectF(fresh)
            view.mapRect(box)
            val area = Rect()
            box.roundOut(area)
            area.union(oldRing)
            area.union(ringArea)
            area.inset(-4, -4)
            invalidate(area)
        } else invalidate()
        fresh.setEmpty()
        return true
    }
}
