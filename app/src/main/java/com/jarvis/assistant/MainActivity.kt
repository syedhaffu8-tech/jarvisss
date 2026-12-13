
package com.jarvis.assistant

import android.Manifest
import android.app.Activity
import android.app.role.RoleManager
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.telecom.TelecomManager
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.cos
import kotlin.math.sin

class MainActivity : Activity(), TextToSpeech.OnInitListener {

    companion object {
        private const val MIC_PERMISSION = 100
        private const val NOTIFICATION_PERMISSION = 101
        private const val AUDIO_FILES_PERMISSION = 102
        private const val DIALER_REQUEST = 103
    }

    private var tts: TextToSpeech? = null
    private var recognizer: SpeechRecognizer? = null
    private lateinit var memory: MemoryManager

    private lateinit var status: TextView
    private lateinit var resultText: TextView
    private lateinit var orb: JarvisOrb
    private lateinit var startButton: Button

    private var hindiMode = true
    private var ttsReady = false
    private var enrollmentInProgress = false

    private val workerUrl =
        "https://jarvis.syedhaffu8.workers.dev/"

    private val currentLocale: String
        get() = if (hindiMode) "hi-IN" else "en-IN"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        memory = MemoryManager(this)
        hindiMode = memory.get("language_mode") != "en"

        window.statusBarColor = Color.rgb(3, 10, 25)
        window.navigationBarColor = Color.rgb(3, 10, 25)

        tts = TextToSpeech(this, this)

        createInterface()

        if (SpeechRecognizer.isRecognitionAvailable(this)) {
            recognizer = SpeechRecognizer.createSpeechRecognizer(this)
            setupRecognizer()
        } else {
            status.text = "Speech recognition unavailable"
        }

        checkEnrollment()
    }

    private fun checkEnrollment() {
        if (
            checkSelfPermission(Manifest.permission.RECORD_AUDIO) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            status.text = "MICROPHONE PERMISSION REQUIRED"
            resultText.text =
                "Allow microphone access to set up your voice profile."

            requestPermissions(
                arrayOf(Manifest.permission.RECORD_AUDIO),
                MIC_PERMISSION
            )
            return
        }

        Thread {
            try {
                val authenticator = VoiceAuthenticator(this)

                val enrolled = try {
                    authenticator.hasEnrollment()
                } finally {
                    authenticator.close()
                }

                runOnUiThread {
                    if (enrolled) {
                        status.text = "VOICE PROFILE FOUND"
                        resultText.text =
                            "Your voice profile is saved on this phone."
                    } else {
                        beginEnrollment()
                    }
                }

            } catch (e: Exception) {
                runOnUiThread {
                    status.text = "VOICE SETUP ERROR"
                    resultText.text =
                        "Voice model could not be loaded: ${e.message}"
                }
            }
        }.start()
    }

    private fun beginEnrollment() {
        if (enrollmentInProgress) return

        if (
            checkSelfPermission(Manifest.permission.RECORD_AUDIO) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(
                arrayOf(Manifest.permission.RECORD_AUDIO),
                MIC_PERMISSION
            )
            return
        }

        enrollmentInProgress = true
        startButton.isEnabled = false

        status.text = "FIRST-TIME VOICE ENROLLMENT"
        resultText.text =
            "Please speak naturally for 10 seconds.\n\n" +
            "Use your normal speaking voice and avoid background noise."

        Thread {
            var errorMessage: String? = null

            try {
                val authenticator = VoiceAuthenticator(this)

                try {
                    if (!authenticator.hasEnrollment()) {
                        authenticator.enrollFromMicrophone()
                    }
                } finally {
                    authenticator.close()
                }

            } catch (e: Exception) {
                errorMessage = e.message ?: "Unknown enrollment error"
            }

            runOnUiThread {
                enrollmentInProgress = false
                startButton.isEnabled = true

                if (errorMessage == null) {
                    status.text = "VOICE PROFILE SAVED"
                    resultText.text =
                        "Your first voice profile has been saved on this phone."
                    speak("Voice enrollment completed, sir.")
                } else {
                    status.text = "VOICE ENROLLMENT FAILED"
                    resultText.text =
                        "Could not save your voice profile.\n$errorMessage\n\n" +
                        "Close and reopen Jarvis to try again."
                }
            }
        }.start()
    }

    private fun createInterface() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(22), dp(25), dp(22), dp(20))
            setBackgroundColor(Color.rgb(3, 10, 25))
        }

        val scroll = ScrollView(this)
        scroll.addView(root)

        val title = TextView(this).apply {
            text = "J.A.R.V.I.S"
            textSize = 32f
            setTextColor(Color.rgb(0, 220, 255))
            typeface = Typeface.create(
                "sans-serif-light",
                Typeface.BOLD
            )
            gravity = Gravity.CENTER
        }

        val subtitle = TextView(this).apply {
            text = "PERSONAL AI ASSISTANT"
            textSize = 11f
            letterSpacing = 0.3f
            setTextColor(Color.rgb(100, 170, 210))
            gravity = Gravity.CENTER
        }

        status = TextView(this).apply {
            text = "SYSTEM STARTING"
            textSize = 14f
            setTextColor(Color.rgb(0, 220, 255))
            gravity = Gravity.CENTER
        }

        orb = JarvisOrb(this)

        resultText = TextView(this).apply {
            text = "Hello! I am Jarvis.\nHow can I help you?"
            textSize = 17f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(dp(10), dp(15), dp(10), dp(15))
        }

        val languageRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }

        val hindiButton = makeButton("HINDI")
        val englishButton = makeButton("ENGLISH")

        hindiButton.setOnClickListener {
            hindiMode = true
            updateLanguage()
        }

        englishButton.setOnClickListener {
            hindiMode = false
            updateLanguage()
        }

        languageRow.addView(hindiButton)
        languageRow.addView(englishButton)

        val micButton = makeButton("🎤  TALK TO JARVIS")
        micButton.textSize = 18f
        micButton.setOnClickListener {
            listen()
        }

        val backgroundRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }

        startButton = makeButton("START JARVIS")
        val stopButton = makeButton("STOP JARVIS")

        startButton.setOnClickListener {
            if (enrollmentInProgress) {
                status.text = "VOICE ENROLLMENT IN PROGRESS"
                return@setOnClickListener
            }

            startWakeWordService()
        }

        stopButton.setOnClickListener {
            stopWakeWordService()
        }

        backgroundRow.addView(startButton)
        backgroundRow.addView(stopButton)

        val dialerButton = makeButton("MAKE JARVIS DEFAULT PHONE APP")
        dialerButton.setOnClickListener {
            requestDefaultDialer()
        }

        val footer = TextView(this).apply {
            text = "VOICE CONTROL  •  SMART ASSISTANT"
            textSize = 10f
            setTextColor(Color.rgb(65, 120, 160))
            gravity = Gravity.CENTER
        }

        root.addView(title)
        root.addView(subtitle)
        root.addView(status)

        root.addView(
            orb,
            LinearLayout.LayoutParams(dp(260), dp(260)).apply {
                gravity = Gravity.CENTER
                topMargin = dp(12)
                bottomMargin = dp(12)
            }
        )

        root.addView(resultText)
        root.addView(languageRow)
        root.addView(micButton)
        root.addView(dialerButton)
        root.addView(backgroundRow)
        root.addView(footer)

        setContentView(scroll)
    }

    private fun makeButton(label: String): Button {
        return Button(this).apply {
            text = label
            textSize = 13f
            setTextColor(Color.rgb(0, 220, 255))
            setBackgroundColor(Color.rgb(10, 35, 65))

            val params = LinearLayout.LayoutParams(
                0,
                dp(55),
                1f
            )
            params.setMargins(dp(5), dp(8), dp(5), dp(8))
            layoutParams = params
        }
    }

    private fun requestDefaultDialer() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val roleManager = getSystemService(RoleManager::class.java)

                if (roleManager == null) {
                    status.text = "DIALER ROLE UNAVAILABLE"
                    return
                }

                if (roleManager.isRoleHeld(RoleManager.ROLE_DIALER)) {
                    status.text = "JARVIS IS DEFAULT PHONE APP"
                    speak("Jarvis is already your default phone app.")
                    return
                }

                if (roleManager.isRoleAvailable(RoleManager.ROLE_DIALER)) {
                    startActivityForResult(
                        roleManager.createRequestRoleIntent(
                            RoleManager.ROLE_DIALER
                        ),
                        DIALER_REQUEST
                    )
                } else {
                    status.text = "DIALER ROLE NOT AVAILABLE"
                }

            } else {
                val intent = Intent(
                    TelecomManager.ACTION_CHANGE_DEFAULT_DIALER
                ).apply {
                    putExtra(
                        TelecomManager.EXTRA_CHANGE_DEFAULT_DIALER_PACKAGE_NAME,
                        packageName
                    )
                }

                startActivityForResult(intent, DIALER_REQUEST)
            }

        } catch (e: Exception) {
            status.text = "DEFAULT DIALER SETUP FAILED"
            resultText.text = e.message
        }
    }

    @Deprecated("Deprecated in Android API")
    override fun onActivityResult(
        requestCode: Int,
        resultCode: Int,
        data: Intent?
    ) {
        super.onActivityResult(requestCode, resultCode, data)

        if (requestCode == DIALER_REQUEST) {
            val isDefault = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                getSystemService(RoleManager::class.java)
                    ?.isRoleHeld(RoleManager.ROLE_DIALER) == true
            } else {
                getSystemService(TelecomManager::class.java)
                    ?.defaultDialerPackage == packageName
            }

            if (isDefault) {
                status.text = "JARVIS IS DEFAULT PHONE APP"
                resultText.text =
                    "Jarvis is now selected as your default phone app."
                speak("Jarvis is now your default phone app, sir.")
            } else {
                status.text = "DEFAULT PHONE APP NOT CHANGED"
                resultText.text =
                    "You did not select Jarvis as the default phone app."
            }
        }
    }

    private fun startWakeWordService() {
        if (
            checkSelfPermission(Manifest.permission.RECORD_AUDIO) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(
                arrayOf(Manifest.permission.RECORD_AUDIO),
                MIC_PERMISSION
            )
            return
        }

        if (
            Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(
                arrayOf(Manifest.permission.POST_NOTIFICATIONS),
                NOTIFICATION_PERMISSION
            )
            return
        }

        requestAudioFilesPermission()
    }

    private fun requestAudioFilesPermission() {
        val permission = if (Build.VERSION.SDK_INT >= 33) {
            Manifest.permission.READ_MEDIA_AUDIO
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }

        if (
            checkSelfPermission(permission) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(
                arrayOf(permission),
                AUDIO_FILES_PERMISSION
            )
        } else {
            launchWakeWordService()
        }
    }

    private fun launchWakeWordService() {
        try {
            val intent = Intent(this, WakeWordService::class.java)

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                startForegroundService(intent)
            } else {
                startService(intent)
            }

            status.text = "JARVIS SERVICE START REQUESTED"
            resultText.text =
                "Starting background voice service..."

        } catch (e: Exception) {
            status.text = "SERVICE START FAILED"
            resultText.text = e.toString()
        }
    }

    private fun stopWakeWordService() {
        stopService(
            Intent(this, WakeWordService::class.java)
        )

        status.text = "BACKGROUND LISTENING STOPPED"
        resultText.text =
            "Jarvis is no longer listening in the background."
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(
            requestCode,
            permissions,
            grantResults
        )

        when (requestCode) {
            MIC_PERMISSION -> {
                if (
                    checkSelfPermission(Manifest.permission.RECORD_AUDIO) ==
                    PackageManager.PERMISSION_GRANTED
                ) {
                    checkEnrollment()
                } else {
                    status.text = "MICROPHONE PERMISSION DENIED"
                    resultText.text =
                        "Microphone permission is required."
                }
            }

            NOTIFICATION_PERMISSION -> {
                launchWakeWordService()
            }

            AUDIO_FILES_PERMISSION -> {
                if (
                    grantResults.isNotEmpty() &&
                    grantResults[0] == PackageManager.PERMISSION_GRANTED
                ) {
                    launchWakeWordService()
                } else {
                    status.text = "MUSIC FILE ACCESS DENIED"
                    resultText.text =
                        "JARVIS can work, but music file access is required to play saved songs."
                }
            }
        }
    }

    private fun setupRecognizer() {
        recognizer?.setRecognitionListener(
            object : RecognitionListener {

                override fun onReadyForSpeech(params: Bundle?) {
                    status.text = "LISTENING..."
                    orb.active = true
                }

                override fun onBeginningOfSpeech() {
                    status.text = "HEARING YOUR VOICE"
                }

                override fun onRmsChanged(rmsdB: Float) {
                    orb.level = rmsdB
                }

                override fun onBufferReceived(buffer: ByteArray?) {}

                override fun onEndOfSpeech() {
                    status.text = "PROCESSING..."
                    orb.active = false
                }

                override fun onError(error: Int) {
                    orb.active = false
                    status.text = "READY"
                    resultText.text =
                        "I couldn't hear that. Please try again."
                }

                override fun onResults(results: Bundle?) {
                    orb.active = false

                    val matches = results?.getStringArrayList(
                        SpeechRecognizer.RESULTS_RECOGNITION
                    )

                    val command = matches?.firstOrNull()

                    if (!command.isNullOrBlank()) {
                        resultText.text = "You said:\n$command"
                        handleCommand(command.trim())
                    } else {
                        status.text = "READY"
                    }
                }

                override fun onPartialResults(partialResults: Bundle?) {}

                override fun onEvent(
                    eventType: Int,
                    params: Bundle?
                ) {}
            }
        )
    }

    private fun updateLanguage() {
        val locale = if (hindiMode) {
            Locale("hi", "IN")
        } else {
            Locale("en", "IN")
        }

        tts?.language = locale

        memory.save(
            "language_mode",
            if (hindiMode) "hi" else "en"
        )

        status.text = if (hindiMode) {
            "HINDI MODE ACTIVE"
        } else {
            "ENGLISH MODE ACTIVE"
        }
    }

    override fun onInit(result: Int) {
        if (result == TextToSpeech.SUCCESS) {
            ttsReady = true
            updateLanguage()
        }
    }

    private fun speak(message: String) {
        status.text = "JARVIS SPEAKING"
        resultText.text = message

        memory.saveConversation("Jarvis: $message")

        if (ttsReady) {
            tts?.speak(
                message,
                TextToSpeech.QUEUE_FLUSH,
                null,
                "JARVIS_SPEECH"
            )
        }
    }

    private fun listen() {
        if (enrollmentInProgress) {
            status.text = "VOICE ENROLLMENT IN PROGRESS"
            return
        }

        if (
            checkSelfPermission(Manifest.permission.RECORD_AUDIO) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(
                arrayOf(Manifest.permission.RECORD_AUDIO),
                MIC_PERMISSION
            )
            return
        }

        if (recognizer == null) {
            speak("Speech recognition is not available.")
            return
        }

        try {
            val intent = Intent(
                RecognizerIntent.ACTION_RECOGNIZE_SPEECH
            ).apply {
                putExtra(
                    RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                    RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
                )
                putExtra(
                    RecognizerIntent.EXTRA_LANGUAGE,
                    currentLocale
                )
                putExtra(
                    RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE,
                    currentLocale
                )
                putExtra(
                    RecognizerIntent.EXTRA_PROMPT,
                    if (hindiMode) {
                        "Jarvis sun raha hai..."
                    } else {
                        "Jarvis is listening..."
                    }
                )
            }

            recognizer?.startListening(intent)

        } catch (e: Exception) {
            speak("Unable to start voice recognition.")
        }
    }

    private fun handleCommand(command: String) {
        memory.saveConversation("You: $command")

        val lower = command.lowercase(Locale.ROOT)
        val name = extractName(lower)

        when {
            name != null -> {
                memory.save("user_name", name)
                speak(
                    if (hindiMode) {
                        "Theek hai sir, main aapka naam $name yaad rakhunga."
                    } else {
                        "Okay sir, I will remember your name as $name."
                    }
                )
            }

            has(
                lower,
                "what is my name",
                "mera naam kya hai",
                "do you know my name"
            ) -> {
                val savedName = memory.get("user_name")

                speak(
                    if (savedName != null) {
                        "Aapka naam $savedName hai."
                    } else {
                        "Aapne abhi tak apna naam nahi bataya."
                    }
                )
            }

            has(
                lower,
                "hello",
                "hi",
                "hey",
                "namaste",
                "salaam"
            ) -> {
                val savedName = memory.get("user_name")
                speak(
                    if (hindiMode) {
                        "Hello ${savedName ?: "sir"}! Main aapki kya madad kar sakta hoon?"
                    } else {
                        "Hello ${savedName ?: "sir"}! How can I help you?"
                    }
                )
            }

            has(lower, "time", "samay", "kitne baje") -> {
                val time = SimpleDateFormat(
                    "hh:mm a",
                    Locale.getDefault()
                ).format(Date())

                speak("The time is $time")
            }

            has(lower, "date", "tarikh", "aaj ki date") -> {
                val date = SimpleDateFormat(
                    "dd MMMM yyyy",
                    Locale.getDefault()
                ).format(Date())

                speak("Today's date is $date")
            }

            isKnownAppCommand(lower) -> {
                launchRequestedApp(command)
            }

            has(lower, "camera") -> openCamera()

            has(lower, "google", "search", "internet") -> {
                openGoogleSearch(command)
            }

            has(
                lower,
                "open",
                "launch",
                "khol",
                "kholo",
                "chalao",
                "start"
            ) -> {
                launchRequestedApp(command)
            }

            else -> askGemini(command)
        }
    }

    private fun isKnownAppCommand(command: String): Boolean {
        return has(
            command,
            "youtube",
            "whatsapp",
            "instagram",
            "facebook",
            "bgmi",
            "pubg",
            "battlegrounds",
            "chrome",
            "gmail",
            "google maps",
            "maps",
            "play store",
            "free fire"
        )
    }

    private fun launchRequestedApp(command: String) {
        val opened = AppLauncher.launch(this, command)

        if (opened != null) {
            speak("Opening $opened, sir.")
        } else {
            speak(
                "Sorry sir, I could not find or open that app."
            )
        }
    }

    private fun askGemini(message: String) {
        status.text = "JARVIS THINKING..."
        orb.active = true

        Thread {
            var connection: HttpURLConnection? = null

            try {
                val history = JSONArray()
                val lines = memory.getConversation()
                    .lines()
                    .takeLast(20)

                for (line in lines) {
                    when {
                        line.startsWith("You: ") -> {
                            history.put(
                                JSONObject()
                                    .put("role", "user")
                                    .put(
                                        "text",
                                        line.removePrefix("You: ")
                                    )
                            )
                        }

                        line.startsWith("Jarvis: ") -> {
                            history.put(
                                JSONObject()
                                    .put("role", "model")
                                    .put(
                                        "text",
                                        line.removePrefix("Jarvis: ")
                                    )
                            )
                        }
                    }
                }

                val body = JSONObject()
                    .put("message", message)
                    .put("history", history)

                connection = URL(workerUrl)
                    .openConnection() as HttpURLConnection

                connection.requestMethod = "POST"
                connection.connectTimeout = 20000
                connection.readTimeout = 30000
                connection.doOutput = true

                connection.setRequestProperty(
                    "Content-Type",
                    "application/json"
                )

                connection.outputStream.use {
                    it.write(
                        body.toString().toByteArray(Charsets.UTF_8)
                    )
                }

                val code = connection.responseCode

                val stream = if (code in 200..299) {
                    connection.inputStream
                } else {
                    connection.errorStream
                }

                val response = stream.bufferedReader().use {
                    it.readText()
                }

                val json = JSONObject(response)

                if (code !in 200..299) {
                    throw Exception(
                        json.optString(
                            "error",
                            "Gemini request failed"
                        )
                    )
                }

                val answer = json.optString("reply", "").trim()

                if (answer.isBlank()) {
                    throw Exception("Empty AI response")
                }

                runOnUiThread {
                    orb.active = false
                    speak(answer)
                }

            } catch (e: Exception) {
                runOnUiThread {
                    orb.active = false
                    status.text = "AI CONNECTION ERROR"

                    speak(
                        if (hindiMode) {
                            "Sir, abhi AI se connection nahi ho pa raha. Internet ya API settings check kijiye."
                        } else {
                            "Sir, I cannot connect to the AI right now. Please check the internet or API settings."
                        }
                    )
                }
            } finally {
                connection?.disconnect()
            }
        }.start()
    }

    private fun extractName(command: String): String? {
        val prefixes = listOf(
            "remember my name is",
            "my name is",
            "remember that my name is",
            "mera naam",
            "my name"
        )

        for (prefix in prefixes) {
            if (command.startsWith(prefix)) {
                val name = command.removePrefix(prefix)
                    .replace("yaad rakhna", "")
                    .replace("yaad rakh", "")
                    .replace("hai", "")
                    .trim()
                    .trimEnd('.', '!', '?')

                if (name.isNotBlank()) {
                    return name.split(" ").joinToString(" ") {
                        it.replaceFirstChar { char ->
                            char.uppercase()
                        }
                    }
                }
            }
        }

        return null
    }

    private fun has(
        command: String,
        vararg words: String
    ): Boolean {
        return words.any { command.contains(it) }
    }

    private fun openCamera() {
        try {
            startActivity(
                Intent("android.media.action.IMAGE_CAPTURE")
            )
            speak("Opening camera")
        } catch (e: Exception) {
            speak("Camera is not available.")
        }
    }

    private fun openGoogleSearch(command: String) {
        val query = command
            .replace("search", "", ignoreCase = true)
            .replace("google", "", ignoreCase = true)
            .replace("on", "", ignoreCase = true)
            .replace("for", "", ignoreCase = true)
            .trim()

        val url = if (query.isBlank()) {
            "https://www.google.com"
        } else {
            "https://www.google.com/search?q=${Uri.encode(query)}"
        }

        speak("Searching on Google")
        openWeb(url)
    }

    private fun openWeb(url: String) {
        try {
            startActivity(
                Intent(
                    Intent.ACTION_VIEW,
                    Uri.parse(url)
                )
            )
        } catch (e: Exception) {
            speak("Unable to open the website.")
        }
    }

    private fun dp(value: Int): Int {
        return (
            value * resources.displayMetrics.density
        ).toInt()
    }

    @Suppress("DEPRECATION")
    override fun onBackPressed() {
        moveTaskToBack(true)
    }

    override fun onDestroy() {
        recognizer?.cancel()
        recognizer?.destroy()
        recognizer = null

        tts?.stop()
        tts?.shutdown()
        tts = null

        super.onDestroy()
    }
}

class JarvisOrb(context: android.content.Context) : View(context) {

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    var active = false
        set(value) {
            field = value
            invalidate()
        }

    var level = 0f

    private val cyan = Color.rgb(0, 220, 255)
    private val blue = Color.rgb(0, 100, 220)

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)

        val cx = width / 2f
        val cy = height / 2f
        val radius = width.coerceAtMost(height) * 0.34f

        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 2f
        paint.color = cyan
        paint.alpha = 180

        canvas.drawCircle(cx, cy, radius, paint)
        canvas.drawCircle(cx, cy, radius * 0.82f, paint)

        paint.strokeWidth = 1.5f
        paint.alpha = 120
        canvas.drawCircle(cx, cy, radius * 1.15f, paint)

        for (i in 0 until 48) {
            val angle = Math.toRadians(i * 7.5)
            val inner = radius * 1.2f
            val outer = if (i % 4 == 0) {
                radius * 1.38f
            } else {
                radius * 1.28f
            }

            canvas.drawLine(
                cx + cos(angle).toFloat() * inner,
                cy + sin(angle).toFloat() * inner,
                cx + cos(angle).toFloat() * outer,
                cy + sin(angle).toFloat() * outer,
                paint
            )
        }

        paint.style = Paint.Style.FILL
        paint.color = blue
        paint.alpha = 70
        canvas.drawCircle(cx, cy, radius * 0.72f, paint)

        paint.color = cyan
        paint.alpha = 230

        val pulse = if (active) {
            radius * (
                0.12f + (level.coerceIn(0f, 10f) / 100f)
            )
        } else {
            radius * 0.12f
        }

        canvas.drawCircle(cx, cy, pulse, paint)

        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 3f
        paint.alpha = 200
        canvas.drawCircle(cx, cy, radius * 0.55f, paint)

        paint.strokeWidth = 2f

        for (i in 0 until 24) {
            val angle = Math.toRadians(i * 15.0)

            val wave = if (active) {
                (
                    sin(
                        i.toDouble() +
                            System.currentTimeMillis() / 180.0
                    ) * 10
                ).toFloat()
            } else {
                0f
            }

            val r1 = radius * 0.88f
            val r2 = r1 + 7f + wave

            canvas.drawLine(
                cx + cos(angle).toFloat() * r1,
                cy + sin(angle).toFloat() * r1,
                cx + cos(angle).toFloat() * r2,
                cy + sin(angle).toFloat() * r2,
                paint
            )
        }

        if (active) {
            postInvalidateDelayed(40)
        }
    }
}
