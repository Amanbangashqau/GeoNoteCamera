package com.example.geonote

import android.Manifest
import android.app.AlertDialog
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.hardware.camera2.CaptureRequest
import android.media.MediaActionSound
import android.util.Rational
import android.view.MotionEvent
import android.view.Surface
import android.view.View
import androidx.camera.camera2.interop.Camera2CameraControl
import androidx.camera.camera2.interop.CaptureRequestOptions
import kotlin.math.atan2
import android.annotation.SuppressLint
import android.content.ContentValues
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.util.Size
import android.content.pm.PackageManager
import android.graphics.*
import android.net.Uri
import android.os.*
import android.provider.MediaStore
import android.view.Gravity
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.*
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.*
import androidx.camera.core.Camera
import androidx.camera.effects.OverlayEffect
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.*
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import java.util.concurrent.Executors

class MainActivity : ComponentActivity() {
    private lateinit var preview: PreviewView
    private lateinit var shutter: ImageButton
    private lateinit var galleryButton: ImageButton
    private lateinit var modeButtons: List<ImageButton>
    private lateinit var stamp: LocationStamp
    private var imageCapture: ImageCapture? = null
    private var videoCapture: VideoCapture<Recorder>? = null
    private var recording: Recording? = null
    private var effect: OverlayEffect? = null
    private var mode = PHOTO
    private var front = false
    private lateinit var settings: Settings
    private lateinit var guide: GuideView
    private lateinit var panel: LinearLayout
    private lateinit var flashButton: ImageButton
    private var camera: Camera? = null
    private var timer: CountDownTimer? = null
    private val sound = MediaActionSound()
    private val levelListener = object : SensorEventListener {
        override fun onSensorChanged(e: SensorEvent) {
            guide.level = Math.toDegrees(atan2(e.values[0], e.values[1]).toDouble()).toFloat()
        }
        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
    }
    private val worker = Executors.newSingleThreadExecutor()
    private val overlayThread = HandlerThread("overlay")

    private val permissions = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()) { begin() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        stamp = LocationStamp(applicationContext)
        overlayThread.start()
        settings = Settings(this)
        stamp.note = settings.text("note")
        buildScreen()
        permissions.launch(arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO,
            Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
    }

    override fun onStart() {
        super.onStart()
        if (granted(Manifest.permission.ACCESS_COARSE_LOCATION)) stamp.start()
    }

    override fun onStop() {
        timer?.cancel()
        timer = null
        guide.countdown = 0
        stamp.stop()
        recording?.stop()
        super.onStop()
    }

    override fun onDestroy() {
        effect?.close()
        overlayThread.quitSafely()
        worker.shutdown()
        sound.release()
        super.onDestroy()
    }

    private fun granted(p: String) =
        ContextCompat.checkSelfPermission(this, p) == PackageManager.PERMISSION_GRANTED

    private fun toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_SHORT).show()

    private fun buildScreen() {
        preview = PreviewView(this).apply { scaleType = PreviewView.ScaleType.FIT_CENTER }
        guide = GuideView(this)
        preview.setOnTouchListener { view, event ->
            if (event.action == MotionEvent.ACTION_UP) {
                view.performClick()
                if (panel.visibility == View.VISIBLE) panel.visibility = View.GONE
                else if (settings.int("focus") == 1) focusAt(event.x, event.y)
            }
            true
        }
        panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.argb(210, 0, 0, 0))
            visibility = View.GONE
        }

        modeButtons = listOf(
            iconButton(R.drawable.ic_share, "Quick share") { setMode(QUICK) },
            iconButton(R.drawable.ic_camera, "Photo") { setMode(PHOTO) },
            iconButton(R.drawable.ic_video, "Video") { setMode(VIDEO) })
        val report = iconButton(R.drawable.ic_report, "PDF report") { openGallery(true) }
        val modes = LinearLayout(this).apply {
            gravity = Gravity.CENTER
            (modeButtons + report).forEach {
                addView(it, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            }
        }

        shutter = ImageButton(this).apply {
            setOnClickListener { onShutter() }
        }
        galleryButton = iconButton(R.drawable.ic_gallery, "Gallery") { openGallery(false) }
        val flip = iconButton(R.drawable.ic_flip, "Switch camera") {
            if (recording == null) { front = !front; startCamera() }
        }
        val bottom = LinearLayout(this).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(8), 0, dp(16))
            listOf(galleryButton to 60, shutter to 76, flip to 60).forEach { (view, size) ->
                val slot = FrameLayout(context)
                slot.addView(view, FrameLayout.LayoutParams(dp(size), dp(size), Gravity.CENTER))
                addView(slot, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            }
        }

        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.BLACK)
            fitsSystemWindows = true
            addView(topBar())
            addView(FrameLayout(context).apply {
                addView(preview, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
                addView(guide, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
                addView(panel, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.TOP))
            }, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
            addView(modes)
            addView(bottom)
        })
        setMode(PHOTO)
    }

    private fun topBar() = LinearLayout(this).apply {
        flashButton = iconButton(R.drawable.ic_flash_off, "Flash") {
            settings.set("flash", (settings.int("flash") + 1) % 3)
            applyFlash()
        }
        listOf(
            iconButton(R.drawable.ic_tune, "Camera options") {
                if (panel.visibility == View.VISIBLE) panel.visibility = View.GONE
                else { buildPanel(); panel.visibility = View.VISIBLE }
            },
            flashButton,
            iconButton(R.drawable.ic_folder, "Save folder") { chooseFolder() },
            iconButton(R.drawable.ic_map, "Photos on map") {
                startActivity(Intent(this@MainActivity, MapActivity::class.java))
            },
            iconButton(R.drawable.ic_name, "File name") { chooseNaming() }
        ).forEach { addView(it, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f)) }
    }

    private fun applyFlash() {
        val flash = settings.int("flash")
        flashButton.setImageResource(when (flash) {
            1 -> R.drawable.ic_flash_auto
            2 -> R.drawable.ic_flash_on
            else -> R.drawable.ic_flash_off
        })
        imageCapture?.flashMode = when (flash) {
            1 -> ImageCapture.FLASH_MODE_AUTO
            2 -> ImageCapture.FLASH_MODE_ON
            else -> ImageCapture.FLASH_MODE_OFF
        }
    }

    private fun buildPanel() {
        panel.removeAllViews()
        fun option(key: String, names: List<String>, changed: () -> Unit = {}) =
            Button(this).apply {
                text = names[settings.int(key) % names.size]
                isAllCaps = false
                textSize = 12f
                setOnClickListener {
                    if (recording != null) return@setOnClickListener
                    settings.set(key, (settings.int(key) + 1) % names.size)
                    text = names[settings.int(key)]
                    changed()
                }
            }
        val note = Button(this).apply {
            text = "Add text"
            isAllCaps = false
            textSize = 12f
            setOnClickListener {
                askText("Text on stamp", settings.text("note")) {
                    settings.set("note", it)
                    stamp.note = it
                }
            }
        }
        val options = listOf(
            option("ratio", listOf("Ratio 3:4", "Ratio 9:16")) { startCamera() },
            option("grid", listOf("Grid off", "Grid on")) { applyGuides() },
            option("timer", listOf("Timer off", "Timer 3s", "Timer 10s")),
            option("focus", listOf("Focus auto", "Focus tap")) { camera?.cameraControl?.cancelFocusAndMetering() },
            option("level", listOf("Level off", "Level on")) { applyGuides() },
            option("mute", listOf("Sound on", "Sound off")),
            option("wb", listOf("WB auto", "WB daylight", "WB cloudy", "WB warm light", "WB tube light")) {
                applyWhiteBalance()
            },
            note)
        options.chunked(2).forEach { pair ->
            panel.addView(LinearLayout(this).apply {
                pair.forEach { addView(it, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f)) }
            })
        }
    }

    private fun applyGuides() {
        guide.ratio = if (settings.int("ratio") == 1) 9f / 16f else 3f / 4f
        guide.grid = settings.int("grid") == 1
        val sensors = getSystemService(SensorManager::class.java)
        sensors.unregisterListener(levelListener)
        guide.level = null
        if (settings.int("level") == 1) {
            sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)?.let {
                sensors.registerListener(levelListener, it, SensorManager.SENSOR_DELAY_UI)
            }
        }
    }

    private fun applyWhiteBalance() {
        val control = camera?.cameraControl ?: return
        val value = intArrayOf(
            CaptureRequest.CONTROL_AWB_MODE_AUTO,
            CaptureRequest.CONTROL_AWB_MODE_DAYLIGHT,
            CaptureRequest.CONTROL_AWB_MODE_CLOUDY_DAYLIGHT,
            CaptureRequest.CONTROL_AWB_MODE_INCANDESCENT,
            CaptureRequest.CONTROL_AWB_MODE_FLUORESCENT)[settings.int("wb")]
        Camera2CameraControl.from(control).captureRequestOptions = CaptureRequestOptions.Builder()
            .setCaptureRequestOption(CaptureRequest.CONTROL_AWB_MODE, value)
            .build()
    }

    private fun focusAt(x: Float, y: Float) {
        val point = preview.meteringPointFactory.createPoint(x, y)
        camera?.cameraControl?.startFocusAndMetering(
            FocusMeteringAction.Builder(point).disableAutoCancel().build())
    }

    private fun askText(title: String, value: String, done: (String) -> Unit) {
        val input = EditText(this).apply { setText(value) }
        AlertDialog.Builder(this).setTitle(title).setView(input)
            .setPositiveButton("Save") { _, _ -> done(input.text.toString().trim()) }
            .setNegativeButton("Cancel", null).show()
    }

    private fun chooseFolder() {
        val names = listOf("Default") + settings.folders
        val current = names.indexOf(settings.text("folder")).coerceAtLeast(0)
        val original = if (settings.int("original") == 1) "on" else "off"
        AlertDialog.Builder(this).setTitle("Save folder")
            .setSingleChoiceItems(names.toTypedArray(), current) { dialog, i ->
                settings.set("folder", if (i == 0) "" else names[i])
                dialog.dismiss()
            }
            .setPositiveButton("New folder") { _, _ ->
                askText("Folder name", "") {
                    val name = settings.clean(it).replace(".", " ").trim().take(30)
                    if (name.isNotEmpty()) {
                        settings.folders = (settings.folders + name).distinct()
                        settings.set("folder", name)
                    }
                }
            }
            .setNeutralButton("Save originals: $original") { _, _ ->
                settings.set("original", 1 - settings.int("original"))
                toast(if (settings.int("original") == 1) "An unstamped copy will also be saved"
                    else "Only the stamped photo will be saved")
            }
            .show()
    }

    private fun chooseNaming() {
        val names = arrayOf("Date and time", "Sequence number", "Custom name", "Address",
            "Latitude and longitude")
        AlertDialog.Builder(this).setTitle("File name")
            .setSingleChoiceItems(names, settings.int("naming")) { dialog, i ->
                settings.set("naming", i)
                dialog.dismiss()
                if (i == 2) askText("Custom name", settings.text("prefix")) { settings.set("prefix", it) }
            }
            .show()
    }

    private fun onShutter() {
        if (timer != null) {
            timer?.cancel()
            timer = null
            guide.countdown = 0
            return
        }
        panel.visibility = View.GONE
        val seconds = intArrayOf(0, 3, 10)[settings.int("timer")]
        if (seconds == 0 || recording != null) return fire()
        timer = object : CountDownTimer(seconds * 1000L, 200) {
            override fun onTick(left: Long) { guide.countdown = ((left + 999) / 1000).toInt() }
            override fun onFinish() {
                guide.countdown = 0
                timer = null
                fire()
            }
        }.start()
    }

    private fun fire() = if (mode == VIDEO) toggleRecording() else takePhoto()

    private fun play(which: Int) {
        if (settings.int("mute") == 0) sound.play(which)
    }

    private fun setMode(new: Int) {
        if (recording != null) return
        mode = new
        modeButtons.forEachIndexed { i, button ->
            button.imageTintList = ColorStateList.valueOf(if (i == new) AMBER else Color.WHITE)
        }
        shutter.contentDescription = if (new == VIDEO) "Record" else "Take photo"
        drawShutter()
    }

    private fun drawShutter() {
        shutter.background = GradientDrawable().apply {
            shape = if (recording != null) GradientDrawable.RECTANGLE else GradientDrawable.OVAL
            cornerRadius = dp(14).toFloat()
            setColor(when (mode) { VIDEO -> Color.RED; QUICK -> AMBER; else -> Color.WHITE })
            setStroke(dp(4), Color.GRAY)
        }
    }

    private fun openGallery(report: Boolean) {
        startActivity(Intent(this, GalleryActivity::class.java).putExtra("report", report))
    }

    override fun onResume() {
        super.onResume()
        showLastThumbnail()
        applyGuides()
        applyFlash()
    }

    override fun onPause() {
        getSystemService(SensorManager::class.java).unregisterListener(levelListener)
        super.onPause()
    }

    /** The gallery button shows the newest capture, or the gallery icon if there is none. */
    private fun showLastThumbnail() {
        worker.execute {
            val thumb = runCatching {
                Captures.load(this).firstOrNull()
                    ?.let { contentResolver.loadThumbnail(it.uri, Size(200, 200), null) }
            }.getOrNull()
            runOnUiThread {
                if (thumb != null) {
                    galleryButton.imageTintList = null
                    galleryButton.scaleType = ImageView.ScaleType.CENTER_CROP
                    galleryButton.setImageBitmap(thumb)
                } else {
                    galleryButton.imageTintList = ColorStateList.valueOf(Color.WHITE)
                    galleryButton.scaleType = ImageView.ScaleType.CENTER
                    galleryButton.setImageResource(R.drawable.ic_gallery)
                }
            }
        }
    }

    private fun begin() {
        if (!granted(Manifest.permission.CAMERA)) return toast("Camera permission is needed")
        if (granted(Manifest.permission.ACCESS_COARSE_LOCATION)) stamp.start()
        else toast("Without location permission, photos show no place")
        preview.post { startCamera() }
    }

    private fun startCamera() {
        if (!granted(Manifest.permission.CAMERA)) return
        val future = ProcessCameraProvider.getInstance(this)
        future.addListener({
            val provider = future.get()
            val view = Preview.Builder().build()
                .also { it.setSurfaceProvider(preview.surfaceProvider) }
            val image = ImageCapture.Builder().build()
            val video = VideoCapture.withOutput(Recorder.Builder()
                .setQualitySelector(QualitySelector.from(Quality.HD,
                    FallbackStrategy.lowerQualityOrHigherThan(Quality.HD)))
                .build())

            // Draws the stamp on the live preview and on recorded video.
            effect?.close()
            val overlay = OverlayEffect(
                CameraEffect.PREVIEW or CameraEffect.VIDEO_CAPTURE, 0,
                Handler(overlayThread.looper)) { it.printStackTrace() }
            overlay.setOnDrawListener { frame ->
                val canvas = frame.overlayCanvas
                canvas.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR)
                val crop = frame.cropRect
                val sideways = frame.rotationDegrees % 180 != 0
                val w = (if (sideways) crop.height() else crop.width()).toFloat()
                val h = (if (sideways) crop.width() else crop.height()).toFloat()
                val matrix = Matrix()
                matrix.setTranslate(-w / 2, -h / 2)
                if (frame.isMirroring) matrix.postScale(-1f, 1f)
                matrix.postRotate(-frame.rotationDegrees.toFloat())
                matrix.postTranslate(crop.exactCenterX(), crop.exactCenterY())
                canvas.setMatrix(matrix)
                stamp.draw(canvas, w, h)
                true
            }
            effect = overlay

            val group = UseCaseGroup.Builder()
                .addUseCase(view).addUseCase(image).addUseCase(video)
                .addEffect(overlay)
            val shape = if (settings.int("ratio") == 1) Rational(9, 16) else Rational(3, 4)
            val rotation = preview.display?.rotation ?: Surface.ROTATION_0
            group.setViewPort(ViewPort.Builder(shape, rotation).build())
            val selector = if (front) CameraSelector.DEFAULT_FRONT_CAMERA
                else CameraSelector.DEFAULT_BACK_CAMERA
            try {
                provider.unbindAll()
                camera = provider.bindToLifecycle(this, selector, group.build())
                imageCapture = image
                videoCapture = video
                applyFlash()
                applyWhiteBalance()
            } catch (e: Exception) {
                toast("Camera failed: ${e.message}")
            }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun mediaValues(type: String, name: String, path: String) = ContentValues().apply {
        val ext = if (type == "video/mp4") "mp4" else "jpg"
        put(MediaStore.MediaColumns.DISPLAY_NAME, "$name.$ext")
        put(MediaStore.MediaColumns.MIME_TYPE, type)
        put(MediaStore.MediaColumns.RELATIVE_PATH, path)
    }

    private fun newName(): String {
        val fix = stamp.location
        return settings.fileName(stamp.address, fix?.latitude, fix?.longitude)
    }

    private fun remember(uri: Uri) {
        stamp.location?.let { settings.savePlace(uri, it.latitude, it.longitude) }
    }

    private fun takePhoto() {
        val capture = imageCapture ?: return
        shutter.isEnabled = false
        play(MediaActionSound.SHUTTER_CLICK)
        capture.takePicture(worker, object : ImageCapture.OnImageCapturedCallback() {
            override fun onCaptureSuccess(image: ImageProxy) {
                val result = runCatching {
                    image.use {
                        val crop = it.cropRect
                        val matrix = Matrix()
                        matrix.postRotate(it.imageInfo.rotationDegrees.toFloat())
                        if (front) matrix.postScale(-1f, 1f)
                        val photo = Bitmap.createBitmap(it.toBitmap(), crop.left, crop.top,
                            crop.width(), crop.height(), matrix, true)
                            .copy(Bitmap.Config.ARGB_8888, true)
                        val name = newName()
                        if (settings.int("original") == 1) {
                            save(photo, "${name}_original",
                                Environment.DIRECTORY_PICTURES + "/GeoNote-originals/")
                        }
                        stamp.draw(Canvas(photo), photo.width.toFloat(), photo.height.toFloat())
                        save(photo, name, settings.path(Environment.DIRECTORY_PICTURES))
                            .also { saved -> remember(saved) }
                    }
                }
                runOnUiThread {
                    shutter.isEnabled = true
                    result.onSuccess { uri ->
                        showLastThumbnail()
                        if (mode == QUICK) Captures.share(this@MainActivity, listOf(uri), "image/jpeg")
                        else toast("Photo saved")
                    }
                        .onFailure { e -> toast("Could not save: ${e.message}") }
                }
            }

            override fun onError(exception: ImageCaptureException) {
                runOnUiThread { shutter.isEnabled = true; toast("Capture failed") }
            }
        })
    }

    private fun save(photo: Bitmap, name: String, path: String): Uri {
        val uri = contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            mediaValues("image/jpeg", name, path))!!
        contentResolver.openOutputStream(uri)!!.use {
            check(photo.compress(Bitmap.CompressFormat.JPEG, 92, it))
        }
        return uri
    }

    @SuppressLint("MissingPermission")
    private fun toggleRecording() {
        recording?.let { it.stop(); return }
        val capture = videoCapture ?: return
        val options = MediaStoreOutputOptions
            .Builder(contentResolver, MediaStore.Video.Media.EXTERNAL_CONTENT_URI)
            .setContentValues(mediaValues("video/mp4", newName(),
                settings.path(Environment.DIRECTORY_MOVIES)))
            .build()
        var pending = capture.output.prepareRecording(this, options)
        if (granted(Manifest.permission.RECORD_AUDIO)) pending = pending.withAudioEnabled()
        play(MediaActionSound.START_VIDEO_RECORDING)
        camera?.cameraControl?.enableTorch(settings.int("flash") == 2)
        recording = pending.start(ContextCompat.getMainExecutor(this)) { event ->
            if (event is VideoRecordEvent.Finalize) {
                recording = null
                drawShutter()
                play(MediaActionSound.STOP_VIDEO_RECORDING)
                camera?.cameraControl?.enableTorch(false)
                if (!event.hasError()) {
                    remember(event.outputResults.outputUri)
                    showLastThumbnail()
                    toast("Video saved")
                } else toast("Recording error ${event.error}")
            }
        }
        drawShutter()
    }

    private companion object {
        const val QUICK = 0
        const val PHOTO = 1
        const val VIDEO = 2
    }
}
