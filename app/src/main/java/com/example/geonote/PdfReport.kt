package com.example.geonote

import android.content.ContentValues
import android.content.Context
import android.graphics.*
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore

/** A4 report with two photos per page, saved to Downloads/GeoNote. */
object PdfReport {
    fun create(context: Context, title: String, photos: List<Uri>): Uri {
        val pdf = PdfDocument()
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        try {
            photos.chunked(2).forEachIndexed { index, pair ->
                val page = pdf.startPage(PdfDocument.PageInfo.Builder(595, 842, index + 1).create())
                val canvas = page.canvas
                paint.textSize = 18f
                canvas.drawText(title.take(50), 40f, 45f, paint)
                pair.forEachIndexed { i, uri ->
                    val source = ImageDecoder.createSource(context.contentResolver, uri)
                    val bitmap = ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                        val longest = maxOf(info.size.width, info.size.height)
                        decoder.setTargetSampleSize((longest / 1200).coerceAtLeast(1))
                    }
                    val top = 65f + i * 370f
                    val scale = minOf(515f / bitmap.width, 340f / bitmap.height)
                    val w = bitmap.width * scale
                    val h = bitmap.height * scale
                    val left = (595 - w) / 2
                    canvas.drawBitmap(bitmap, null, RectF(left, top, left + w, top + h), paint)
                    paint.textSize = 11f
                    canvas.drawText("Photo ${index * 2 + i + 1}", left, top + h + 15, paint)
                }
                paint.textSize = 10f
                canvas.drawText("Page ${index + 1}", 280f, 820f, paint)
                pdf.finishPage(page)
            }
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, "report_${System.currentTimeMillis()}.pdf")
                put(MediaStore.MediaColumns.MIME_TYPE, "application/pdf")
                put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/GeoNote")
            }
            val uri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)!!
            context.contentResolver.openOutputStream(uri)!!.use { pdf.writeTo(it) }
            return uri
        } finally {
            pdf.close()
        }
    }
}
