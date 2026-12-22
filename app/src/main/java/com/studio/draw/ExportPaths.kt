package com.studio.draw

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.provider.MediaStore

// Saves exports straight into fixed folders under Pictures, no save-location picker.
object ExportPaths {
    private fun folder(subfolder: String) = "Pictures/ModdingStudio/Exports/$subfolder"

    // subfolder e.g. "Images", "Video", "Spritesheets/MyCharacter"
    fun create(context: Context, subfolder: String, displayName: String, mime: String): Uri? {
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, displayName)
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
            put(MediaStore.MediaColumns.RELATIVE_PATH, folder(subfolder))
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        return runCatching { context.contentResolver.insert(MediaStore.Files.getContentUri("external"), values) }.getOrNull()
    }

    fun finish(context: Context, uri: Uri) {
        val values = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
        runCatching { context.contentResolver.update(uri, values, null, null) }
    }

    fun label(subfolder: String) = folder(subfolder)
}
