package com.studio.draw

import android.graphics.BitmapFactory
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.json.JSONObject
import java.io.File

object Projects {
    fun list(files: File): List<File> =
        File(files, "projects").listFiles()?.filter { it.isDirectory }?.sortedByDescending { it.lastModified() }.orEmpty()

    fun name(p: File) = File(p, "name.txt").let { if (it.exists()) it.readText() else "Untitled" }

    fun rename(p: File, name: String) = File(p, "name.txt").writeText(name)

    fun frames(p: File) = runCatching { JSONObject(File(p, "doc/anim.json").readText()).getInt("frames") }.getOrDefault(1)

    fun dims(p: File): Pair<Int, Int> {
        runCatching {
            val t = File(p, "size.txt").readText().trim().split(" ").map { it.toInt() }
            return t[0] to t.getOrElse(1) { t[0] }
        }
        runCatching {
            val j = JSONObject(File(p, "doc/anim.json").readText())
            val w = j.optInt("width", j.getInt("size"))
            return w to j.optInt("height", w)
        }
        return 1024 to 1024
    }

    fun create(files: File, name: String, w: Int = 1024, h: Int = 1024): File {
        val p = File(files, "projects/${System.currentTimeMillis()}").apply { mkdirs() }
        File(p, "size.txt").writeText("$w $h")
        rename(p, name)
        return p
    }

    // Moves the single drawing from earlier versions into the gallery.
    fun migrate(files: File) {
        val old = listOf("doc", "doc.old", "recovery", "running").map { File(files, it) }
        if (!old[0].exists() && !old[1].exists()) return
        val p = create(files, "My first drawing")
        old.forEach { if (it.exists()) it.renameTo(File(p, it.name)) }
    }
}

@Composable
private fun Circle(icon: ImageVector, label: String, click: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(110.dp).border(2.dp, MaterialTheme.colorScheme.primary, CircleShape).clickable(onClick = click), Alignment.Center) {
            Icon(icon, null, Modifier.size(48.dp))
        }
        Text(label, Modifier.padding(top = 8.dp))
    }
}

@Composable
fun Home(light: Boolean, toggle: () -> Unit, openSettings: () -> Unit, openGallery: () -> Unit) {
    Column(Modifier.fillMaxSize().background(if (light) Color(0xFF2A5080) else Color(0xFF091A4F)).safeDrawingPadding(),
        Arrangement.Center, Alignment.CenterHorizontally) {
        Image(painterResource(R.drawable.logo), null, Modifier.size(160.dp))
        Text("ModdingStudio", style = MaterialTheme.typography.headlineLarge, color = Color.White)
        Text("Version 0.18", color = Color.White)
        Spacer(Modifier.height(56.dp))
        Circle(Icons.Filled.Brush, "My Gallery", openGallery)
        TextButton(openSettings) { Text("Settings", color = Color.White) }
        TextButton(toggle) { Text(if (light) "Switch to dark theme" else "Switch to light theme", color = Color.White) }
    }
}

@Composable
fun Gallery(files: File, back: () -> Unit, open: (File, Boolean) -> Unit) {
    var version by remember { mutableIntStateOf(0) }
    val projects = remember(version) { Projects.list(files) }
    var selected by remember { mutableStateOf<File?>(null) }
    var menu by remember { mutableStateOf(false) }
    var dialog by remember { mutableStateOf("") }
    var text by remember { mutableStateOf("") }
    val context = LocalContext.current
    var newMenu by remember { mutableStateOf(false) }
    var chooser by remember { mutableStateOf(false) }
    var guide by remember { mutableStateOf("") }
    var kind by remember { mutableStateOf("sheet") }
    var pending by remember { mutableStateOf<List<android.net.Uri>>(emptyList()) }
    var importName by remember { mutableStateOf("Imported") }
    var cols by remember { mutableStateOf("1") }
    var rows by remember { mutableStateOf("1") }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { list ->
        if (list.isNotEmpty()) { pending = list; importName = "Imported" }
    }
    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            TextButton(back) { Text("Back") }
            Text("My Gallery (${projects.size})", style = MaterialTheme.typography.titleLarge)
        }
        LazyVerticalGrid(GridCells.Fixed(3), Modifier.weight(1f)) {
            items(projects, key = { it.name }) { p ->
                val thumb = remember(p, version) { BitmapFactory.decodeFile(File(p, "thumb.png").path)?.asImageBitmap() }
                val edge = if (p == selected) MaterialTheme.colorScheme.primary else Color.Gray
                val count = remember(p, version) { Projects.frames(p) }
                val title = remember(p, version) { Projects.name(p) }
                Column(Modifier.padding(6.dp).clickable { if (selected == p) open(p, false) else selected = p },
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.aspectRatio(1f).background(Color.White).border(3.dp, edge)) {
                        if (thumb != null) Image(thumb, title, Modifier.fillMaxSize())
                        if (count > 1) Icon(Icons.Filled.Movie, "Animation", Modifier.align(Alignment.TopEnd).padding(4.dp), Color.Black)
                    }
                    Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        val p = selected
        Row(Modifier.fillMaxWidth().padding(4.dp), Arrangement.SpaceBetween) {
            IconButton({ newMenu = true }) { Icon(Icons.Filled.Add, "New project") }
            IconButton({ chooser = true }) { Icon(Icons.Filled.FolderOpen, "Import files") }
            IconButton({ dialog = "info" }, enabled = p != null) { Icon(Icons.Filled.Info, "Details") }
            IconButton({ p?.let { open(it, true) } }, enabled = p != null) { Icon(Icons.Filled.PlayArrow, "Play animation") }
            Box {
                IconButton({ menu = true }, enabled = p != null) { Icon(Icons.Filled.MoreVert, "More") }
                DropdownMenu(menu, { menu = false }) {
                    DropdownMenuItem({ Text("Rename") }, { menu = false; text = Projects.name(p!!); dialog = "rename" })
                    DropdownMenuItem({ Text("Duplicate") }, {
                        menu = false
                        val copy = Projects.dims(p!!).let { d -> Projects.create(files, Projects.name(p) + " copy", d.first, d.second) }
                        listOf("doc", "thumb.png", "size.txt").forEach { File(p, it).let { f -> if (f.exists()) f.copyRecursively(File(copy, it), true) } }
                        version++
                    })
                    DropdownMenuItem({ Text("Delete") }, { menu = false; dialog = "delete" })
                }
            }
            TextButton({ p?.let { open(it, false) } }, enabled = p != null) { Text("Edit") }
        }
    }
    if (newMenu) NewProjectDialog({ w, h ->
        newMenu = false
        open(Projects.create(files, "Untitled ${projects.size + 1}", w, h), false)
    }, { newMenu = false; chooser = true }) { newMenu = false }
    if (chooser) AlertDialog(onDismissRequest = { chooser = false }, title = { Text("Import") },
        confirmButton = { TextButton({ chooser = false }) { Text("Cancel") } },
        text = {
            Column {
                listOf(
                    Triple("Sprite sheet (select the image and its XML)", "sheet", arrayOf("*/*")),
                    Triple("Image (can be cut into frames)", "image", arrayOf("image/*")),
                    Triple("Animated GIF", "gif", arrayOf("image/gif")),
                    Triple("Video", "video", arrayOf("video/*")),
                    Triple("Adobe Animate project", "animate", arrayOf("*/*")),
                    Triple("ibisPaint project", "ibis", arrayOf("*/*")),
                ).forEach { (label, k, types) ->
                    TextButton({
                        chooser = false
                        if (k == "animate" || k == "ibis") guide = k else { kind = k; picker.launch(types) }
                    }, Modifier.fillMaxWidth()) { Text(label) }
                }
            }
        })
    if (guide != "") AlertDialog(onDismissRequest = { guide = "" },
        title = { Text(if (guide == "animate") "Adobe Animate" else "ibisPaint") },
        text = {
            Text(if (guide == "animate")
                "Animate project files (.fla, .xfl) hold vector data that can't be read here. In Animate, use File > Export to make a sprite sheet (Sparrow/Starling XML), an animated GIF, a video or a PNG sequence, then choose those exported files."
            else
                "ibisPaint's own project files can't be opened by other apps. In ibisPaint, export your animation as a video, GIF or images, then choose those exported files.")
        },
        confirmButton = { TextButton({ kind = if (guide == "animate") "sheet" else "gif"; guide = ""; picker.launch(arrayOf("*/*")) }) { Text("Choose exported files") } },
        dismissButton = { TextButton({ guide = "" }) { Text("Cancel") } })
    if (pending.isNotEmpty()) AlertDialog(onDismissRequest = { pending = emptyList() }, title = { Text("Import") },
        text = {
            Column {
                Text("Works with images, sprite sheets with a Sparrow/Starling XML (select both files), GIFs, videos, and ZIPs of a sheet and XML. Adobe Animate and ibisPaint project files can't be opened; export a sprite sheet, PNGs, GIF or MP4 from them instead.")
                OutlinedTextField(importName, { importName = it }, label = { Text("Project name") }, singleLine = true)
                if (kind == "image") Text("Slice a single image into frames:")
                if (kind == "image") Row {
                    OutlinedTextField(cols, { cols = it }, Modifier.weight(1f).padding(end = 4.dp), label = { Text("Columns") }, singleLine = true)
                    OutlinedTextField(rows, { rows = it }, Modifier.weight(1f), label = { Text("Rows") }, singleLine = true)
                }
            }
        },
        confirmButton = {
            TextButton({
                val list = pending
                val name = importName
                val c = cols.toIntOrNull() ?: 1
                val r = rows.toIntOrNull() ?: 1
                pending = emptyList()
                val handler = Handler(Looper.getMainLooper())
                Toast.makeText(context, "Importing…", Toast.LENGTH_SHORT).show()
                Thread {
                    val message = try { Importer.run(context, files, list, name, c, r).message }
                    catch (e: Exception) { e.message ?: "Import failed" }
                    catch (e: OutOfMemoryError) { "Not enough memory for that file" }
                    handler.post { version++; Toast.makeText(context, message, Toast.LENGTH_LONG).show() }
                }.start()
            }) { Text("Import") }
        },
        dismissButton = { TextButton({ pending = emptyList() }) { Text("Cancel") } })
    if (dialog != "") AlertDialog(onDismissRequest = { dialog = "" },
        title = { Text(mapOf("new" to "New project", "rename" to "Rename", "delete" to "Delete project?", "info" to "Details")[dialog].orEmpty()) },
        text = {
            val p = selected
            if (dialog == "new" || dialog == "rename") OutlinedTextField(text, { text = it }, label = { Text("Name") })
            else if (p != null) Text(if (dialog == "delete") "${Projects.name(p)} will be permanently deleted."
                else "${Projects.name(p)}\n${Projects.dims(p).first} x ${Projects.dims(p).second}, ${Projects.frames(p)} frames\nChanged ${java.util.Date(p.lastModified())}")
        },
        confirmButton = {
            TextButton({
                val action = dialog
                dialog = ""
                if (action == "new") open(Projects.create(files, text.ifBlank { "Untitled" }), false)
                if (action == "rename") selected?.let { Projects.rename(it, text.ifBlank { "Untitled" }) }
                if (action == "delete") { selected?.deleteRecursively(); selected = null }
                version++
            }) { Text(if (dialog == "delete") "Delete" else "OK") }
        },
        dismissButton = { TextButton({ dialog = "" }) { Text("Cancel") } })
}

@Composable
fun NewProjectDialog(create: (Int, Int) -> Unit, onImport: () -> Unit, close: () -> Unit) {
    var w by remember { mutableStateOf("1024") }
    var h by remember { mutableStateOf("1024") }
    Dialog(close, DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxWidth().padding(8.dp), MaterialTheme.shapes.large) {
            Column(Modifier.padding(8.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("New", Modifier.weight(1f).padding(start = 8.dp), style = MaterialTheme.typography.titleLarge)
                    IconButton(close) { Icon(Icons.Filled.Close, "Close") }
                }
                Column(Modifier.heightIn(max = 540.dp).verticalScroll(rememberScrollState())) {
                    Row(Modifier.fillMaxWidth().clickable(onClick = onImport).padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.FolderOpen, null)
                        Column(Modifier.padding(start = 16.dp)) {
                            Text("Import…")
                            Text("Sprite sheet, video, image or GIF", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                    HorizontalDivider()
                    Text("Illustration", Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant).padding(8.dp))
                    Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.Crop, null)
                        Text("Custom", Modifier.weight(1f).padding(start = 16.dp))
                        OutlinedTextField(w, { w = it.filter { c -> c.isDigit() }.take(4) }, Modifier.width(78.dp), singleLine = true)
                        Text(" x ")
                        OutlinedTextField(h, { h = it.filter { c -> c.isDigit() }.take(4) }, Modifier.width(78.dp), singleLine = true)
                    }
                    Row(Modifier.fillMaxWidth(), Arrangement.End) {
                        TextButton({ create((w.toIntOrNull() ?: 1024).coerceIn(32, 2048), (h.toIntOrNull() ?: 1024).coerceIn(32, 2048)) }) { Text("Create custom size") }
                    }
                    listOf(
                        Triple("1 : 1 (Sprite)", 256, 256), Triple("1 : 1 (Sprite)", 512, 512), Triple("1 : 1 (Standard)", 1024, 1024),
                        Triple("3 : 4 (SD)", 768, 1024), Triple("9 : 16 (SD)", 720, 1280), Triple("16 : 9 (SD)", 1280, 720),
                        Triple("Chat stamp", 370, 320), Triple("X header", 1500, 500), Triple("Vertical", 690, 2048),
                    ).forEach { (label, pw, ph) ->
                        Row(Modifier.fillMaxWidth().clickable { create(pw, ph) }.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(if (pw == ph) Icons.Filled.CropSquare else if (ph > pw) Icons.Filled.CropPortrait else Icons.Filled.CropLandscape, null)
                            Text(label, Modifier.weight(1f).padding(start = 16.dp))
                            Text("$pw x $ph")
                        }
                    }
                    Text("Up to 2048 px per side.", Modifier.padding(14.dp),
                        style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}
