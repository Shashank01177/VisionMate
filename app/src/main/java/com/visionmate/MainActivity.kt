package com.visionmate

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.database.Cursor
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.provider.ContactsContract
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import com.google.android.gms.location.LocationServices
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.objects.ObjectDetection
import com.google.mlkit.vision.objects.defaults.ObjectDetectorOptions
import java.util.Locale
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

class MainActivity : AppCompatActivity(), TextToSpeech.OnInitListener {
    private lateinit var previewView: PreviewView
    private lateinit var status: TextView
    private lateinit var tts: TextToSpeech
    private lateinit var cameraExecutor: ExecutorService
    private var speechRecognizer: SpeechRecognizer? = null
    private var cameraProvider: ProcessCameraProvider? = null
    private var cameraRunning = false
    private var lastAnnouncementAt = 0L
    private var lastAnnouncement = ""
    private var lastQualityAt = 0L
    private var lastQualityWarning = ""

    private val permissions = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        if (result[Manifest.permission.CAMERA] == true) startCamera()
        if (result[Manifest.permission.RECORD_AUDIO] != true) updateStatus("Microphone permission is needed for voice commands.")
        if (result[Manifest.permission.READ_CONTACTS] == true) speak("Contacts access enabled.")
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        tts = TextToSpeech(this, this)
        cameraExecutor = Executors.newSingleThreadExecutor()
        buildInterface()
        requestNeededPermissions()
    }

    private fun buildInterface() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 22, 24, 22)
            setBackgroundColor(android.graphics.Color.rgb(18, 18, 18))
        }
        val scroll = ScrollView(this)
        val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL }
        val title = TextView(this).apply {
            text = "VISIONMATE"; textSize = 28f; setTextColor(-1); gravity = Gravity.CENTER
            contentDescription = "VisionMate accessible assistant"
        }
        val subtitle = TextView(this).apply {
            text = "Voice • Vision • Walking directions"; textSize = 15f
            setTextColor(0xFFDDDDDD.toInt()); gravity = Gravity.CENTER; setPadding(0, 8, 0, 18)
        }
        previewView = PreviewView(this).apply {
            contentDescription = "Live camera preview"
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        }
        status = TextView(this).apply {
            text = "Ready. Tap Speak or Start camera."; textSize = 16f; setTextColor(-1)
            setPadding(4, 16, 4, 16); contentDescription = text.toString()
        }
        content.addView(title, matchWidth())
        content.addView(subtitle, matchWidth())
        content.addView(previewView, LinearLayout.LayoutParams(-1, dp(300)))
        content.addView(status, matchWidth())
        content.addView(makeButton("Speak") { listenForCommand() })
        content.addView(makeButton("Start camera") { ensureCameraPermission() })
        content.addView(makeButton("Stop camera") { stopCamera(); speak("Camera stopped.") })
        content.addView(makeButton("Where am I?") { announceLocation() })
        content.addView(makeButton("Navigation safety") { speak("This is an experimental assistant. Keep using your white cane or guide dog and verify the route. I cannot guarantee a safe path.") })
        scroll.addView(content); root.addView(scroll); setContentView(root)
    }

    private fun makeButton(label: String, action: () -> Unit) = Button(this).apply {
        text = label; textSize = 16f; isAllCaps = false; contentDescription = label
        setOnClickListener { action() }
        layoutParams = LinearLayout.LayoutParams(-1, dp(56)).apply { setMargins(0, dp(5), 0, dp(5)) }
    }
    private fun matchWidth() = LinearLayout.LayoutParams(-1, ViewGroup.LayoutParams.WRAP_CONTENT)
    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    private fun requestNeededPermissions() {
        val needed = arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO,
            Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION,
            Manifest.permission.READ_CONTACTS).filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }
        if (needed.isNotEmpty()) permissions.launch(needed.toTypedArray())
    }
    private fun ensureCameraPermission() {
        if (hasPermission(Manifest.permission.CAMERA)) startCamera()
        else permissions.launch(arrayOf(Manifest.permission.CAMERA))
    }
    private fun hasPermission(permission: String) =
        ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED

    private fun startCamera() {
        if (cameraRunning) return
        val future = ProcessCameraProvider.getInstance(this)
        future.addListener({
            try {
                val provider = future.get(); cameraProvider = provider
                val preview = Preview.Builder().build().also { it.setSurfaceProvider(previewView.surfaceProvider) }
                val detector = ObjectDetection.getClient(ObjectDetectorOptions.Builder()
                    .setDetectorMode(ObjectDetectorOptions.STREAM_MODE).enableMultipleObjects().enableClassification().build())
                val analysis = ImageAnalysis.Builder().setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build()
                analysis.setAnalyzer(cameraExecutor) { proxy ->
                    val media = proxy.image
                    if (media == null) proxy.close() else {
                        val image = InputImage.fromMediaImage(media, proxy.imageInfo.rotationDegrees)
                        assessImageQuality(proxy)
                        detector.process(image)
                            .addOnSuccessListener { objects ->
                                val labels = objects.mapNotNull { obj ->
                                    obj.labels.firstOrNull()?.text ?: if (obj.trackingId != null) "object" else null
                                }.distinct()
                                if (labels.isNotEmpty()) announceDetected(labels)
                            }
                            .addOnFailureListener { }
                            .addOnCompleteListener { proxy.close() }
                    }
                }
                provider.unbindAll()
                provider.bindToLifecycle(this, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis)
                cameraRunning = true
                updateStatus("Camera running. Object labels and image-quality checks are approximate.")
                speak("Camera started. I will announce some object labels and warn if the image appears unclear.")
            } catch (e: Exception) {
                updateStatus("Camera could not start: ${e.localizedMessage ?: "unknown error"}")
                speak("I could not start the camera.")
            }
        }, ContextCompat.getMainExecutor(this))
    }

    // Heuristic quality check on the luminance plane. It detects very dark or low-detail frames;
    // it cannot reliably distinguish a dirty lens from motion blur or a naturally plain scene.
    private fun assessImageQuality(proxy: androidx.camera.core.ImageProxy) {
        val now = SystemClock.elapsedRealtime()
        if (now - lastQualityAt < 2500) return
        val plane = proxy.planes.firstOrNull() ?: return
        val buffer = plane.buffer.duplicate()
        val width = proxy.width; val height = proxy.height
        val rowStride = plane.rowStride; val pixelStride = plane.pixelStride
        var sum = 0.0; var count = 0
        var gradient = 0.0; var pairs = 0
        var y = height / 10
        while (y < height * 9 / 10) {
            var x = width / 10
            while (x < width * 9 / 10) {
                val index = y * rowStride + x * pixelStride
                if (index < buffer.limit()) {
                    val v = buffer.get(index).toInt() and 0xFF
                    sum += v; count++
                    val right = index + pixelStride
                    val below = index + rowStride
                    if (right < buffer.limit() && below < buffer.limit()) {
                        val vr = buffer.get(right).toInt() and 0xFF
                        val vb = buffer.get(below).toInt() and 0xFF
                        gradient += kotlin.math.abs(v - vr) + kotlin.math.abs(v - vb); pairs += 2
                    }
                }
                x += 12
            }
            y += 12
        }
        if (count == 0 || pairs == 0) return
        val brightness = sum / count
        val detail = gradient / pairs
        val warning = when {
            brightness < 35 -> "The camera view is very dark. Point the camera toward a brighter area."
            detail < 3.0 -> "The camera view has very little detail. Hold the phone steady and slowly change its angle. If the lens is dirty, clean it."
            else -> ""
        }
        if (warning.isNotBlank() && warning != lastQualityWarning && now - lastQualityAt > 7000) {
            lastQualityWarning = warning; lastQualityAt = now
            runOnUiThread { updateStatus(warning) }; speak(warning)
        } else if (warning.isBlank()) {
            lastQualityWarning = ""
        }
    }

    private fun announceDetected(labels: List<String>) {
        val now = SystemClock.elapsedRealtime()
        val message = "I can see " + labels.take(3).joinToString(", ")
        if (message != lastAnnouncement && now - lastAnnouncementAt > 5000) {
            lastAnnouncement = message; lastAnnouncementAt = now
            runOnUiThread { updateStatus(message) }; speak(message)
        }
    }
    private fun stopCamera() { cameraProvider?.unbindAll(); cameraRunning = false; updateStatus("Camera stopped.") }

    private fun listenForCommand() {
        if (!SpeechRecognizer.isRecognitionAvailable(this)) { speak("Speech recognition is unavailable on this phone."); return }
        if (!hasPermission(Manifest.permission.RECORD_AUDIO)) {
            permissions.launch(arrayOf(Manifest.permission.RECORD_AUDIO)); speak("Please allow microphone permission and try again."); return
        }
        speechRecognizer?.destroy()
        speechRecognizer = SpeechRecognizer.createSpeechRecognizer(this).also { recognizer ->
            recognizer.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) { updateStatus("Listening. Speak your command.") }
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(rmsdB: Float) {}
                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEndOfSpeech() { updateStatus("Processing your request.") }
                override fun onError(error: Int) { updateStatus("I could not understand. Try again."); speak("I did not catch that. Please try again.") }
                override fun onResults(results: Bundle?) {
                    val command = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                    if (command.isNullOrBlank()) speak("Please repeat your command.") else handleCommand(command)
                }
                override fun onPartialResults(partialResults: Bundle?) {}
                override fun onEvent(eventType: Int, params: Bundle?) {}
            })
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault())
                putExtra(RecognizerIntent.EXTRA_PROMPT, "Say a command")
            }
            recognizer.startListening(intent)
        }
    }

    private fun handleCommand(raw: String) {
        val command = raw.trim()
        updateStatus("You said: $command")
        val lower = command.lowercase(Locale.getDefault())
        when {
            lower.startsWith("navigate to ") || lower.startsWith("take me to ") -> {
                val destination = command.substringAfter(" to ", "").trim()
                if (destination.isBlank()) speak("Please say the destination.") else {
                    speak("Opening walking directions to $destination in Google Maps. Check the route before moving.")
                    val maps = Intent(Intent.ACTION_VIEW, Uri.parse("google.navigation:q=${Uri.encode(destination)}&mode=w"))
                        .setPackage("com.google.android.apps.maps")
                    if (!launchSafely(maps)) launchSafely(Intent(Intent.ACTION_VIEW,
                        Uri.parse("https://www.google.com/maps/dir/?api=1&destination=${Uri.encode(destination)}&travelmode=walking")))
                }
            }
            lower.startsWith("send message to ") -> {
                val rest = command.substringAfter("send message to ")
                val parts = Regex("(?i)^(.+?)\\s+saying\\s+(.+)$").find(rest)
                if (parts == null) speak("Say send message to, a contact name or phone number, saying, then your message.")
                else {
                    val recipientText = parts.groupValues[1].trim()
                    val message = parts.groupValues[2].trim()
                    val number = resolveRecipient(recipientText)
                    if (number == null) speak("I could not find one matching contact. Check the name or use a phone number.")
                    else {
                        speak("Opening a message to $recipientText. Please review it and press send.")
                        launchSafely(Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:${Uri.encode(number)}"))
                            .putExtra("sms_body", message))
                    }
                }
            }
            lower.startsWith("call ") -> {
                val person = command.substringAfter("call ").trim()
                val number = if (person.matches(Regex("[+0-9() -]{6,20}"))) person else resolveRecipient(person)
                if (number == null) speak("I could not find one matching contact. Please check the name or number.")
                else {
                    speak("Opening the dialer for $person. Please verify and place the call.")
                    launchSafely(Intent(Intent.ACTION_DIAL, Uri.parse("tel:${Uri.encode(number)}")))
                }
            }
            lower == "where am i" || lower == "what is my location" -> announceLocation()
            lower == "stop camera" -> { stopCamera(); speak("Camera stopped.") }
            lower == "start camera" -> ensureCameraPermission()
            else -> speak("Try: navigate to a place, where am I, call a contact, send message to a contact saying a message, start camera, or stop camera.")
        }
    }

    private fun resolveRecipient(nameOrNumber: String): String? {
        if (nameOrNumber.matches(Regex("[+0-9() -]{6,20}"))) return nameOrNumber
        if (!hasPermission(Manifest.permission.READ_CONTACTS)) {
            permissions.launch(arrayOf(Manifest.permission.READ_CONTACTS))
            speak("Please allow contacts access, then repeat the command.")
            return null
        }
        val matches = mutableListOf<String>()
        var cursor: Cursor? = null
        try {
            cursor = contentResolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                arrayOf(ContactsContract.CommonDataKinds.Phone.NUMBER, ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME),
                "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} LIKE ?",
                arrayOf("%$nameOrNumber%"),
                ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME + " ASC"
            )
            cursor?.use {
                val numberIndex = it.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
                while (it.moveToNext()) if (numberIndex >= 0) {
                    val number = it.getString(numberIndex)
                    if (!number.isNullOrBlank() && number !in matches) matches.add(number)
                }
            }
        } catch (_: SecurityException) { return null }
        return matches.singleOrNull()
    }

    private fun launchSafely(intent: Intent): Boolean = try { startActivity(intent); true } catch (_: Exception) { false }

    private fun announceLocation() {
        if (!hasPermission(Manifest.permission.ACCESS_FINE_LOCATION) && !hasPermission(Manifest.permission.ACCESS_COARSE_LOCATION)) {
            speak("Location permission is needed. Please grant it and try again.")
            permissions.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)); return
        }
        speak("Checking your last known location.")
        LocationServices.getFusedLocationProviderClient(this).lastLocation
            .addOnSuccessListener { location ->
                if (location == null) speak("No recent location is available. Enable location services and try again.")
                else {
                    val message = "Your last known location is latitude ${"%.5f".format(Locale.US, location.latitude)} and longitude ${"%.5f".format(Locale.US, location.longitude)}."
                    updateStatus(message); speak(message)
                }
            }.addOnFailureListener { speak("I could not retrieve your location.") }
    }

    private fun updateStatus(message: String) {
        if (::status.isInitialized) { status.text = message; status.contentDescription = message }
    }
    private fun speak(message: String) {
        if (::tts.isInitialized) tts.speak(message, TextToSpeech.QUEUE_FLUSH, null, "visionmate-${SystemClock.elapsedRealtime()}")
    }
    override fun onInit(statusCode: Int) { if (statusCode == TextToSpeech.SUCCESS) tts.language = Locale.getDefault() }
    override fun onDestroy() {
        stopCamera(); speechRecognizer?.destroy()
        if (::tts.isInitialized) { tts.stop(); tts.shutdown() }
        if (::cameraExecutor.isInitialized) cameraExecutor.shutdown()
        super.onDestroy()
    }
}
