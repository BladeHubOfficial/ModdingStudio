package com.studio.draw

import android.content.SharedPreferences
import android.graphics.Bitmap
import com.google.zxing.*
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.util.zip.Inflater

data class Preset(val name: String, val base: Brush, val size: Float, val alpha: Float, val settings: BrushSettings, val note: String = "")

fun loadPresets(p: SharedPreferences): List<Preset> = JSONArray(p.getString("custom2", "[]")).let { a ->
    List(a.length()) { i ->
        val o = a.getJSONObject(i)
        Preset(o.getString("name"), Brush.valueOf(o.getString("base")), o.getDouble("size").toFloat(),
            o.getDouble("alpha").toFloat(), settingsFrom(o.getJSONObject("settings")))
    }
}

fun savePresets(p: SharedPreferences, list: List<Preset>) {
    val a = JSONArray()
    list.forEach {
        a.put(JSONObject().put("name", it.name).put("base", it.base.name).put("size", it.size.toDouble())
            .put("alpha", it.alpha.toDouble()).put("settings", settingsJson(it.settings)))
    }
    p.edit().putString("custom2", a.toString()).apply()
}

// Reads the few fields of ibisPaint's IPBZ brush data that community research has mapped.
fun importQr(image: Bitmap): Preset {
    val px = IntArray(image.width * image.height)
    image.getPixels(px, 0, image.width, 0, 0, image.width, image.height)
    val source = RGBLuminanceSource(image.width, image.height, px)
    val result = QRCodeReader().decode(BinaryBitmap(HybridBinarizer(source)), mapOf(DecodeHintType.TRY_HARDER to true))
    val joined = ByteArrayOutputStream()
    (result.resultMetadata?.get(ResultMetadataType.BYTE_SEGMENTS) as? List<*>)?.forEach { joined.write(it as ByteArray) }
    val raw = joined.toByteArray()
    require(raw.size > 8 && String(raw, 0, 4) == "IPBZ") { "Not an ibisPaint brush code" }
    val inflater = Inflater(true)
    inflater.setInput(raw, 8, raw.size - 8)
    val out = ByteArrayOutputStream()
    val buffer = ByteArray(4096)
    while (!inflater.finished() && out.size() < 1_000_000) {
        val n = inflater.inflate(buffer)
        if (n == 0) break
        out.write(buffer, 0, n)
    }
    inflater.end()
    val data = ByteBuffer.wrap(out.toByteArray())
    require(data.capacity() >= 0xC6) { "Unsupported brush version" }
    val size = data.getFloat(0x14)
    val alpha = data.getFloat(0x24)
    require(size > 0f && size <= 2000f && alpha in 0f..1f) { "Unsupported brush version" }
    val length = data.getShort(0xC4).toInt() and 0xFFFF
    val name = if (length in 1..64 && 0xC6 + length <= data.capacity()) String(data.array(), 0xC6, length) else "ibis brush"
    val minimum = data.getFloat(0x98).let { if (it > 0f && it <= size) it / size else 0.1f }
    val ratio = data.getFloat(0x1C)
    val start = if (ratio in 0.01f..0.99f) ratio else 1f
    val low = minimum.coerceIn(0.05f, 1f)
    val note = "size ${size.toInt()} px, opacity ${(alpha * 100).toInt()}%, minimum size ${(low * 100).toInt()}%" +
        (if (start < 1f) ", start thickness ${(start * 100).toInt()}%" else "") +
        ". Textures, brush shape and pressure curves can't be read from ibisPaint codes yet."
    return Preset(name, Brush.PEN, size.coerceIn(1f, 200f), alpha.coerceIn(0.05f, 1f),
        BrushSettings(startSize = start, startLength = if (start < 1f) 80f else 0f, minSize = low), note)
}
