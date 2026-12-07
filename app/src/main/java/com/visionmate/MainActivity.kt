package com.visionmate

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.database.Cursor
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.provider.ContactsContract
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.core.CameraSelector
import androidx.camera.core.Preview
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import com.google.android.gms.location.LocationServices
import java.util.Locale
import java.util.concurrent.ExecutorService
import java.io.File
import java.util.concurrent.Executors

class MainActivity : AppCompatActivity(), TextToSpeech.OnInitListener {
    private lateinit var previewView: PreviewView
    private lateinit var status: TextView
    private lateinit var cameraState: TextView
    private lateinit var tts: TextToSpeech
    private lateinit var cameraExecutor: ExecutorService
    private var speechRecognizer: SpeechRecognizer? = null
    private var cameraProvider: ProcessCameraProvider? = null
    private var imageCapture: ImageCapture? = null
    private var cameraRunning = false
    private var listening = false
    private var lastAnnouncementAt = 0L
    private var lastAnnouncement = ""
    private var lastDarkWarningAt = 0L
    private var lastDarkWarning = false

    private val permissions = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        if (result[Manifest.permission.CAMERA] == true) startCamera()
        if (result[Manifest.permission.RECORD_AUDIO] != true) updateStatus("Microphone permission is needed for voice commands.")
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.rgb(10, 16, 22)
        window.navigationBarColor = Color.rgb(10, 16, 22)
        tts = TextToSpeech(this, this)
        cameraExecutor = Executors.newSingleThreadExecutor()
        buildInterface()
        requestNeededPermissions()
    }

    private fun buildInterface() {
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(16), dp(18), dp(18))
            setBackgroundColor(Color.rgb(10, 16, 22))
        }
        val scroll = ScrollView(this)
        val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val brand = TextView(this).apply {
            text = "VISIONMATE"
            textSize = 25f
            letterSpacing = .12f
            typeface = android.graphics.Typeface.create("sans-serif-black", android.graphics.Typeface.BOLD)
            setTextColor(Color.WHITE)
        }
        val subtitle = TextView(this).apply {
            text = "YOUR VOICE-POWERED VISUAL ASSISTANT"
            textSize = 11f
            letterSpacing = .08f
            setTextColor(Color.rgb(151, 170, 183))
            setPadding(0, dp(4), 0, dp(16))
        }
        val previewCard = panel()
        val previewTitle = sectionTitle("LIVE CAMERA")
        cameraState = TextView(this).apply {
            text = "●  CAMERA OFF"
            textSize = 12f
            letterSpacing = .04f
            setTextColor(Color.rgb(255, 190, 90))
            setPadding(0, dp(5), 0, dp(12))
        }
        previewView = PreviewView(this).apply {
            contentDescription = "Live camera preview"
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        }
        previewCard.addView(previewTitle)
        previewCard.addView(cameraState)
        previewCard.addView(previewView, LinearLayout.LayoutParams(-1, dp(220)))
        content.addView(brand)
        content.addView(subtitle)
        content.addView(previewCard)

        val voiceCard = panel()
        voiceCard.addView(sectionTitle("VOICE CONTROL"))
        status = TextView(this).apply {
            text = "Ready when you are. Tap the button and speak."
            textSize = 15f
            setTextColor(Color.rgb(226, 235, 241))
            setPadding(0, dp(8), 0, dp(12))
            contentDescription = text.toString()
        }
        voiceCard.addView(status)
        voiceCard.addView(makeButton("🎙  SPEAK A COMMAND", true) { listenForCommand() })
        voiceCard.addView(makeButton("Describe what is ahead with AI", false) {
            describeScene("Describe the scene ahead. Focus on nearby objects, people, signs, doors, and anything relevant to orientation.")
        })
        content.addView(voiceCard)

        val actionsCard = panel()
        actionsCard.addView(sectionTitle("QUICK ACTIONS"))
        actionsCard.addView(makeButton("Start camera", false) { ensureCameraPermission() })
        actionsCard.addView(makeButton("Stop camera", false) { stopCamera(); speak("Camera stopped.") })
        actionsCard.addView(makeButton("Where am I?", false) { announceLocation() })
        actionsCard.addView(makeButton("Navigation safety", false) {
            speak("This is an experimental assistant. Keep using your white cane or guide dog and verify the route. I cannot guarantee a safe path.")
        })
        content.addView(actionsCard)

        val hint = TextView(this).apply {
            text = "Try: “Navigate to the library”, “Call Mom”, “Send message to Alex saying I am on my way”, or “Where am I?”"
            textSize = 12f
            setTextColor(Color.rgb(145, 162, 174))
            setPadding(dp(4), dp(6), dp(4), dp(16))
        }
        content.addView(hint)
        scroll.addView(content)
        page.addView(scroll)
        setContentView(page)
    }

    private fun panel() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(16), dp(15), dp(16), dp(16))
        background = android.graphics.drawable.GradientDrawable().apply {
            setColor(Color.rgb(22, 32, 41))
            cornerRadius = dp(18).toFloat()
            setStroke(dp(1), Color.rgb(43, 59, 70))
        }
        layoutParams = LinearLayout.LayoutParams(-1, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = dp(14)
        }
    }

    private fun sectionTitle(label: String) = TextView(this).apply {
        text = label
        textSize = 11f
        letterSpacing = .12f
        typeface = android.graphics.Typeface.DEFAULT_BOLD
        setTextColor(Color.rgb(92, 220, 190))
    }

    private fun makeButton(label: String, primary: Boolean, action: () -> Unit) = Button(this).apply {
        text = label
        textSize = if (primary) 15f else 14f
        isAllCaps = false
        setTextColor(if (primary) Color.rgb(8, 25, 27) else Color.rgb(229, 239, 244))
        background = android.graphics.drawable.GradientDrawable().apply {
            setColor(if (primary) Color.rgb(92, 220, 190) else Color.rgb(35, 49, 60))
            cornerRadius = dp(13).toFloat()
        }
        minHeight = dp(50)
        stateListAnimator = null
        contentDescription = label
        setOnClickListener { action() }
        layoutParams = LinearLayout.LayoutParams(-1, dp(if (primary) 56 else 50)).apply {
            topMargin = dp(7)
        }
    }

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
                val provider = future.get()
                cameraProvider = provider
                val preview = Preview.Builder().build().also { it.setSurfaceProvider(previewView.surfaceProvider) }
                val capture = ImageCapture.Builder()
                    .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                    .build()
                imageCapture = capture
                provider.unbindAll()
                provider.bindToLifecycle(this, CameraSelector.DEFAULT_BACK_CAMERA, preview, capture)
                cameraRunning = true
                runOnUiThread {
                    cameraState.text = "●  CAMERA ACTIVE"
                    cameraState.setTextColor(Color.rgb(92, 220, 190))
                }
                updateStatus("Camera is on. It stays quiet until you ask for a scene description.")
            } catch (e: Exception) {
                updateStatus("Camera could not start: ${e.localizedMessage ?: "unknown error"}")
                speak("I could not start the camera.")
            }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun describeScene(question: String) {
        val baseUrl = BuildConfig.VISIONMATE_API_BASE_URL.trim()
        if (baseUrl.isBlank()) {
            updateStatus("AI backend URL is not configured. Follow backend/README.md to deploy it and configure VISIONMATE_API_BASE_URL.")
            speak("The AI service has not been connected yet.")
            return
        }
        if (!cameraRunning || imageCapture == null) {
            updateStatus("Start the camera first, then ask for a scene description.")
            ensureCameraPermission()
            return
        }
        updateStatus("Capturing the scene…")
        val photo = File(cacheDir, "visionmate-scene-${System.currentTimeMillis()}.jpg")
        val options = ImageCapture.OutputFileOptions.Builder(photo).build()
        imageCapture?.takePicture(options, ContextCompat.getMainExecutor(this),
            object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(output: ImageCapture.OutputFileResults) {
                    updateStatus("Sending the image securely to VisionMate AI…")
                    OpenAiVisionClient(baseUrl).describe(photo, question) { result ->
                        runOnUiThread {
                            photo.delete()
                            result.onSuccess { description ->
                                updateStatus(description)
                                speak(description)
                            }.onFailure { error ->
                                val message = error.message ?: "Please try again."
                                updateStatus("AI description failed: $message")
                                speak("I could not describe the scene. $message")
                            }
                        }
                    }
                }

                override fun onError(exception: ImageCaptureException) {
                    photo.delete()
                    updateStatus("Could not capture an image: ${exception.message ?: "camera error"}")
                    speak("I could not capture an image.")
                }
            })
    }

    private fun stopCamera() {
        cameraProvider?.unbindAll()
        imageCapture = null
        cameraRunning = false
        runOnUiThread { cameraState.text = "●  CAMERA OFF"; cameraState.setTextColor(Color.rgb(255, 190, 90)) }
        updateStatus("Camera stopped.")
    }

    private fun listenForCommand() {
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            speak("Speech recognition is unavailable on this phone.")
            return
        }
        if (!hasPermission(Manifest.permission.RECORD_AUDIO)) {
            permissions.launch(arrayOf(Manifest.permission.RECORD_AUDIO))
            updateStatus("Allow microphone access, then tap Speak again.")
            return
        }
        listening = true
        if (::tts.isInitialized) tts.stop()
        speechRecognizer?.destroy()
        speechRecognizer = SpeechRecognizer.createSpeechRecognizer(this).also { recognizer ->
            recognizer.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) { updateStatus("Listening… speak now.") }
                override fun onBeginningOfSpeech() { updateStatus("I'm listening.") }
                override fun onRmsChanged(rmsdB: Float) {}
                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEndOfSpeech() { updateStatus("Got it. Processing…") }
                override fun onError(error: Int) {
                    listening = false
                    updateStatus("I didn't catch that. Tap Speak to try again.")
                }
                override fun onResults(results: Bundle?) {
                    listening = false
                    val command = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                    if (command.isNullOrBlank()) updateStatus("No command detected. Tap Speak to try again.")
                    else handleCommand(command)
                }
                override fun onPartialResults(partialResults: Bundle?) {}
                override fun onEvent(eventType: Int, params: Bundle?) {}
            })
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault())
                putExtra(RecognizerIntent.EXTRA_PROMPT, "Say a command")
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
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
                if (parts == null) speak("Say send message to, a contact name or number, saying, then your message.")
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
            lower == "describe" || lower.startsWith("describe ") -> describeScene(command.removePrefix("describe").trim().ifBlank { "Describe the scene in front of me." })
            lower == "where am i" || lower == "what is my location" -> announceLocation()
            lower == "stop camera" -> { stopCamera(); speak("Camera stopped.") }
            lower == "start camera" -> ensureCameraPermission()
            else -> speak("Try navigate to a place, where am I, call a contact, send message to a contact saying a message, start camera, or stop camera.")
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

    private fun launchSafely(intent: Intent): Boolean =
        try { startActivity(intent); true } catch (_: Exception) { false }

    private fun announceLocation() {
        if (!hasPermission(Manifest.permission.ACCESS_FINE_LOCATION) &&
            !hasPermission(Manifest.permission.ACCESS_COARSE_LOCATION)) {
            speak("Location permission is needed. Please grant it and try again.")
            permissions.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
            return
        }
        speak("Checking your last known location.")
        LocationServices.getFusedLocationProviderClient(this).lastLocation
            .addOnSuccessListener { location ->
                if (location == null) speak("No recent location is available. Enable location services and try again.")
                else {
                    val message = "Your last known location is latitude ${"%.5f".format(Locale.US, location.latitude)} and longitude ${"%.5f".format(Locale.US, location.longitude)}."
                    updateStatus(message)
                    speak(message)
                }
            }.addOnFailureListener { speak("I could not retrieve your location.") }
    }

    private fun updateStatus(message: String) {
        if (::status.isInitialized) {
            status.text = message
            status.contentDescription = message
        }
    }

    private fun speak(message: String) {
        if (::tts.isInitialized) tts.speak(message, TextToSpeech.QUEUE_FLUSH, null, "visionmate-${SystemClock.elapsedRealtime()}")
    }

    override fun onInit(statusCode: Int) {
        if (statusCode == TextToSpeech.SUCCESS) tts.language = Locale.getDefault()
    }

    override fun onDestroy() {
        stopCamera()
        speechRecognizer?.destroy()
        if (::tts.isInitialized) { tts.stop(); tts.shutdown() }
        if (::cameraExecutor.isInitialized) cameraExecutor.shutdown()
        super.onDestroy()
    }
}
