package com.example.geonote

import android.content.Context
import android.graphics.*
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.*

/**
 * Small map from OpenStreetMap tiles, cached on disk for 7 days.
 * Read https://operations.osmfoundation.org/policies/tiles/ before publishing.
 */
class MapTiles(private val context: Context) {
    private val zoom = 16
    private val size = 256

    fun render(lat: Double, lon: Double): Bitmap? = runCatching {
        val count = 1 shl zoom
        val rad = Math.toRadians(lat)
        val px = (lon + 180) / 360 * count * 256
        val py = (1 - ln(tan(rad) + 1 / cos(rad)) / PI) / 2 * count * 256
        val left = px - size / 2
        val top = py - size / 2

        val out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        for (tx in floor(left / 256).toInt()..floor((left + size - 1) / 256).toInt()) {
            for (ty in floor(top / 256).toInt()..floor((top + size - 1) / 256).toInt()) {
                val tile = tile(Math.floorMod(tx, count), ty) ?: return null
                canvas.drawBitmap(tile, (tx * 256 - left).toFloat(), (ty * 256 - top).toFloat(), null)
            }
        }
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.color = Color.WHITE
        canvas.drawCircle(size / 2f, size / 2f, 14f, paint)
        paint.color = Color.rgb(15, 118, 110)
        canvas.drawCircle(size / 2f, size / 2f, 9f, paint)
        out
    }.getOrNull()

    private fun tile(x: Int, y: Int): Bitmap? {
        val file = File(context.cacheDir, "tile_${zoom}_${x}_$y.png")
        val fresh = System.currentTimeMillis() - file.lastModified() < 7L * 24 * 3600 * 1000
        if (!file.exists() || !fresh) {
            val c = URL("https://tile.openstreetmap.org/$zoom/$x/$y.png").openConnection() as HttpURLConnection
            // OSM requires an identifying User-Agent. Put your own contact here.
            c.setRequestProperty("User-Agent", "GeoNote/0.1 (${context.packageName})")
            c.connectTimeout = 5000
            c.readTimeout = 5000
            val bytes = c.inputStream.use { it.readBytes() }
            file.writeBytes(bytes)
        }
        return BitmapFactory.decodeFile(file.path)
    }
}
