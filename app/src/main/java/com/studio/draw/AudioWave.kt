package com.studio.draw

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.max

// Decodes an audio file and returns the loudest sample in each of `buckets` equal slices, 0..1. Null if it can't be decoded.
object AudioWave {
    fun peaks(context: Context, uri: Uri, buckets: Int): FloatArray? = runCatching {
        val extractor = MediaExtractor()
        extractor.setDataSource(context, uri, null)
        var track = -1
        for (i in 0 until extractor.trackCount) {
            if (extractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true) { track = i; break }
        }
        if (track < 0) { extractor.release(); return@runCatching null }
        extractor.selectTrack(track)
        val format = extractor.getTrackFormat(track)
        val durationUs = if (format.containsKey(MediaFormat.KEY_DURATION)) format.getLong(MediaFormat.KEY_DURATION) else 0L
        if (durationUs <= 0L) { extractor.release(); return@runCatching null }
        val codec = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
        codec.configure(format, null, null, 0)
        codec.start()
        val out = FloatArray(buckets)
        val info = MediaCodec.BufferInfo()
        var inputDone = false
        var outputDone = false
        val started = System.currentTimeMillis()
        while (!outputDone && System.currentTimeMillis() - started < 30_000) {
            if (!inputDone) {
                val i = codec.dequeueInputBuffer(5_000)
                if (i >= 0) {
                    val buf = codec.getInputBuffer(i)!!
                    val n = extractor.readSampleData(buf, 0)
                    if (n < 0) {
                        codec.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        inputDone = true
                    } else {
                        codec.queueInputBuffer(i, 0, n, extractor.sampleTime, 0)
                        extractor.advance()
                    }
                }
            }
            val o = codec.dequeueOutputBuffer(info, 5_000)
            if (o >= 0) {
                if (info.size > 0) {
                    val shorts = codec.getOutputBuffer(o)!!.order(ByteOrder.nativeOrder()).asShortBuffer()
                    val bucket = (info.presentationTimeUs * buckets / durationUs).toInt().coerceIn(0, buckets - 1)
                    var peak = 0
                    while (shorts.hasRemaining()) peak = max(peak, abs(shorts.get().toInt()))
                    out[bucket] = max(out[bucket], peak / 32768f)
                }
                codec.releaseOutputBuffer(o, false)
                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputDone = true
            }
        }
        codec.stop()
        codec.release()
        extractor.release()
        val top = out.maxOrNull() ?: 0f
        if (top > 0f) for (i in out.indices) out[i] = out[i] / top
        out
    }.getOrNull()
}
