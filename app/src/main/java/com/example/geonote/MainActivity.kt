package com.example.geonote

import android.Manifest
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
    private val worker = Executors.newSingleThreadExecutor()
    private val overlayThread = HandlerThread("overlay")

    private val permissions = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()) { begin() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        stamp = LocationStamp(applicationContext)
        overlayThread.start()
        buildScreen()
        permissions.launch(arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO,
            Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
    }

    override fun onStart() {
        super.onStart()
        if (granted(Manifest.permission.ACCESS_COARSE_LOCATION)) stamp.start()
    }

    override fun onStop() {
        stamp.stop()
        recording?.stop()
        super.onStop()
    }

    override fun onDestroy() {
        effect?.close()
        overlayThread.quitSafely()
        worker.shutdown()
        super.onDestroy()
    }

    private fun granted(p: String) =
        ContextCompat.checkSelfPermission(this, p) == PackageManager.PERMISSION_GRANTED

    private fun toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_SHORT).show()

    private fun buildScreen() {
        preview = PreviewView(this).apply { scaleType = PreviewView.ScaleType.FIT_CENTER }

        modeButtons = listOf(
            iconButton(R.drawable.ic_quick, "Quick share") { setMode(QUICK) },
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
            setOnClickListener { if (mode == VIDEO) toggleRecording() else takePhoto() }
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
            addView(preview, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
            addView(modes)
            addView(bottom)
        })
        setMode(PHOTO)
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
            preview.viewPort?.let { group.setViewPort(it) }
            val selector = if (front) CameraSelector.DEFAULT_FRONT_CAMERA
                else CameraSelector.DEFAULT_BACK_CAMERA
            try {
                provider.unbindAll()
                provider.bindToLifecycle(this, selector, group.build())
                imageCapture = image
                videoCapture = video
            } catch (e: Exception) {
                toast("Camera failed: ${e.message}")
            }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun mediaValues(type: String, folder: String) = ContentValues().apply {
        val ext = if (type == "video/mp4") "mp4" else "jpg"
        put(MediaStore.MediaColumns.DISPLAY_NAME, "GeoNote_${System.currentTimeMillis()}.$ext")
        put(MediaStore.MediaColumns.MIME_TYPE, type)
        put(MediaStore.MediaColumns.RELATIVE_PATH, "$folder/GeoNote")
    }

    private fun takePhoto() {
        val capture = imageCapture ?: return
        shutter.isEnabled = false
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
                        stamp.draw(Canvas(photo), photo.width.toFloat(), photo.height.toFloat())
                        save(photo)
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

    private fun save(photo: Bitmap): Uri {
        val uri = contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            mediaValues("image/jpeg", Environment.DIRECTORY_PICTURES))!!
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
            .setContentValues(mediaValues("video/mp4", Environment.DIRECTORY_MOVIES))
            .build()
        var pending = capture.output.prepareRecording(this, options)
        if (granted(Manifest.permission.RECORD_AUDIO)) pending = pending.withAudioEnabled()
        recording = pending.start(ContextCompat.getMainExecutor(this)) { event ->
            if (event is VideoRecordEvent.Finalize) {
                recording = null
                drawShutter()
                if (!event.hasError()) {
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
