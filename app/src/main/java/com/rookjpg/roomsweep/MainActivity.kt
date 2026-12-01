package com.rookjpg.roomsweep

import android.Manifest
import android.app.AlertDialog
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Surface
import android.view.ViewGroup
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import com.rookjpg.roomsweep.alert.Alerts
import com.rookjpg.roomsweep.lens.DetectionOverlay
import com.rookjpg.roomsweep.lens.LensAnalyzer
import com.rookjpg.roomsweep.lens.LensResult
import com.rookjpg.roomsweep.net.LanScanner
import com.rookjpg.roomsweep.sensors.MagneticMonitor
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import kotlin.math.abs

/**
 * One screen: camera preview, a status line, four sweep modes and a log.
 *
 * The interface is built in code rather than XML so the whole app is a handful
 * of readable Kotlin files with no generated binding layer.
 */
class MainActivity : ComponentActivity() {

    private val bgColor = Color.parseColor("#FF07090C")
    private val muted = Color.parseColor("#FF9AA4B2")
    private val accent = Color.parseColor("#FF38E1B0")
    private val alertRed = Color.parseColor("#FFFF3B30")
    private val warnAmber = Color.parseColor("#FFFFB020")

    private val matchParent = ViewGroup.LayoutParams.MATCH_PARENT
    private val wrapContent = ViewGroup.LayoutParams.WRAP_CONTENT

    private lateinit var previewView: PreviewView
    private lateinit var overlay: DetectionOverlay
    private lateinit var statusText: TextView
    private lateinit var logText: TextView
    private lateinit var alerts: Alerts

    private val cameraExecutor: ExecutorService = Executors.newSingleThreadExecutor()
    private val networkExecutor: ExecutorService = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())

    private var imageAnalysis: ImageAnalysis? = null
    private var camera: Camera? = null
    private var magneticMonitor: MagneticMonitor? = null

    private var currentMode: LensAnalyzer.Mode = LensAnalyzer.Mode.IR_BLOOM
    private var magneticRunning = false
    private var scanning = false

    private var lastBeepAt = 0L
    private var lastStatusAt = 0L
    private var lastMagneticAlertAt = 0L

    private val cameraPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            startCamera()
        } else {
            status("Camera permission is required for the lens scan.", warnAmber)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        alerts = Alerts(this)
        buildUi()

        val granted = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.CAMERA
        ) == PackageManager.PERMISSION_GRANTED

        if (granted) {
            startCamera()
        } else {
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        magneticMonitor?.stop()
        cameraExecutor.shutdown()
        networkExecutor.shutdown()
        alerts.release()
    }

    // ---------------------------------------------------------------- layout

    private fun buildUi() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(bgColor)
        }

        root.addView(
            TextView(this).apply {
                text = "RoomSweep"
                setTextColor(accent)
                textSize = 22f
                setPadding(dp(20), dp(22), dp(20), dp(2))
            }
        )

        statusText = TextView(this).apply {
            text = "Starting up"
            setTextColor(muted)
            textSize = 14f
            setPadding(dp(20), dp(4), dp(20), dp(10))
        }
        root.addView(statusText)

        val previewFrame = FrameLayout(this)

        previewView = PreviewView(this).apply {
            scaleType = PreviewView.ScaleType.FILL_CENTER
            // TextureView, so the detection box can be drawn on top of the preview.
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        }
        previewFrame.addView(previewView, FrameLayout.LayoutParams(matchParent, matchParent))

        overlay = DetectionOverlay(this)
        previewFrame.addView(overlay, FrameLayout.LayoutParams(matchParent, matchParent))

        root.addView(previewFrame, LinearLayout.LayoutParams(matchParent, 0, 1f))

        val controls = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(4))
        }
        controls.addView(
            buttonRow(
                makeButton("IR lens") { switchMode(LensAnalyzer.Mode.IR_BLOOM) },
                makeButton("Torch glint") { switchMode(LensAnalyzer.Mode.TORCH_GLINT) }
            )
        )
        controls.addView(
            buttonRow(
                makeButton("Magnetic") { toggleMagnetic() },
                makeButton("Network") { confirmNetworkScan() }
            )
        )
        root.addView(controls)

        logText = TextView(this).apply {
            text = ""
            setTextColor(muted)
            textSize = 12f
            setPadding(dp(20), dp(8), dp(20), dp(16))
            setTextIsSelectable(true)
        }
        root.addView(
            ScrollView(this).apply { addView(logText) },
            LinearLayout.LayoutParams(matchParent, dp(150))
        )

        setContentView(root)
    }

    private fun makeButton(label: String, action: () -> Unit): Button {
        return Button(this).apply {
            text = label
            isAllCaps = false
            textSize = 13f
            setTextColor(bgColor)
            setBackgroundColor(accent)
            setOnClickListener { action() }
        }
    }

    private fun buttonRow(vararg buttons: Button): LinearLayout {
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        buttons.forEachIndexed { index, button ->
            val params = LinearLayout.LayoutParams(0, wrapContent, 1f)
            if (index > 0) params.marginStart = dp(8)
            row.addView(button, params)
        }
        return row
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    // ---------------------------------------------------------------- camera

    private fun startCamera() {
        status("Starting camera", muted)
        val providerFuture = ProcessCameraProvider.getInstance(this)

        providerFuture.addListener({
            try {
                val provider = providerFuture.get()

                val preview = Preview.Builder().build().also {
                    it.setSurfaceProvider(previewView.surfaceProvider)
                }

                val analysis = ImageAnalysis.Builder()
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
                    .build()

                provider.unbindAll()
                camera = provider.bindToLifecycle(
                    this,
                    CameraSelector.DEFAULT_BACK_CAMERA,
                    preview,
                    analysis
                )
                imageAnalysis = analysis
                switchMode(currentMode)
            } catch (t: Throwable) {
                status("Camera failed to start: ${t.message}", warnAmber)
            }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun switchMode(mode: LensAnalyzer.Mode) {
        currentMode = mode
        val analysis = imageAnalysis ?: return

        analysis.setAnalyzer(cameraExecutor, LensAnalyzer(mode) { result -> onLensResult(result) })
        camera?.cameraControl?.enableTorch(mode == LensAnalyzer.Mode.TORCH_GLINT)

        if (magneticRunning) toggleMagnetic()

        if (mode == LensAnalyzer.Mode.IR_BLOOM) {
            status("IR sweep. Darken the room, then turn slowly until it beeps.", muted)
        } else {
            status("Torch glint sweep. Move slowly over vents, mirrors and smoke detectors.", muted)
        }
    }

    private fun rotationDegrees(): Int {
        return when (imageAnalysis?.targetRotation) {
            Surface.ROTATION_90 -> 90
            Surface.ROTATION_180 -> 180
            Surface.ROTATION_270 -> 270
            else -> 0
        }
    }

    /**
     * Called on the camera analysis thread. Anything that touches a view is
     * posted back to the main thread.
     */
    private fun onLensResult(result: LensResult) {
        val now = SystemClock.elapsedRealtime()
        val rotation = rotationDegrees()

        mainHandler.post {
            overlay.update(result.cluster, result.frameWidth, result.frameHeight, rotation)
        }

        val box = result.cluster
        if (box == null) {
            if (now - lastStatusAt > 800L) {
                lastStatusAt = now
                mainHandler.post { status(result.note, muted) }
            }
            return
        }

        val frameArea = result.frameWidth.toFloat() * result.frameHeight.toFloat()
        val boxArea = box.width() * box.height()
        val areaFraction = if (frameArea <= 0f) 0f else boxArea / frameArea

        // A bigger candidate fills more of the frame, which means it is closer,
        // so the beeps come faster. That is the "turn toward it" feedback.
        val normalised = (areaFraction / 0.06f).coerceIn(0f, 1f)
        val interval = (700L - (normalised * 560f).toLong()).coerceAtLeast(140L)

        if (now - lastBeepAt >= interval) {
            lastBeepAt = now
            if (normalised > 0.6f) alerts.pulse() else alerts.beep()
            mainHandler.post { status(result.note, alertRed) }
        }
    }

    // ------------------------------------------------------------- magnetic

    private fun toggleMagnetic() {
        if (magneticRunning) {
            magneticMonitor?.stop()
            magneticRunning = false
            status("Magnetic sweep stopped.", muted)
            return
        }

        val monitor = MagneticMonitor(this) { magnitude, delta, baseline ->
            val now = SystemClock.elapsedRealtime()
            if (abs(delta) >= 55f && now - lastMagneticAlertAt > 900L) {
                lastMagneticAlertAt = now
                alerts.beep()
                mainHandler.post {
                    status(
                        "Magnetic spike %+.0f uT over ambient. Look closer here.".format(delta),
                        alertRed
                    )
                    appendLog(
                        "mag %.0f uT  ambient %.0f uT  delta %+.0f uT"
                            .format(magnitude, baseline, delta)
                    )
                }
            } else if (now - lastStatusAt > 1200L) {
                lastStatusAt = now
                mainHandler.post {
                    status("Magnetic %.0f uT  ambient %.0f uT".format(magnitude, baseline), muted)
                }
            }
        }

        if (!monitor.isAvailable) {
            status("This phone has no magnetometer.", warnAmber)
            return
        }

        magneticMonitor = monitor
        if (monitor.start()) {
            magneticRunning = true
            status("Magnetic sweep. Hold the phone flat and move it slowly over surfaces.", muted)
        } else {
            status("Could not start the magnetometer.", warnAmber)
        }
    }

    // -------------------------------------------------------------- network

    private fun confirmNetworkScan() {
        if (scanning) return

        AlertDialog.Builder(this)
            .setTitle("Scan this network?")
            .setMessage(
                "RoomSweep will try a few common camera ports on every address in this " +
                    "network, up to 254 devices.\n\n" +
                    "Only scan a network you own or are authorised to test. Probing " +
                    "devices that are not yours can break rules or the law, including on " +
                    "hotel and cafe Wi-Fi.\n\n" +
                    "A camera that is not on the network will not be found this way. " +
                    "Most hidden cameras are not on the network."
            )
            .setPositiveButton("Scan") { _, _ -> runNetworkScan() }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun runNetworkScan() {
        if (LanScanner.localIpv4() == null) {
            status("Not on a Wi-Fi network, so there is nothing to scan.", warnAmber)
            return
        }

        scanning = true
        status("Scanning the local network. This can take a minute.", muted)
        appendLog("network scan started")

        networkExecutor.execute {
            val findings = LanScanner.scan { checked, total ->
                if (checked % 50 == 0 || checked == total) {
                    mainHandler.post {
                        status("Network scan: $checked / $total addresses", muted)
                    }
                }
            }

            mainHandler.post {
                scanning = false
                if (findings.isEmpty()) {
                    status("No devices answered on the camera ports we tried.", muted)
                    appendLog("network scan finished: nothing found")
                } else {
                    status("${findings.size} device(s) answered. See the list below.", warnAmber)
                    findings.forEach { appendLog(it.describe()) }
                    alerts.doubleBeep()
                }
            }
        }
    }

    // ----------------------------------------------------------------- text

    private fun status(message: String, color: Int) {
        statusText.text = message
        statusText.setTextColor(color)
    }

    private fun appendLog(line: String) {
        val existing = logText.text?.toString().orEmpty()
        val combined = if (existing.isEmpty()) line else "$existing\n$line"
        val lines = combined.lines()
        logText.text = if (lines.size > 40) lines.takeLast(40).joinToString("\n") else combined
    }
}
