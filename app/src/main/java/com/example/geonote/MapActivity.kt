package com.example.geonote

import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import org.osmdroid.config.Configuration
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.CopyrightOverlay
import org.osmdroid.views.overlay.Marker

/** Shows where captures were taken. Tap a pin to open the gallery. */
class MapActivity : ComponentActivity() {
    private lateinit var map: MapView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Configuration.getInstance().userAgentValue = packageName
        map = MapView(this)
        map.setTileSource(TileSourceFactory.MAPNIK)
        map.setMultiTouchControls(true)
        map.overlays.add(CopyrightOverlay(this))
        map.fitsSystemWindows = true
        setContentView(map)

        val settings = Settings(this)
        var first: GeoPoint? = null
        Captures.load(this).forEach { item ->
            val place = settings.place(item.uri) ?: return@forEach
            val point = GeoPoint(place.first, place.second)
            if (first == null) first = point
            map.overlays.add(Marker(map).apply {
                position = point
                setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
                setOnMarkerClickListener { _, _ ->
                    startActivity(Intent(this@MapActivity, GalleryActivity::class.java))
                    true
                }
            })
        }
        map.controller.setZoom(if (first == null) 3.0 else 17.0)
        map.controller.setCenter(first ?: GeoPoint(30.0, 70.0))
        if (first == null) {
            Toast.makeText(this, "New photos will appear on this map", Toast.LENGTH_LONG).show()
        }
    }

    override fun onResume() { super.onResume(); map.onResume() }
    override fun onPause() { map.onPause(); super.onPause() }
}
