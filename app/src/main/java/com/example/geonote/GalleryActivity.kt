package com.example.geonote

import android.app.AlertDialog
import android.app.Dialog
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.util.LruCache
import android.util.Size
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowInsetsController
import android.widget.*
import androidx.activity.ComponentActivity
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

class GalleryActivity : ComponentActivity() {
    private var all = listOf<Capture>()
    private var rows = listOf<Any>() // a String is a date header, otherwise a Capture
    private var filter = 0
    private var reportMode = false
    private val selected = linkedSetOf<Capture>()
    private val worker = Executors.newFixedThreadPool(3)
    private val cache = LruCache<String, android.graphics.Bitmap>(60)

    private lateinit var title: TextView
    private lateinit var actions: LinearLayout
    private lateinit var tabs: LinearLayout
    private lateinit var empty: TextView
    private val adapter = Grid()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        reportMode = intent.getBooleanExtra("report", false)
        window.statusBarColor = Color.WHITE
        window.navigationBarColor = Color.BLACK

        title = TextView(this).apply { textSize = 22f; setTextColor(Color.BLACK) }
        actions = LinearLayout(this)
        val bar = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(iconButton(R.drawable.ic_back, "Back", Color.BLACK) { finish() })
            addView(title, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            addView(actions)
        }
        tabs = LinearLayout(this).apply { setPadding(dp(12), dp(4), dp(12), dp(8)) }
        val grid = RecyclerView(this)
        val layout = GridLayoutManager(this, 3)
        layout.spanSizeLookup = object : GridLayoutManager.SpanSizeLookup() {
            override fun getSpanSize(position: Int) = if (rows[position] is String) 3 else 1
        }
        grid.layoutManager = layout
        grid.adapter = adapter
        empty = TextView(this).apply { textSize = 16f; gravity = Gravity.CENTER; setTextColor(Color.GRAY) }

        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.WHITE)
            fitsSystemWindows = true
            addView(bar)
            addView(tabs)
            addView(empty, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            addView(grid, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        })
        if (Build.VERSION.SDK_INT >= 30) {
            val light = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
            window.insetsController?.setSystemBarsAppearance(light, light)
        }
    }

    override fun onResume() {
        super.onResume()
        all = Captures.load(this)
        selected.retainAll(all.toSet())
        refresh()
    }

    override fun onDestroy() {
        worker.shutdownNow()
        super.onDestroy()
    }

    private fun refresh() {
        val shown = all.filter {
            when {
                reportMode || filter == 1 -> !it.video
                filter == 2 -> it.video
                else -> true
            }
        }
        val day = SimpleDateFormat("d MMM yyyy", Locale.getDefault())
        rows = shown.groupBy { day.format(Date(it.time)) }
            .flatMap { (date, items) -> listOf<Any>("$date   (${items.size})") + items }
        empty.text = if (shown.isEmpty()) "Nothing captured yet" else ""
        empty.visibility = if (shown.isEmpty()) View.VISIBLE else View.GONE

        title.text = when {
            selected.isNotEmpty() -> "${selected.size} selected"
            reportMode -> "Select photos"
            else -> "My Captures"
        }
        buildActions()
        buildTabs()
        adapter.notifyDataSetChanged()
    }

    private fun buildActions() {
        actions.removeAllViews()
        if (selected.isEmpty()) {
            if (!reportMode) actions.addView(iconButton(R.drawable.ic_report, "New report", ACCENT) {
                reportMode = true
                refresh()
            })
            return
        }
        if (selected.all { !it.video }) {
            actions.addView(iconButton(R.drawable.ic_report, "Create PDF report", ACCENT) { askTitle() })
        }
        if (!reportMode) {
            actions.addView(iconButton(R.drawable.ic_share, "Share", Color.BLACK) {
                val type = if (selected.all { it.video }) "video/*"
                    else if (selected.none { it.video }) "image/*" else "*/*"
                Captures.share(this, selected.map { it.uri }, type)
            })
            actions.addView(iconButton(R.drawable.ic_delete, "Delete", Color.BLACK) { confirmDelete() })
        }
    }

    private fun buildTabs() {
        tabs.removeAllViews()
        tabs.visibility = if (reportMode) View.GONE else View.VISIBLE
        listOf("All", "Photos", "Videos").forEachIndexed { i, name ->
            val tab = TextView(this).apply {
                text = name
                textSize = 15f
                gravity = Gravity.CENTER
                setPadding(0, dp(10), 0, dp(10))
                setTextColor(if (i == filter) Color.WHITE else Color.BLACK)
                background = GradientDrawable().apply {
                    cornerRadius = dp(20).toFloat()
                    setColor(if (i == filter) ACCENT else Color.rgb(236, 244, 243))
                }
                setOnClickListener { filter = i; selected.clear(); refresh() }
            }
            tabs.addView(tab, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply {
                setMargins(dp(4), 0, dp(4), 0)
            })
        }
    }

    private fun toggle(item: Capture) {
        if (!selected.remove(item)) selected.add(item)
        refresh()
    }

    private fun confirmDelete() {
        AlertDialog.Builder(this).setTitle("Delete ${selected.size} item(s)?")
            .setPositiveButton("Delete") { _, _ ->
                selected.forEach { runCatching { contentResolver.delete(it.uri, null, null) } }
                selected.clear()
                all = Captures.load(this)
                refresh()
            }
            .setNegativeButton("Cancel", null).show()
    }

    private fun askTitle() {
        val input = EditText(this).apply { hint = "Report title" }
        val photos = selected.map { it.uri }
        AlertDialog.Builder(this).setTitle("New report").setView(input)
            .setPositiveButton("Create") { _, _ ->
                val name = input.text.toString().ifBlank { "Photo report" }
                worker.execute {
                    val result = runCatching { PdfReport.create(applicationContext, name, photos) }
                    runOnUiThread {
                        result.onSuccess { Captures.share(this, listOf(it), "application/pdf") }
                            .onFailure {
                                Toast.makeText(this, "Report failed: ${it.message}", Toast.LENGTH_LONG).show()
                            }
                    }
                }
            }
            .setNegativeButton("Cancel", null).show()
    }

    private fun view(item: Capture) {
        val dialog = Dialog(this, android.R.style.Theme_Black_NoTitleBar_Fullscreen)
        val frame = FrameLayout(this)
        val center = FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT, Gravity.CENTER)
        if (item.video) {
            val video = VideoView(this)
            video.setVideoURI(item.uri)
            val controls = MediaController(this)
            controls.setAnchorView(video)
            video.setMediaController(controls)
            frame.addView(video, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.CENTER))
            video.start()
        } else {
            frame.addView(ImageView(this).apply { setImageURI(item.uri) }, center)
        }
        frame.addView(iconButton(R.drawable.ic_share, "Share") {
            Captures.share(this, listOf(item.uri), item.type)
        }, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.TOP or Gravity.END))
        frame.addView(iconButton(R.drawable.ic_back, "Back") { dialog.dismiss() },
            FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.TOP or Gravity.START))
        frame.fitsSystemWindows = true
        dialog.setContentView(frame)
        dialog.show()
    }

    private inner class Holder(view: View) : RecyclerView.ViewHolder(view)

    private inner class Grid : RecyclerView.Adapter<Holder>() {
        override fun getItemCount() = rows.size
        override fun getItemViewType(position: Int) = if (rows[position] is String) 0 else 1

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
            val context = parent.context
            if (viewType == 0) {
                return Holder(TextView(context).apply {
                    textSize = 17f
                    setTextColor(Color.BLACK)
                    setPadding(dp(16), dp(14), dp(16), dp(8))
                    layoutParams = RecyclerView.LayoutParams(MATCH_PARENT, WRAP_CONTENT)
                })
            }
            val side = (parent.width / 3).coerceAtLeast(dp(100))
            val cell = FrameLayout(context).apply {
                layoutParams = RecyclerView.LayoutParams(MATCH_PARENT, side)
                setPadding(dp(3), dp(3), dp(3), dp(3))
                addView(ImageView(context).apply { scaleType = ImageView.ScaleType.CENTER_CROP })
                addView(ImageView(context).apply { setImageResource(R.drawable.ic_play) },
                    FrameLayout.LayoutParams(dp(36), dp(36), Gravity.CENTER))
                addView(TextView(context).apply {
                    text = "\u2713"
                    textSize = 18f
                    gravity = Gravity.CENTER
                    setTextColor(Color.WHITE)
                    background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(ACCENT) }
                }, FrameLayout.LayoutParams(dp(28), dp(28), Gravity.TOP or Gravity.END))
            }
            return Holder(cell)
        }

        override fun onBindViewHolder(holder: Holder, position: Int) {
            val row = rows[position]
            if (row is String) {
                (holder.itemView as TextView).text = row
                return
            }
            val item = row as Capture
            val cell = holder.itemView as FrameLayout
            val image = cell.getChildAt(0) as ImageView
            cell.getChildAt(1).visibility = if (item.video) View.VISIBLE else View.GONE
            cell.getChildAt(2).visibility = if (item in selected) View.VISIBLE else View.GONE
            cell.contentDescription = if (item.video) "Video" else "Photo"

            val key = item.uri.toString()
            image.tag = key
            image.setImageBitmap(cache.get(key))
            if (cache.get(key) == null) worker.execute {
                val thumb = runCatching {
                    contentResolver.loadThumbnail(item.uri, Size(360, 360), null)
                }.getOrNull() ?: return@execute
                cache.put(key, thumb)
                runOnUiThread { if (image.tag == key) image.setImageBitmap(thumb) }
            }
            cell.setOnClickListener {
                if (reportMode || selected.isNotEmpty()) toggle(item) else view(item)
            }
            cell.setOnLongClickListener { toggle(item); true }
        }
    }
}
