package com.example.geonote

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.*
import android.location.Geocoder
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Looper
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

/** Tracks location, looks up the address and map, and draws the stamp. */
class LocationStamp(private val context: Context) : LocationListener {
    @Volatile var location: Location? = null
    @Volatile var address = ""
        private set
    @Volatile var note = ""
    @Volatile private var map: Bitmap? = null
    private var lookedUp: Location? = null
    private var lookupTime = 0L
    private val io = Executors.newSingleThreadExecutor()
    private val tiles = MapTiles(context)
    private val manager = context.getSystemService(LocationManager::class.java)

    @SuppressLint("MissingPermission")
    fun start() {
        stop()
        for (p in listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)) {
            if (p in manager.allProviders) {
                runCatching { manager.requestLocationUpdates(p, 2000L, 1f, this, Looper.getMainLooper()) }
            }
        }
    }

    fun stop() = manager.removeUpdates(this)

    override fun onLocationChanged(new: Location) {
        val old = location
        // Ignore a much less accurate fix that arrives soon after a good one.
        if (old != null && new.accuracy > old.accuracy * 2 && new.time - old.time < 15_000) return
        location = new
        val now = System.currentTimeMillis()
        val moved = lookedUp?.distanceTo(new) ?: Float.MAX_VALUE
        val incomplete = address.isEmpty() || map == null
        if (now - lookupTime < 10_000 || (moved < 30 && !incomplete)) return
        lookedUp = new
        lookupTime = now
        if (moved >= 30) { address = ""; map = null }
        io.execute {
            @Suppress("DEPRECATION")
            runCatching {
                Geocoder(context, Locale.getDefault())
                    .getFromLocation(new.latitude, new.longitude, 1)
                    ?.firstOrNull()?.getAddressLine(0)
            }.getOrNull()?.let { address = it }
            tiles.render(new.latitude, new.longitude)?.let { map = it }
        }
    }

    /** Draws the stamp along the bottom of a width x height picture. */
    fun draw(canvas: Canvas, width: Float, height: Float) {
        val u = minOf(width, height) / 100f
        val top = height - (if (note.isEmpty()) 34 else 40) * u
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        paint.color = Color.argb(170, 0, 0, 0)
        canvas.drawRoundRect(2 * u, top, width - 2 * u, height - 2 * u, 3 * u, 3 * u, paint)

        var x = 4 * u
        map?.let {
            canvas.drawBitmap(it, null, RectF(x, top + 3 * u, x + 26 * u, top + 29 * u), paint)
            x += 29 * u
        }

        val room = width - x - 4 * u
        var y = top + 7 * u
        fun line(text: String, size: Float, color: Int = Color.WHITE) {
            paint.color = color
            paint.textSize = size * u
            var rest = text
            var rows = 0
            while (rest.isNotEmpty() && rows < 2) {
                val n = paint.breakText(rest, true, room, null).coerceAtLeast(1)
                val cut = if (n < rest.length) rest.lastIndexOf(' ', n).takeIf { it > 0 } ?: n else n
                canvas.drawText(rest.substring(0, cut), x, y, paint)
                rest = rest.substring(cut).trim()
                y += size * u * 1.3f
                rows++
            }
        }

        if (note.isNotEmpty()) line(note.take(45), 3.4f)
        val fix = location
        if (fix == null) {
            line("Waiting for location...", 4f)
        } else {
            if (address.isNotEmpty()) line(address, 3.8f)
            line(String.format(Locale.US, "Lat %.5f, Lon %.5f (±%.0f m)",
                fix.latitude, fix.longitude, fix.accuracy), 3.2f)
        }
        line(SimpleDateFormat("EEE, d MMM yyyy  h:mm:ss a", Locale.getDefault()).format(Date()),
            3.2f, Color.rgb(251, 191, 36))
        if (map != null) line("Map © OpenStreetMap contributors", 2.2f, Color.LTGRAY)
    }
}
