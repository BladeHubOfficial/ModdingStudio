package com.studio.draw

import android.graphics.BitmapFactory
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

    fun create(files: File, name: String): File {
        val p = File(files, "projects/${System.currentTimeMillis()}").apply { mkdirs() }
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
fun Home(light: Boolean, toggle: () -> Unit, openGallery: () -> Unit) {
    Column(Modifier.fillMaxSize().background(if (light) Color(0xFF2A5080) else Color(0xFF091A4F)).safeDrawingPadding(),
        Arrangement.Center, Alignment.CenterHorizontally) {
        Image(painterResource(R.drawable.logo), null, Modifier.size(160.dp))
        Text("ModdingStudio", style = MaterialTheme.typography.headlineLarge, color = Color.White)
        Text("Version 0.13", color = Color.White)
        Spacer(Modifier.height(56.dp))
        Circle(Icons.Filled.Brush, "My Gallery", openGallery)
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
            IconButton({ text = "Untitled ${projects.size + 1}"; dialog = "new" }) { Icon(Icons.Filled.Add, "New project") }
            IconButton({ picker.launch(arrayOf("*/*")) }) { Icon(Icons.Filled.FolderOpen, "Import files") }
            IconButton({ dialog = "info" }, enabled = p != null) { Icon(Icons.Filled.Info, "Details") }
            IconButton({ p?.let { open(it, true) } }, enabled = p != null) { Icon(Icons.Filled.PlayArrow, "Play animation") }
            Box {
                IconButton({ menu = true }, enabled = p != null) { Icon(Icons.Filled.MoreVert, "More") }
                DropdownMenu(menu, { menu = false }) {
                    DropdownMenuItem({ Text("Rename") }, { menu = false; text = Projects.name(p!!); dialog = "rename" })
                    DropdownMenuItem({ Text("Duplicate") }, {
                        menu = false
                        val copy = Projects.create(files, Projects.name(p!!) + " copy")
                        listOf("doc", "thumb.png").forEach { File(p, it).let { f -> if (f.exists()) f.copyRecursively(File(copy, it), true) } }
                        version++
                    })
                    DropdownMenuItem({ Text("Delete") }, { menu = false; dialog = "delete" })
                }
            }
            TextButton({ p?.let { open(it, false) } }, enabled = p != null) { Text("Edit") }
        }
    }
    if (pending.isNotEmpty()) AlertDialog(onDismissRequest = { pending = emptyList() }, title = { Text("Import") },
        text = {
            Column {
                Text("Works with images, sprite sheets with a Sparrow/Starling XML (select both files), GIFs, videos, and ZIPs of a sheet and XML. Adobe Animate and ibisPaint project files can't be opened; export a sprite sheet, PNGs, GIF or MP4 from them instead.")
                OutlinedTextField(importName, { importName = it }, label = { Text("Project name") }, singleLine = true)
                Text("Slice a single image into frames:")
                Row {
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
                    val message = try { "Imported ${Importer.run(context, files, list, name, c, r)} frames" }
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
                else "${Projects.name(p)}\n1024 x 1024, ${Projects.frames(p)} frames\nChanged ${java.util.Date(p.lastModified())}")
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
