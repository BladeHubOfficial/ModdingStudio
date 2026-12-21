package com.studio.draw

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private fun clock(ms: Int): String = "%d:%02d.%d".format(ms / 60000, ms / 1000 % 60, ms / 100 % 10)

// Waveform of the audio track with trim start/end, volume and a scrub slider that plays a short snippet.
@Composable
fun AudioDialog(draw: DrawView, close: () -> Unit) {
    val context = LocalContext.current
    val length = draw.audioLengthMs.coerceAtLeast(1)
    var start by remember { mutableFloatStateOf(draw.audioStartMs.toFloat()) }
    var end by remember { mutableFloatStateOf(if (draw.audioEndMs > 0) draw.audioEndMs.toFloat() else length.toFloat()) }
    var volume by remember { mutableFloatStateOf(draw.audioVolume) }
    var scrub by remember { mutableFloatStateOf(draw.audioStartMs.toFloat()) }
    var peaks by remember { mutableStateOf<FloatArray?>(null) }
    var loading by remember { mutableStateOf(true) }
    LaunchedEffect(draw.audioUri) {
        val uri = draw.audioUri
        peaks = if (uri == null) null else withContext(Dispatchers.IO) { AudioWave.peaks(context, uri, 240) }
        loading = false
    }
    fun save() {
        draw.audioStartMs = start.toInt()
        draw.audioEndMs = if (end.toInt() >= length - 50) 0 else end.toInt()
        draw.audioVolume = volume
        draw.saveAudioSettings()
    }
    val wave = MaterialTheme.colorScheme.primary
    val dim = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.25f)
    val head = MaterialTheme.colorScheme.error
    AlertDialog(onDismissRequest = { save(); close() }, title = { Text("Audio track") },
        confirmButton = { TextButton({ save(); close() }) { Text("Done") } },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Canvas(Modifier.fillMaxWidth().height(90.dp)) {
                    val w = size.width
                    val h = size.height
                    val p = peaks
                    val a = start / length * w
                    val b = end / length * w
                    if (p == null) {
                        drawRect(dim, Offset(a, h / 2 - 1f), Size(b - a, 2f))
                    } else {
                        val bar = w / p.size
                        for (i in p.indices) {
                            val x = i * bar
                            val inside = x + bar >= a && x <= b
                            val bh = (p[i] * h).coerceAtLeast(2f)
                            drawRect(if (inside) wave else dim, Offset(x, (h - bh) / 2f), Size(bar * 0.8f, bh))
                        }
                    }
                    val s = scrub / length * w
                    drawRect(head, Offset(s - 1.5f, 0f), Size(3f, h))
                }
                if (loading) Text("Drawing waveform…", style = MaterialTheme.typography.labelSmall)
                else if (peaks == null) Text("Couldn't draw a waveform for this file, but trimming still works.", style = MaterialTheme.typography.labelSmall)
                Text("Scrub: ${clock(scrub.toInt())} / ${clock(length)}", Modifier.padding(top = 8.dp))
                Slider(scrub, { scrub = it; draw.scrub(it.toInt()) }, valueRange = 0f..length.toFloat())
                Text("Trim start: ${clock(start.toInt())}")
                Slider(start, { start = it.coerceAtMost(end - 100f).coerceAtLeast(0f); scrub = start; save() }, valueRange = 0f..length.toFloat())
                Text("Trim end: ${clock(end.toInt())}")
                Slider(end, { end = it.coerceAtLeast(start + 100f).coerceAtMost(length.toFloat()); scrub = end; save() }, valueRange = 0f..length.toFloat())
                Text("Volume: ${(volume * 100).toInt()}%")
                Slider(volume, { volume = it; save() }, valueRange = 0f..1f)
                Text("The track starts at the trim start when the animation plays from frame 1, and stops at the trim end.", style = MaterialTheme.typography.labelSmall)
            }
        })
}
