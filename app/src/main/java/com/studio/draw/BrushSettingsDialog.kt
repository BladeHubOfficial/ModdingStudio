package com.studio.draw

import android.content.SharedPreferences
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

fun loadBrush(p: SharedPreferences, b: Brush): BrushSettings {
    val d = BrushSettings(hardness = if (b == Brush.WATERCOLOR) 0.75f else 0f)
    fun get(key: String, value: Float) = p.getFloat("${b.name}.$key", value)
    return BrushSettings(get("ss", d.startSize), get("sl", d.startLength), get("es", d.endSize), get("el", d.endLength),
        get("min", d.minSize), get("sp", d.spacing), get("h", d.hardness), get("st", d.stabilizer))
}

fun saveBrush(p: SharedPreferences, b: Brush, s: BrushSettings) {
    val e = p.edit()
    listOf("ss" to s.startSize, "sl" to s.startLength, "es" to s.endSize, "el" to s.endLength, "min" to s.minSize,
        "sp" to s.spacing, "h" to s.hardness, "st" to s.stabilizer).forEach { e.putFloat("${b.name}.${it.first}", it.second) }
    e.apply()
}

@Composable
private fun Setting(label: String, value: Float, range: ClosedFloatingPointRange<Float>, set: (Float) -> Unit) {
    Text(label)
    Slider(value, set, valueRange = range)
}

@Composable
fun BrushDialog(name: String, s: BrushSettings, set: (BrushSettings) -> Unit, close: () -> Unit) {
    AlertDialog(onDismissRequest = close, title = { Text("$name settings") },
        confirmButton = { TextButton(close) { Text("Done") } },
        dismissButton = { TextButton({ set(BrushSettings()) }) { Text("Reset") } },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Setting("Start size ${(s.startSize * 100).toInt()}%", s.startSize, 0f..2f) { set(s.copy(startSize = it)) }
                Setting("Start length ${s.startLength.toInt()} px", s.startLength, 0f..300f) { set(s.copy(startLength = it)) }
                Setting("End size ${(s.endSize * 100).toInt()}%", s.endSize, 0f..2f) { set(s.copy(endSize = it)) }
                Setting("End length ${s.endLength.toInt()} px", s.endLength, 0f..300f) { set(s.copy(endLength = it)) }
                Setting("Stabilizer ${(s.stabilizer * 100).toInt()}%", s.stabilizer, 0f..0.95f) { set(s.copy(stabilizer = it)) }
                Setting("Minimum pressure size ${(s.minSize * 100).toInt()}%", s.minSize, 0.05f..1f) { set(s.copy(minSize = it)) }
                Setting("Spacing ${(s.spacing * 100).toInt()}% (pencil, airbrush, watercolor)", s.spacing, 0.05f..1f) { set(s.copy(spacing = it)) }
                Setting("Hardness ${(s.hardness * 100).toInt()}% (airbrush, watercolor)", s.hardness, 0f..1f) { set(s.copy(hardness = it)) }
            }
        })
}
