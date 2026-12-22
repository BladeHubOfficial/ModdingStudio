package com.studio.draw

import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject

data class Palette(val name: String, val colors: List<Int>)

private val STARTER = listOf(0xFF000000, 0xFFFFFFFF, 0xFFE53935, 0xFFFB8C00, 0xFFFDD835, 0xFF43A047,
    0xFF00ACC1, 0xFF1E88E5, 0xFF8E24AA, 0xFFEC407A, 0xFF6D4C41, 0xFF9E9E9E).map { it.toInt() }

// Palettes are always at least one long, so the color dialog never has to handle "none".
fun loadPalettes(p: SharedPreferences): List<Palette> {
    val list = runCatching {
        val a = JSONArray(p.getString("palettes", "[]"))
        List(a.length()) { i ->
            val o = a.getJSONObject(i)
            val c = o.getJSONArray("colors")
            Palette(o.getString("name"), List(c.length()) { k -> c.getInt(k) })
        }
    }.getOrDefault(emptyList())
    return list.ifEmpty { listOf(Palette("Basic", STARTER)) }
}

fun savePalettes(p: SharedPreferences, list: List<Palette>) {
    val a = JSONArray()
    list.forEach { pal -> a.put(JSONObject().put("name", pal.name).put("colors", JSONArray(pal.colors))) }
    p.edit().putString("palettes", a.toString()).apply()
}
