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
import com.rookjpg.roomsweep.lens.LensScoring
import com.rookjpg.roomsweep.net.LanScanner
import com.rookjpg.roomsweep.sensors.MagneticMonitor
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import kotlin.math.abs

class MainActivity : ComponentActivity() {

    private enum class Sweep { IR, GLINT }

    private lateinit var previewView: PreviewView
    private lateinit var overlay: DetectionOverlay
    private lateinit var statusText: TextView
    private lateinit var logText: TextView
    private lateinit var sensitivityButton: Button

    private lateinit var alerts: Alerts
    private val cameraExecutor: ExecutorService = Executors.newSingleThreadExecutor()
    private val networkExecutor: ExecutorService = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())

    private var cameraProvider: ProcessCameraProvider? = null
    private var imageAnalysis: ImageAnalysis? = null
    private var camera: Camera? = null
    private var analyzer: LensAnalyzer? = null
    private var magneticMonitor: MagneticMonitor? = null

    private var sweep = Sweep.IR
    private var torchLit = false
    private var magneticRunning = false
    private var scanning = false
    private var lastBeepAt = 0L
    private var lastStatusAt = 0L
    private var lastMagneticAlertAt = 0L
    private var threshold = LensScoring.ALERT_THRESHOLD

    private val bgColor = Color.parseColor("#FF07090C")
    private val muted = Color.parseColor("#FF9AA4B2")
    private val accent = Color.parseColor("#FF38E1B0")
    private val alertColor = Color.parseColor("#FFFF3B30")
    private val warnColor = Color.parseColor("#FFFFB020")

    private val matchParent = ViewGroup.LayoutParams.MATCH_PARENT
    private val wrapContent = ViewGroup.LayoutParams.WRAP_CONTENT

    private val cameraPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) startCamera()
        else status("Camera permission is required for the lens sweep.", warnColor)
    }

    private val torchTicker = object : Runnable {
        override fun run() {
            if (sweep != Sweep.GLINT) return
            val control = camera?.cameraControl ?: return
            torchLit = !torchLit
            control.enableTorch(torchLit)
            analyzer?.torchOn = torchLit
            mainHandler.postDelayed(this, 550L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        alerts = Alerts(this)
        buildUi()
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED
        ) {
            startCamera()
        } else {
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        mainHandler.removeCallbacks(torchTicker)
        magneticMonitor?.stop()
        cameraExecutor.shutdown()
        networkExecutor.shutdown()
        alerts.release()
    }

    // ---------------------------------------------------------------- interface

    private fun buildUi() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(bgColor)
        }

        root.addView(TextView(this).apply {
            text = "RoomSweep"
            setTextColor(accent)
            textSize = 22f
            setPadding(dp(20), dp(24), dp(20), dp(2))
        })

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
            // TextureView rather than SurfaceView so the overlay can be drawn on top.
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        }
        previewFrame.addView(previewView, FrameLayout.LayoutParams(matchParent, matchParent))
        overlay = DetectionOverlay(this)
        previewFrame.addView(overlay, FrameLayout.LayoutParams(matchParent, matchParent))
        root.addView(previewFrame, LinearLayout.LayoutParams(matchParent, 0, 1f))

        val controls = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(6))
        }
        controls.addView(
            buttonRow(
                makeButton("IR lens") { setSweep(Sweep.IR) },
                makeButton("Torch glint") { setSweep(Sweep.GLINT) }
            )
        )
        controls.addView(
            buttonRow(
                makeButton("Magnetic") { toggleMagnetic() },
                makeButton("Network") { confirmNetworkScan() }
            )
        )
        sensitivityButton = makeButton("Sensitivity: Balanced") { cycleSensitivity() }
        val sensitivityRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        sensitivityRow.addView(
            sensitivityButton,
            LinearLayout.LayoutParams(0, wrapContent, 1f).apply { topMargin = dp(6) }
        )
        controls.addView(sensitivityRow)
        root.addView(controls)

        val logScroll = ScrollView(this)
        logText = TextView(this).apply {
            setTextColor(muted)
            textSize = 11f
            setPadding(dp(20), dp(6), dp(20), dp(16))
            setTextIsSelectable(true)
        }
        logScroll.addView(logText)
        root.addView(logScroll, LinearLayout.LayoutParams(matchParent, dp(140)))

        setContentView(root)
    }

    private fun buttonRow(vararg buttons: Button): LinearLayout {
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        buttons.forEachIndexed { index, button ->
            val params = LinearLayout.LayoutParams(0, wrapContent, 1f)
            if (index > 0) params.marginStart = dp(6)
            row.addView(button, params)
        }
        return row
    }

    private fun makeButton(text: String, action: () -> Unit): Button = Button(this).apply {
        this.text = text
        isAllCaps = false
        textSize = 13f
        setTextColor(bgColor)
        setBackgroundColor(accent)
        setOnClickListener { action() }
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun status(message: String, colour: Int = muted) {
        statusText.text = message
        statusText.setTextColor(colour)
    }

    private fun appendLog(line: String) {
        val existing = logText.text?.toString().orEmpty()
        val combined = if (existing.isEmpty()) line else "$existing\n$line"
        val lines = combined.lines()
        logText.text = if (lines.size > 40) lines.takeLast(40).joinToString("\n") else combined
    }

    // ------------------------------------------------------------------ camera

    private fun startCamera() {
        status("Starting camera")
        val future = ProcessCameraProvider.getInstance(this)
        future.addListener({
            try {
                val provider = future.get()
                cameraProvider = provider

                val preview = Preview.Builder().build().also { preview ->
                    preview.setSurfaceProvider(previewView.surfaceProvider)
                }

                val analysis = ImageAnalysis.Builder()
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
                    .build()

                val lens = LensAnalyzer { result -> onLensResult(result) }
                analysis.setAnalyzer(cameraExecutor, lens)
                analyzer = lens

                provider.unbindAll()
                camera = provider.bindToLifecycle(
                    this,
                    CameraSelector.DEFAULT_BACK_CAMERA,
                    preview,
                    analysis
                )
                imageAnalysis = analysis
                setSweep(sweep)
            } catch (t: Throwable) {
                status("Camera failed to start: ${t.message}", warnColor)
            }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun setSweep(next: Sweep) {
        sweep = next
        mainHandler.removeCallbacks(torchTicker)
        torchLit = false
        camera?.cameraControl?.enableTorch(false)
        analyzer?.torchOn = false
        if (next == Sweep.GLINT) {
            mainHandler.post(torchTicker)
            status("Torch glint. The torch pulses so reflections can be compared.", muted)
        } else {
            status("IR lens. Dim the room, then turn slowly and watch for a beep.", muted)
        }
    }

    private fun rotationDegrees(): Int {
        val rotation = imageAnalysis?.targetRotation ?: return 0
        return when (rotation) {
            Surface.ROTATION_90 -> 90
            Surface.ROTATION_180 -> 180
            Surface.ROTATION_270 -> 270
            else -> 0
        }
    }

    // ------------------------------------------------------------------ results

    private fun onLensResult(result: LensResult) {
        val now = SystemClock.elapsedRealtime()
        mainHandler.post {
            overlay.update(result.box, result.confidence, result.label, rotationDegrees())
        }

        // Only a lens earns a beep. A screen, a lamp or a person is named on the
        // status line and left alone.
        if (!result.alert || result.box == null || result.confidence < threshold) {
            if (now - lastStatusAt > 700L) {
                lastStatusAt = now
                val text = if (result.box == null) {
                    result.label
                } else {
                    "${result.label} ${result.confidence}%"
                }
                mainHandler.post { status(text, muted) }
            }
            return
        }

        val urgency = ((result.confidence - threshold) / 30f).coerceIn(0f, 1f)
        val interval = (620L - (urgency * 460f).toLong()).coerceAtLeast(130L)
        if (now - lastBeepAt < interval) return

        lastBeepAt = now
        if (result.confidence >= 85) alerts.pulse() else alerts.beep()
        val colour = if (result.confidence >= 85) alertColor else warnColor
        mainHandler.post {
            status("${result.label}  ${result.confidence}%", colour)
            appendLog("${result.label} ${result.confidence}%  ${result.reason}")
            appendLog("   ${result.detail}")
        }
    }

    /**
     * Lets the sweep be tuned where it is actually used. A hotel room and a dark
     * bedroom do not have the same amount of clutter, and no single threshold suits
     * both. Strict means fewer beeps and less noise, Sensitive means it will flag
     * weaker candidates.
     */
    private fun cycleSensitivity() {
        threshold = when (threshold) {
            85 -> 70
            70 -> 55
            else -> 85
        }
        val name = when (threshold) {
            85 -> "Strict"
            70 -> "Balanced"
            else -> "Sensitive"
        }
        sensitivityButton.text = "Sensitivity: $name"
        status("$name. Beeps at $threshold% confidence or higher.", muted)
    }

    // -------------------------------------------------------------- magnetometer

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
                    status("Magnetic spike ${delta.toInt()} uT. Look closer here.", alertColor)
                    appendLog("mag ${magnitude.toInt()} uT  ambient ${baseline.toInt()} uT")
                }
            } else if (now - lastStatusAt > 1200L) {
                lastStatusAt = now
                mainHandler.post {
                    status("Magnetic ${magnitude.toInt()} uT (ambient ${baseline.toInt()} uT)", muted)
                }
            }
        }
        if (!monitor.isAvailable) {
            status("This phone has no magnetometer.", warnColor)
            return
        }
        magneticMonitor = monitor
        if (monitor.start()) {
            magneticRunning = true
            status("Magnetic sweep. Hold flat and move slowly over surfaces.", muted)
        } else {
            status("Could not start the magnetometer.", warnColor)
        }
    }

    // ------------------------------------------------------------------- network

    private fun confirmNetworkScan() {
        if (scanning) return
        AlertDialog.Builder(this)
            .setTitle("Scan this network?")
            .setMessage(
                "RoomSweep will try a few common camera ports on every address in " +
                    "this network, up to 254 devices.\n\n" +
                    "Only do this on a network you own or are authorised to test. " +
                    "Scanning devices that are not yours can break rules or the law, " +
                    "including on hotel and cafe Wi-Fi.\n\n" +
                    "A camera that is not on the network cannot be found this way."
            )
            .setPositiveButton("Scan") { _, _ -> runNetworkScan() }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun runNetworkScan() {
        if (LanScanner.localIpv4() == null) {
            status("Not on a Wi-Fi network.", warnColor)
            return
        }
        val myAddress = LanScanner.localIpv4()
        scanning = true
        status("Your address is $myAddress. Scanning this network.", muted)
        appendLog("your address: $myAddress")
        appendLog("scanning ${LanScanner.subnetPrefix(myAddress.orEmpty())}.0/24")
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
                    status("No device answered on the probed ports.", muted)
                    appendLog("nothing answered on this network")
                } else {
                    val cameras = findings.count { it.likelyCamera }
                    val headline = if (cameras > 0) {
                        "$cameras camera like device(s) found. See the list."
                    } else {
                        "${findings.size} device(s) answered, none look like a camera."
                    }
                    status(headline, if (cameras > 0) warnColor else muted)
                    findings.forEach { appendLog(it.describe()) }
                    alerts.doubleBeep()
                }
            }
        }
    }
}
