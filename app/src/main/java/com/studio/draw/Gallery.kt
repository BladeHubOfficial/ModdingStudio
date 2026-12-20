package com.studio.draw

import android.graphics.BitmapFactory
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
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

    fun size(p: File): Long = p.walkTopDown().filter { it.isFile }.sumOf { it.length() }

    fun fps(p: File) = runCatching { JSONObject(File(p, "doc/anim.json").readText()).getInt("fps") }.getOrDefault(12).coerceAtLeast(1)

    // Length of the animation in whole seconds, at least 1.
    fun seconds(p: File) = ((frames(p) + fps(p) - 1) / fps(p)).coerceAtLeast(1)

    fun created(p: File) = p.name.toLongOrNull() ?: p.lastModified()

    // Deleted artworks wait in a bin until they are restored or deleted for good.
    fun trash(files: File, p: File) {
        val bin = File(files, "trash").apply { mkdirs() }
        File(p, "deleted.txt").writeText(System.currentTimeMillis().toString())
        p.renameTo(File(bin, p.name))
    }

    fun deletedAt(p: File) = runCatching { File(p, "deleted.txt").readText().trim().toLong() }.getOrDefault(p.lastModified())

    fun trashed(files: File): List<File> =
        File(files, "trash").listFiles()?.filter { it.isDirectory }?.sortedByDescending { deletedAt(it) }.orEmpty()

    fun restore(files: File, p: File) {
        File(p, "deleted.txt").delete()
        File(files, "projects").mkdirs()
        p.renameTo(File(files, "projects/${p.name}"))
    }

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
        Text("Version 0.21.1", color = Color.White)
        Spacer(Modifier.height(56.dp))
        Circle(Icons.Filled.Brush, "My Gallery", openGallery)
        TextButton(openSettings) { Text("Settings", color = Color.White) }
        TextButton(toggle) { Text(if (light) "Switch to dark theme" else "Switch to light theme", color = Color.White) }
    }
}

// Follows the app's current light/dark theme instead of a fixed palette.
private val bar @Composable get() = MaterialTheme.colorScheme.surfaceVariant
private val paper @Composable get() = MaterialTheme.colorScheme.background
private val accent @Composable get() = MaterialTheme.colorScheme.primary
private val ink @Composable get() = MaterialTheme.colorScheme.onBackground
private val muted @Composable get() = MaterialTheme.colorScheme.onSurfaceVariant

private fun clock(seconds: Int) = "%d:%02d".format(seconds / 60, seconds % 60)

private fun readable(bytes: Long) = when {
    bytes >= 1L shl 30 -> "%.2fGB".format(bytes / (1L shl 30).toDouble())
    bytes >= 1L shl 20 -> "%.1fMB".format(bytes / (1L shl 20).toDouble())
    else -> "${bytes / 1024}KB"
}

private fun date(ms: Long) = java.text.DateFormat.getDateTimeInstance().format(java.util.Date(ms))

@Composable
private fun BarIcon(icon: ImageVector, label: String, enabled: Boolean = true, click: () -> Unit) {
    IconButton(click, enabled = enabled) { Icon(icon, label, tint = if (enabled) accent else Color(0xFF666666)) }
}

@Composable
private fun Row2(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
        Text(label, Modifier.weight(1f))
        Text(value)
    }
}

@Composable
private fun Preview(p: File, version: Int) {
    val thumb = remember(p, version) { BitmapFactory.decodeFile(File(p, "thumb.png").path)?.asImageBitmap() }
    val title = remember(p, version) { Projects.name(p) }
    val seconds = remember(p, version) { Projects.seconds(p) }
    Column(Modifier.fillMaxSize().padding(horizontal = 14.dp)) {
        Box(Modifier.weight(1f).fillMaxWidth().padding(top = 14.dp), Alignment.Center) {
            if (thumb != null) Image(thumb, title, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
        }
        Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), Arrangement.SpaceBetween) {
            Text("Title: $title", Modifier.weight(1f), color = muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("Time:   ${clock(seconds)}", color = muted)
        }
    }
}

@Composable
private fun Sheet(title: String, close: () -> Unit, action: (@Composable () -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    Dialog(close, DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxWidth().padding(10.dp), MaterialTheme.shapes.large, color = bar, contentColor = MaterialTheme.colorScheme.onSurfaceVariant) {
            Column(Modifier.padding(14.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    action?.invoke()
                    IconButton(close) { Icon(Icons.Filled.Close, "Close") }
                }
                Column(Modifier.heightIn(max = 560.dp).verticalScroll(rememberScrollState()), content = content)
            }
        }
    }
}

@Composable
fun Gallery(files: File, back: () -> Unit, open: (File, Boolean, Boolean) -> Unit) {
    var version by remember { mutableIntStateOf(0) }
    val projects = remember(version) { Projects.list(files) }
    var viewing by remember { mutableStateOf<File?>(null) }
    var selecting by remember { mutableStateOf(false) }
    var checked by remember { mutableStateOf(setOf<File>()) }
    var menu by remember { mutableStateOf(false) }
    var dialog by remember { mutableStateOf("") }
    var title by remember { mutableStateOf("") }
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
    fun leaveSelect() { selecting = false; checked = emptySet() }
    fun toBin(list: Collection<File>) {
        list.forEach { Projects.trash(files, it) }
        viewing = null
        leaveSelect()
        version++
        Toast.makeText(context, "Moved to Recently Deleted", Toast.LENGTH_SHORT).show()
    }
    BackHandler(viewing != null || selecting) { if (selecting) leaveSelect() else viewing = null }
    val p = viewing
    Column(Modifier.fillMaxSize().background(paper).safeDrawingPadding()) {
        Row(Modifier.fillMaxWidth().background(bar).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton({ if (selecting) leaveSelect() else if (viewing != null) viewing = null else back() }) {
                Text(if (selecting) "Cancel" else "\u2039 Back", color = accent)
            }
            Text("My Gallery (${projects.size})", Modifier.weight(1f), color = Color.White, textAlign = TextAlign.Center, fontWeight = FontWeight.Bold)
            TextButton({ if (selecting) leaveSelect() else { selecting = true; viewing = null } }, enabled = projects.isNotEmpty() || selecting) {
                Text(if (selecting) "Done" else "Select", color = accent)
            }
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (p == null) {
                LazyVerticalGrid(GridCells.Fixed(3), Modifier.fillMaxSize(), contentPadding = PaddingValues(8.dp)) {
                    items(projects, key = { it.name }) { item ->
                        val thumb = remember(item, version) { BitmapFactory.decodeFile(File(item, "thumb.png").path)?.asImageBitmap() }
                        val count = remember(item, version) { Projects.frames(item) }
                        val name = remember(item, version) { Projects.name(item) }
                        val on = item in checked
                        Column(Modifier.padding(6.dp).clickable {
                            if (selecting) checked = if (on) checked - item else checked + item else viewing = item
                        }, horizontalAlignment = Alignment.CenterHorizontally) {
                            Box(Modifier.fillMaxWidth().aspectRatio(1f).background(Color.White)
                                .border(if (on) 3.dp else 1.dp, if (on) accent else Color(0xFF888888))) {
                                if (thumb != null) Image(thumb, name, Modifier.fillMaxSize())
                                if (count > 1) Icon(Icons.Filled.Movie, "Animation", Modifier.align(Alignment.TopEnd).padding(4.dp), Color.Black)
                                if (selecting) Icon(if (on) Icons.Filled.CheckCircle else Icons.Filled.RadioButtonUnchecked, null,
                                    Modifier.align(Alignment.TopStart).padding(4.dp), if (on) accent else Color.Gray)
                            }
                            Text(name, color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
                if (projects.isEmpty()) Text("No artworks yet. Tap + to start.", Modifier.align(Alignment.Center), color = muted)
            } else {
                val pager = rememberPagerState(projects.indexOf(p).coerceAtLeast(0)) { projects.size }
                LaunchedEffect(pager.currentPage) { projects.getOrNull(pager.currentPage)?.let { viewing = it } }
                HorizontalPager(pager, Modifier.fillMaxSize(), key = { projects[it].name }) { i -> Preview(projects[i], version) }
            }
        }
        Row(Modifier.fillMaxWidth().background(bar).padding(horizontal = 4.dp, vertical = 2.dp),
            Arrangement.SpaceBetween, Alignment.CenterVertically) {
            if (selecting) {
                TextButton({ toBin(checked) }, enabled = checked.isNotEmpty(), modifier = Modifier.fillMaxWidth()) {
                    Text("Move ${checked.size} to Recently Deleted", color = if (checked.isNotEmpty()) Color(0xFFFF6B6B) else Color(0xFF666666))
                }
            } else {
                BarIcon(Icons.Filled.Add, "New") { newMenu = true }
                BarIcon(Icons.Filled.Info, "Information") { if (p != null) title = Projects.name(p); dialog = if (p != null) "info" else "folder" }
                BarIcon(Icons.Filled.PlayArrow, "Preview", p != null) { p?.let { open(it, true, false) } }
                BarIcon(Icons.Filled.Share, "Share", p != null) { dialog = "share" }
                Box {
                    BarIcon(Icons.Filled.MoreVert, "More") { menu = true }
                    DropdownMenu(menu, { menu = false }) {
                        if (p != null) {
                            DropdownMenuItem({ Text("Move to Recently Deleted") }, { menu = false; toBin(listOf(p)) })
                            DropdownMenuItem({ Text("Delete Permanently", color = Color.Red) }, { menu = false; dialog = "delete" })
                        }
                        DropdownMenuItem({ Text("Recently Deleted Artworks") }, { menu = false; dialog = "bin" })
                        if (p != null) DropdownMenuItem({ Text("Duplicate") }, {
                            menu = false
                            val copy = Projects.dims(p).let { d -> Projects.create(files, Projects.name(p) + " copy", d.first, d.second) }
                            listOf("doc", "thumb.png", "size.txt").forEach { File(p, it).let { f -> if (f.exists()) f.copyRecursively(File(copy, it), true) } }
                            viewing = null
                            version++
                        })
                        DropdownMenuItem({ Text("Import files\u2026") }, { menu = false; chooser = true })
                    }
                }
                TextButton({ p?.let { open(it, false, false) } }, enabled = p != null) { Text("Edit", color = if (p != null) accent else Color(0xFF666666)) }
            }
        }
    }
    if (newMenu) NewProjectDialog({ w, h ->
        newMenu = false
        open(Projects.create(files, "Untitled ${projects.size + 1}", w, h), false, false)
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
    if (dialog == "info" && p != null) {
        val thumb = remember(p, version) { BitmapFactory.decodeFile(File(p, "thumb.png").path)?.asImageBitmap() }
        val (w, h) = remember(p) { Projects.dims(p) }
        val frames = remember(p, version) { Projects.frames(p) }
        val bytes = remember(p, version) { Projects.size(p) }
        val save: () -> Unit = { Projects.rename(p, title.ifBlank { "Untitled" }); dialog = ""; version++ }
        Sheet("Artwork Information", { dialog = "" }, { IconButton(save) { Icon(Icons.Filled.Check, "Save title") } }) {
            Row(Modifier.fillMaxWidth()) {
                if (thumb != null) Image(thumb, null, Modifier.size(130.dp).background(Color.White))
                Column(Modifier.padding(start = 14.dp)) {
                    Row2("File Size:", readable(bytes))
                    Row2("Artwork Type:", if (frames > 1) "Animation" else "Illustration")
                    Row2("Canvas:", "$w x $h")
                    Row2("Frames:", "$frames at ${Projects.fps(p)} fps")
                }
            }
            Row2("Creation Date:", date(Projects.created(p)))
            Row2("Update Date:", date(p.lastModified()))
            Text("Title", Modifier.padding(top = 10.dp, bottom = 4.dp), fontWeight = FontWeight.Bold)
            OutlinedTextField(title, { title = it }, Modifier.fillMaxWidth(), singleLine = true,
                colors = OutlinedTextFieldDefaults.colors(focusedContainerColor = Color.White, unfocusedContainerColor = Color.White,
                    focusedTextColor = Color.Black, unfocusedTextColor = Color.Black))
        }
    }
    if (dialog == "share" && p != null) Sheet("File Type", { dialog = "" }) {
        listOf("Image (PNG)", "Animation (GIF / MP4)", "Sprite sheet (ZIP with XML)").forEach { label ->
            TextButton({ dialog = ""; open(p, false, true) }, Modifier.fillMaxWidth()) { Text(label, color = Color.White) }
            HorizontalDivider(color = Color(0xFF444444))
        }
        Text("These open the export screen, where you choose the size and save the file.", Modifier.padding(top = 8.dp),
            style = MaterialTheme.typography.labelSmall, color = Color(0xFFBBBBBB))
    }
    if (dialog == "folder") {
        val total = remember(version) { projects.sumOf { Projects.size(it) } }
        Sheet("Folder Information", { dialog = "" }) {
            Row2("Folder Name", "My Gallery")
            Row2("Total Size:", readable(total))
            Row2("Content:", "${projects.size} Files, 0 Folders")
        }
    }
    if (dialog == "bin") {
        var binVersion by remember { mutableIntStateOf(0) }
        val gone = remember(binVersion) { Projects.trashed(files) }
        Sheet("Recently Deleted Artworks", { dialog = ""; version++ }, {
            TextButton({ gone.forEach { it.deleteRecursively() }; binVersion++ }, enabled = gone.isNotEmpty()) { Text("Empty", color = Color(0xFFFF6B6B)) }
        }) {
            if (gone.isEmpty()) Text("Nothing here.", Modifier.padding(12.dp), color = Color(0xFFBBBBBB))
            gone.forEach { item ->
                Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    val thumb = remember(item) { BitmapFactory.decodeFile(File(item, "thumb.png").path)?.asImageBitmap() }
                    if (thumb != null) Image(thumb, null, Modifier.size(56.dp).background(Color.White))
                    Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                        Text(Projects.name(item), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(date(Projects.deletedAt(item)), style = MaterialTheme.typography.labelSmall, color = Color(0xFFBBBBBB))
                    }
                    IconButton({ Projects.restore(files, item); binVersion++ }) { Icon(Icons.Filled.RestoreFromTrash, "Restore", tint = accent) }
                    IconButton({ item.deleteRecursively(); binVersion++ }) { Icon(Icons.Filled.DeleteForever, "Delete permanently", tint = Color(0xFFFF6B6B)) }
                }
            }
        }
    }
    if (dialog == "delete" && p != null) AlertDialog(onDismissRequest = { dialog = "" }, title = { Text("Delete Permanently?") },
        text = { Text("${Projects.name(p)} will be deleted for good and can't be restored.") },
        confirmButton = { TextButton({ dialog = ""; p.deleteRecursively(); viewing = null; version++ }) { Text("Delete", color = Color.Red) } },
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
