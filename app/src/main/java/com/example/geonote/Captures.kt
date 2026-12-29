package com.example.geonote

import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.MediaStore

data class Capture(val uri: Uri, val video: Boolean, val time: Long) {
    val type get() = if (video) "video/mp4" else "image/jpeg"
}

/** Photos and videos this app saved, newest first. */
object Captures {
    fun load(context: Context): List<Capture> =
        (query(context, MediaStore.Images.Media.EXTERNAL_CONTENT_URI, false) +
            query(context, MediaStore.Video.Media.EXTERNAL_CONTENT_URI, true))
            .sortedByDescending { it.time }

    private fun query(context: Context, base: Uri, video: Boolean): List<Capture> {
        val list = mutableListOf<Capture>()
        context.contentResolver.query(base,
            arrayOf(MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DATE_ADDED),
            MediaStore.MediaColumns.RELATIVE_PATH + " LIKE ?", arrayOf("%/GeoNote/%"), null)?.use {
            while (it.moveToNext()) {
                list.add(Capture(ContentUris.withAppendedId(base, it.getLong(0)), video, it.getLong(1) * 1000))
            }
        }
        return list
    }

    fun share(context: Context, uris: List<Uri>, type: String) {
        if (uris.isEmpty()) return
        val intent = if (uris.size == 1) {
            Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris[0])
        } else {
            Intent(Intent.ACTION_SEND_MULTIPLE)
                .putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
        }
        intent.setType(type).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        context.startActivity(Intent.createChooser(intent, "Share"))
    }
}
