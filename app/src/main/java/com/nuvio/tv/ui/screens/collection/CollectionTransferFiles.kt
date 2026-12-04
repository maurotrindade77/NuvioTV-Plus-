package com.nuvio.tv.ui.screens.collection

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.provider.MediaStore
import androidx.annotation.RequiresApi

internal const val COLLECTION_FILE_NAME = "nuvio-collections.json"
private const val DOWNLOADS_PATH = "Download/"

internal fun collectionExportPath(packageName: String): String = when (packageName) {
    "com.nuvioplus.tv.tclp755" -> "${DOWNLOADS_PATH}NuvioTV Plus TCL/"
    "com.nuvioplus.tv.tclp755.debug" -> "${DOWNLOADS_PATH}NuvioTV Plus TCL Benchmark/"
    else -> DOWNLOADS_PATH
}

// Loading a legacy file is an explicit user action. Saving always uses the current edition's path.
internal fun collectionImportPaths(packageName: String): List<String> =
    listOf(collectionExportPath(packageName), DOWNLOADS_PATH).distinct()

@RequiresApi(Build.VERSION_CODES.Q)
internal fun saveCollectionExport(context: Context, json: String) {
    val resolver = context.contentResolver
    val downloads = MediaStore.Downloads.EXTERNAL_CONTENT_URI
    val path = collectionExportPath(context.packageName)
    val ownedExport = resolver.query(
        downloads,
        arrayOf(MediaStore.Downloads._ID),
        "${MediaStore.Downloads.DISPLAY_NAME} = ? AND ${MediaStore.Downloads.RELATIVE_PATH} = ? AND ${MediaStore.MediaColumns.OWNER_PACKAGE_NAME} = ?",
        arrayOf(COLLECTION_FILE_NAME, path, context.packageName),
        "${MediaStore.Downloads._ID} DESC"
    )?.use { cursor ->
        if (cursor.moveToFirst()) ContentUris.withAppendedId(downloads, cursor.getLong(0)) else null
    }
    val created = if (ownedExport == null) resolver.insert(downloads, ContentValues().apply {
        put(MediaStore.Downloads.DISPLAY_NAME, COLLECTION_FILE_NAME)
        put(MediaStore.Downloads.MIME_TYPE, "application/json")
        put(MediaStore.Downloads.RELATIVE_PATH, path)
        put(MediaStore.Downloads.IS_PENDING, 1)
    }) else null
    val uri = checkNotNull(ownedExport ?: created) { "Could not create the collection export" }
    try {
        checkNotNull(resolver.openOutputStream(uri, "wt")).use { it.write(json.toByteArray(Charsets.UTF_8)) }
        if (created != null) {
            check(resolver.update(created, ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }, null, null) == 1)
        }
    } catch (failure: Exception) {
        if (created != null) runCatching { resolver.delete(created, null, null) }
        throw failure
    }
}
