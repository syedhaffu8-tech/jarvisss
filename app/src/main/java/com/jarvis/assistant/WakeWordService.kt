
package com.jarvis.assistant

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.widget.Toast
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

class WakeWordService : Service() {

    companion object {
        const val CHANNEL_ID = "jarvis_wake_channel"
        const val NOTIFICATION_ID = 101

        private const val VOICE_MATCH_THRESHOLD = 0.45f
        private const val SESSION_TIMEOUT = 2 * 60 * 1000L
        private const val TAG = "WakeWordService"
    }

    private enum class Mode {
        WAKE, COMMAND
    }

    private var mode = Mode.WAKE
    private var recognizer: SpeechRecognizer? = null
    private var tts: TextToSpeech? = null

    private lateinit var memory: MemoryManager

    private val handler = Handler(Looper.getMainLooper())

    private var active = false
    private var isListening = false
    private var processing = false
    private var ttsReady = false
    private var wakeTriggered = false

    private var sessionAuthenticated = false

    private var pendingSpeech: String? = null
    private var pendingAfterSpeech: (() -> Unit)? = null

    private val workerUrl =
        "https://jarvis.syedhaffu8.workers.dev/"

    private val restartRunnable = Runnable {
        startRecognition()
    }

    private val sessionTimeoutRunnable = Runnable {
        sessionAuthenticated = false

        Log.i(TAG, "Secure session expired")

        if (active) {
            updateNotification(
                "Session expired. Voice verification required"
            )
        }
    }

    private fun refreshSessionTimeout() {
        if (!sessionAuthenticated) return

        handler.removeCallbacks(sessionTimeoutRunnable)

        handler.postDelayed(
            sessionTimeoutRunnable,
            SESSION_TIMEOUT
        )
    }

    private fun clearSecureSession() {
        sessionAuthenticated = false
        handler.removeCallbacks(sessionTimeoutRunnable)
    }

    override fun onCreate() {
        super.onCreate()

        memory = MemoryManager(this)
        createNotificationChannel()

        tts = TextToSpeech(this) { status ->
            handler.post {
                if (status == TextToSpeech.SUCCESS) {
                    ttsReady = true

                    val initialLanguage = tts?.setLanguage(Locale.UK)

                    if (
                        initialLanguage == TextToSpeech.LANG_MISSING_DATA ||
                        initialLanguage == TextToSpeech.LANG_NOT_SUPPORTED
                    ) {
                        tts?.setLanguage(Locale("en", "IN"))
                    }

                    tts?.setSpeechRate(0.94f)
                    tts?.setPitch(0.92f)

                    tts?.setOnUtteranceProgressListener(
                        object : UtteranceProgressListener() {

                            override fun onStart(id: String?) {}

                            override fun onDone(id: String?) {
                                handler.post {
                                    finishSpeech()
                                }
                            }

                            @Deprecated("Deprecated in Java")
                            override fun onError(id: String?) {
                                handler.post {
                                    finishSpeech()
                                }
                            }
                        }
                    )

                    val waiting = pendingSpeech
                    pendingSpeech = null

                    if (waiting != null) {
                        speakNow(waiting)
                    } else if (active) {
                        startRecognition()
                    }
                }
            }
        }
    }

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int
    ): Int {

        try {
            val notification =
                createNotification("Starting JARVIS")

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
                )
            } else {
                startForeground(
                    NOTIFICATION_ID,
                    notification
                )
            }

        } catch (e: Exception) {
            Log.e(TAG, "Foreground service failed", e)

            Toast.makeText(
                this,
                "JARVIS service error: ${e.message}",
                Toast.LENGTH_LONG
            ).show()

            stopSelf()
            return START_NOT_STICKY
        }

        if (active) return START_NOT_STICKY

        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            Log.e(TAG, "Speech recognition is unavailable")

            Toast.makeText(
                this,
                "Speech recognition is unavailable",
                Toast.LENGTH_LONG
            ).show()

            stopSelf()
            return START_NOT_STICKY
        }

        active = true
        mode = Mode.WAKE
        clearSecureSession()

        recognizer?.destroy()

        recognizer =
            SpeechRecognizer.createSpeechRecognizer(this)

        recognizer?.setRecognitionListener(
            object : RecognitionListener {

                override fun onReadyForSpeech(params: Bundle?) {
                    isListening = true
                }

                override fun onBeginningOfSpeech() {}

                override fun onRmsChanged(rmsdB: Float) {}

                override fun onBufferReceived(buffer: ByteArray?) {}

                override fun onEndOfSpeech() {
                    isListening = false
                }

                override fun onError(error: Int) {
                    isListening = false

                    Log.w(TAG, "Speech recognition error: $error")

                    if (active && !processing) {
                        scheduleRestart()
                    }
                }

                override fun onResults(results: Bundle?) {
                    isListening = false

                    val matches =
                        results?.getStringArrayList(
                            SpeechRecognizer.RESULTS_RECOGNITION
                        )

                    val spokenText =
                        matches?.firstOrNull()?.trim()

                    if (mode == Mode.WAKE) {

                        // Call commands work without saying Hey Jarvis.
                        if (
                            !spokenText.isNullOrBlank() &&
                            handleCallCommand(spokenText)
                        ) {
                            return
                        }

                        // App commands also work without saying Hey Jarvis.
                        if (
                            !spokenText.isNullOrBlank() &&
                            isAppLaunchCommand(spokenText)
                        ) {
                            launchRequestedApp(spokenText)
                            return
                        }

                        if (checkWakeWord(results)) {
                            onWakeDetected()
                        } else {
                            scheduleRestart()
                        }

                    } else {

                        if (!spokenText.isNullOrBlank()) {
                            processCommand(spokenText)
                        } else {
                            mode = Mode.WAKE

                            speakAndResume(
                                "I didn't catch that. Please try again."
                            )
                        }
                    }
                }

                override fun onPartialResults(partialResults: Bundle?) {
                    if (
                        mode == Mode.WAKE &&
                        checkWakeWord(partialResults)
                    ) {
                        onWakeDetected()
                    }
                }

                override fun onEvent(eventType: Int, params: Bundle?) {}
            }
        )

        if (ttsReady) {
            startRecognition()
        }

        return START_NOT_STICKY
    }

    private fun startRecognition() {
        if (
            !active ||
            isListening ||
            processing ||
            !ttsReady
        ) {
            return
        }

        if (mode == Mode.WAKE) {
            wakeTriggered = false
            updateNotification("Listening for Hey Jarvis or direct commands")
        } else {
            updateNotification("Listening for your command")
        }

        val language =
            if (mode == Mode.WAKE) {
                "en-IN"
            } else if (memory.get("language_mode") == "en") {
                "en-IN"
            } else {
                "hi-IN"
            }

        val speechIntent = Intent(
            RecognizerIntent.ACTION_RECOGNIZE_SPEECH
        ).apply {
            putExtra(
                RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
            )
            putExtra(
                RecognizerIntent.EXTRA_LANGUAGE,
                language
            )
            putExtra(
                RecognizerIntent.EXTRA_PARTIAL_RESULTS,
                true
            )
            putExtra(
                RecognizerIntent.EXTRA_MAX_RESULTS,
                5
            )
        }

        try {
            isListening = true
            recognizer?.startListening(speechIntent)

        } catch (e: Exception) {
            Log.e(TAG, "Could not start speech recognition", e)
            isListening = false
            scheduleRestart()
        }
    }

    private fun normalizeCommand(command: String): String {
        return command
            .lowercase(Locale.ROOT)
            .replace(Regex("[^a-z0-9\\s]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    private fun handleCallCommand(command: String): Boolean {
        val text = normalizeCommand(command)

        val pickCommands = listOf(
            "pick call",
            "pick the call",
            "answer call",
            "answer the call",
            "answer phone",
            "answer the phone",
            "call uthao",
            "phone uthao"
        )

        val cutCommands = listOf(
            "cut call",
            "cut the call",
            "end call",
            "end the call",
            "hang up",
            "disconnect call",
            "call kaato",
            "phone kaato"
        )

        val isPickCommand = pickCommands.any {
            text == it || text.endsWith(" $it")
        }

        val isCutCommand = cutCommands.any {
            text == it || text.endsWith(" $it")
        }

        if (!isPickCommand && !isCutCommand) {
            return false
        }

        if (processing || !active) {
            return true
        }

        processing = true
        mode = Mode.WAKE

        val success = try {
            if (isPickCommand) {
                CallControlService.answerCall()
            } else {
                CallControlService.endCall()
            }
        } catch (e: Exception) {
            Log.e(TAG, "Call command failed", e)
            false
        }

        val reply = when {
            isPickCommand && success ->
                "Answering the call, sir."

            isPickCommand ->
                "No incoming call found, sir."

            isCutCommand && success ->
                "Ending the call, sir."

            else ->
                "No active call found, sir."
        }

        updateNotification(
            if (success) "Call command executed"
            else "Call command not available"
        )

        speakAndResume(reply)
        return true
    }

    private fun checkWakeWord(results: Bundle?): Boolean {
        if (wakeTriggered) return false

        val matches =
            results?.getStringArrayList(
                SpeechRecognizer.RESULTS_RECOGNITION
            ) ?: return false

        val wakeWords = listOf(
            "hey jarvis",
            "hey jervis",
            "ok jarvis",
            "okay jarvis",
            "jarvis"
        )

        return matches.any { match ->
            wakeWords.any {
                match.lowercase(Locale.ROOT).contains(it)
            }
        }
    }

    private fun onWakeDetected() {
        if (wakeTriggered || !active || processing) return

        wakeTriggered = true
        processing = true
        mode = Mode.COMMAND

        handler.removeCallbacks(restartRunnable)

        try {
            recognizer?.cancel()
        } catch (_: Exception) {}

        isListening = false

        if (sessionAuthenticated) {
            handler.removeCallbacks(sessionTimeoutRunnable)

            updateNotification("Secure session active")

            speakText("Yes sir. Please speak normally.") {
                refreshSessionTimeout()
                processing = false
                startRecognition()
            }

            return
        }

        updateNotification("Checking your voice")

        speakText("Yes sir. Please speak normally.") {
            verifyVoice()
        }
    }

    private fun verifyVoice() {
        if (!active) return

        Thread {
            var score: Float? = null
            var errorMessage: String? = null

            try {
                val authenticator = VoiceAuthenticator(this)

                try {
                    if (!authenticator.hasEnrollment()) {
                        throw IllegalStateException(
                            "No saved voice profile. Please enroll your voice first."
                        )
                    }

                    score = authenticator.verifyFromMicrophone()

                } finally {
                    authenticator.close()
                }

            } catch (e: Exception) {
                errorMessage = e.message ?: "Voice check failed"
            }

            handler.post {
                if (!active) return@post

                if (score == null) {
                    clearSecureSession()
                    processing = false
                    mode = Mode.WAKE
                    updateNotification("Voice check failed")

                    speakAndResume(
                        errorMessage ?: "Voice verification failed."
                    )
                    return@post
                }

                val similarity = score!!

                memory.save(
                    "last_voice_similarity",
                    String.format(Locale.US, "%.4f", similarity)
                )

                if (similarity >= VOICE_MATCH_THRESHOLD) {

                    sessionAuthenticated = true
                    refreshSessionTimeout()

                    processing = false
                    mode = Mode.COMMAND

                    updateNotification("Secure session active")

                    speakText(
                        "Voice matched. How can I help you, sir?"
                    ) {
                        refreshSessionTimeout()
                        startRecognition()
                    }

                } else {

                    clearSecureSession()

                    processing = false
                    mode = Mode.WAKE

                    updateNotification("Voice not matched")

                    speakAndResume(
                        "Sorry sir. Your voice did not match. Access denied."
                    )
                }
            }
        }.start()
    }

    private fun isKnownAppCommand(command: String): Boolean {
        val apps = listOf(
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

        return apps.any { command.contains(it) }
    }

    private fun isAppLaunchCommand(command: String): Boolean {
        val lower = command.lowercase(Locale.ROOT)

        val openWords = listOf(
            "open",
            "launch",
            "khol",
            "kholo",
            "khol do",
            "chalao",
            "start"
        )

        return isKnownAppCommand(lower) ||
            openWords.any { lower.contains(it) }
    }

    private fun launchRequestedApp(command: String) {
        if (!active || processing) return

        processing = true
        updateNotification("Opening requested app")

        memory.saveConversation("You: $command")

        val opened = try {
            AppLauncher.launch(this, command)
        } catch (e: Exception) {
            Log.e(TAG, "App launch failed", e)
            null
        }

        val reply = if (opened != null) {
            "Opening $opened, sir."
        } else {
            "Sorry sir, I could not find or open that app."
        }

        memory.saveConversation("Jarvis: $reply")

        processing = false
        mode = Mode.WAKE

        updateNotification(
            if (opened != null) {
                "Opened $opened"
            } else {
                "App could not be opened"
            }
        )

        speakAndResume(reply)
    }

    private fun processCommand(command: String) {
        if (processing || !active) return

        if (handleCallCommand(command)) {
            return
        }

        if (isAppLaunchCommand(command)) {
            launchRequestedApp(command)
            return
        }

        processing = true
        updateNotification("JARVIS is thinking")

        val history = JSONArray()

        memory.getConversation()
            .lines()
            .takeLast(20)
            .forEach { line ->

                when {
                    line.startsWith("You: ") -> {
                        history.put(
                            JSONObject()
                                .put("role", "user")
                                .put("text", line.removePrefix("You: "))
                        )
                    }

                    line.startsWith("Jarvis: ") -> {
                        history.put(
                            JSONObject()
                                .put("role", "model")
                                .put("text", line.removePrefix("Jarvis: "))
                        )
                    }
                }
            }

        memory.saveConversation("You: $command")

        Thread {
            var answer = ""
            var connection: HttpURLConnection? = null

            try {
                connection =
                    URL(workerUrl).openConnection() as HttpURLConnection

                connection.requestMethod = "POST"
                connection.connectTimeout = 15000
                connection.readTimeout = 30000
                connection.doOutput = true

                connection.setRequestProperty(
                    "Content-Type",
                    "application/json"
                )

                val body = JSONObject().apply {
                    put("message", command)
                    put("history", history)
                }

                connection.outputStream.use {
                    it.write(
                        body.toString().toByteArray(Charsets.UTF_8)
                    )
                }

                val responseCode = connection.responseCode

                val stream =
                    if (responseCode in 200..299) {
                        connection.inputStream
                    } else {
                        connection.errorStream
                    }

                val response = stream.bufferedReader().use {
                    it.readText()
                }

                if (responseCode !in 200..299) {
                    throw Exception("AI server error")
                }

                answer = JSONObject(response).optString(
                    "reply",
                    "Sorry sir, I could not understand."
                )

            } catch (e: Exception) {
                Log.e(TAG, "AI request failed", e)

                answer =
                    "Sorry sir, I am having trouble connecting."

            } finally {
                connection?.disconnect()
            }

            if (answer.isBlank()) {
                answer = "Sorry sir, I could not understand."
            }

            memory.saveConversation("Jarvis: $answer")

            handler.post {
                if (active) {
                    processing = false
                    mode = Mode.WAKE
                    speakAndResume(answer)
                }
            }
        }.start()
    }

    private fun speakAndResume(text: String) {
        if (!active) return

        speakText(text) {
            if (sessionAuthenticated) {
                refreshSessionTimeout()
            }

            startRecognition()
        }
    }

    private fun speakText(
        text: String,
        after: () -> Unit
    ) {
        if (!ttsReady) {
            pendingSpeech = text
            pendingAfterSpeech = after
            return
        }

        pendingAfterSpeech = after
        speakNow(text)
    }

    private fun speakNow(text: String) {
        if (!ttsReady) return

        val engine = tts ?: return

        val containsHindiScript = text.any {
            it in '\u0900'..'\u097F'
        }

        if (containsHindiScript) {
            val result = engine.setLanguage(Locale("hi", "IN"))

            if (
                result == TextToSpeech.LANG_MISSING_DATA ||
                result == TextToSpeech.LANG_NOT_SUPPORTED
            ) {
                engine.setLanguage(Locale("en", "IN"))
            }
        } else {
            val result = engine.setLanguage(Locale.UK)

            if (
                result == TextToSpeech.LANG_MISSING_DATA ||
                result == TextToSpeech.LANG_NOT_SUPPORTED
            ) {
                engine.setLanguage(Locale("en", "IN"))
            }
        }

        engine.setSpeechRate(0.94f)
        engine.setPitch(0.92f)

        val result = engine.speak(
            text,
            TextToSpeech.QUEUE_FLUSH,
            null,
            "JARVIS_${System.currentTimeMillis()}"
        )

        if (result == TextToSpeech.ERROR) {
            finishSpeech()
        }
    }

    private fun finishSpeech() {
        val action = pendingAfterSpeech
        pendingAfterSpeech = null
        action?.invoke()
    }

    private fun scheduleRestart() {
        if (!active || processing) return

        handler.removeCallbacks(restartRunnable)

        handler.postDelayed(
            restartRunnable,
            1200
        )
    }

    private fun updateNotification(message: String) {
        val manager =
            getSystemService(NotificationManager::class.java)

        manager.notify(
            NOTIFICATION_ID,
            createNotification(message)
        )
    }

    private fun createNotification(text: String): Notification {
        val builder =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                Notification.Builder(this, CHANNEL_ID)
            } else {
                Notification.Builder(this)
            }

        return builder
            .setContentTitle("JARVIS is active")
            .setContentText(text)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setOngoing(true)
            .build()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "JARVIS Wake Word",
                NotificationManager.IMPORTANCE_LOW
            )

            getSystemService(NotificationManager::class.java)
                .createNotificationChannel(channel)
        }
    }

    override fun onDestroy() {
        active = false

        clearSecureSession()
        handler.removeCallbacks(restartRunnable)

        try {
            recognizer?.cancel()
            recognizer?.destroy()
        } catch (_: Exception) {}

        recognizer = null

        tts?.stop()
        tts?.shutdown()
        tts = null

        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
