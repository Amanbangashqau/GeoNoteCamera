package com.example.geonote

import android.content.Context
import android.net.Uri
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Choices saved between launches, plus where each capture was taken. */
class Settings(context: Context) {
    private val p = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val places = context.getSharedPreferences("places", Context.MODE_PRIVATE)

    fun int(key: String) = p.getInt(key, 0)
    fun set(key: String, value: Int) = p.edit().putInt(key, value).apply()
    fun text(key: String) = p.getString(key, "") ?: ""
    fun set(key: String, value: String) = p.edit().putString(key, value).apply()

    var folders: List<String>
        get() = text("folders").split("\n").filter { it.isNotBlank() }
        set(value) = set("folders", value.joinToString("\n"))

    /** Folder below Pictures or Movies. */
    fun path(root: String): String {
        val sub = text("folder")
        return if (sub.isEmpty()) "$root/GeoNote/" else "$root/GeoNote/$sub/"
    }

    fun fileName(address: String, lat: Double?, lon: Double?): String {
        val time = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val name = when (int("naming")) {
            1 -> {
                val next = int("sequence") + 1
                set("sequence", next)
                "IMG_$next"
            }
            2 -> text("prefix").ifBlank { "GeoNote" } + "_" + time
            3 -> address.ifBlank { "GeoNote" } + "_" + time
            4 -> if (lat == null || lon == null) "GeoNote_$time"
                else String.format(Locale.US, "%.5f_%.5f_", lat, lon) + time
            else -> "GeoNote_$time"
        }
        return clean(name).takeLast(80)
    }

    fun clean(name: String) = name.replace(Regex("[\\\\/:*?\"<>|\\n]"), " ").trim()

    fun savePlace(uri: Uri, lat: Double, lon: Double) =
        places.edit().putString(uri.toString(), "$lat,$lon").apply()

    fun place(uri: Uri): Pair<Double, Double>? =
        places.getString(uri.toString(), null)?.split(",")?.let { it[0].toDouble() to it[1].toDouble() }
}
