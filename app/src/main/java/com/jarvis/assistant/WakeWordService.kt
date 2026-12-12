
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
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

class WakeWordService : Service() {

    companion object {
        const val CHANNEL_ID = "jarvis_wake_channel"
        const val NOTIFICATION_ID = 101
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

    private var pendingSpeech: String? = null
    private var pendingAfterSpeech: (() -> Unit)? = null

    private val workerUrl = "https://jarvis.syedhaffu8.workers.dev/"

    private val restartRunnable = Runnable {
        startRecognition()
    }

    override fun onCreate() {
        super.onCreate()

        memory = MemoryManager(this)
        createNotificationChannel()

        tts = TextToSpeech(this) { status ->
            if (status == TextToSpeech.SUCCESS) {
                ttsReady = true

                val language = if (
                    memory.get("language_mode") == "en"
                ) {
                    Locale("en", "IN")
                } else {
                    Locale("hi", "IN")
                }

                val result = tts?.setLanguage(language)

                if (result == TextToSpeech.LANG_MISSING_DATA ||
                    result == TextToSpeech.LANG_NOT_SUPPORTED
                ) {
                    tts?.setLanguage(Locale.US)
                }

                tts?.setOnUtteranceProgressListener(
                    object : UtteranceProgressListener() {
                        override fun onStart(id: String?) {}

                        override fun onDone(id: String?) {
                            handler.post {
                                val action = pendingAfterSpeech
                                pendingAfterSpeech = null
                                action?.invoke()
                            }
                        }

                        @Deprecated("Deprecated in Java")
                        override fun onError(id: String?) {
                            handler.post {
                                pendingAfterSpeech?.invoke()
                                pendingAfterSpeech = null
                            }
                        }
                    }
                )

                pendingSpeech?.let {
                    val text = it
                    pendingSpeech = null
                    speakNow(text)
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
            val notification = createNotification("Listening for Hey Jarvis")

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        } catch (e: Exception) {
            stopSelf()
            return START_NOT_STICKY
        }

        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            stopSelf()
            return START_NOT_STICKY
        }

        if (active) return START_NOT_STICKY

        active = true
        mode = Mode.WAKE

        recognizer?.destroy()
        recognizer = SpeechRecognizer.createSpeechRecognizer(this)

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

                    if (active && !processing) {
                        scheduleRestart()
                    }
                }

                override fun onResults(results: Bundle?) {
                    isListening = false

                    val matches = results?.getStringArrayList(
                        SpeechRecognizer.RESULTS_RECOGNITION
                    )

                    val spokenText = matches?.firstOrNull()?.trim()

                    if (mode == Mode.WAKE) {
                        if (checkWakeWord(results)) {
                            onWakeDetected()
                        } else {
                            scheduleRestart()
                        }
                    } else {
                        if (!spokenText.isNullOrBlank()) {
                            processCommand(spokenText)
                        } else {
                            speakAndResume("I didn't catch that. Please try again.")
                        }
                    }
                }

                override fun onPartialResults(partialResults: Bundle?) {
                    if (mode == Mode.WAKE &&
                        checkWakeWord(partialResults)
                    ) {
                        onWakeDetected()
                    }
                }

                override fun onEvent(
                    eventType: Int,
                    params: Bundle?
                ) {}
            }
        )

        if (ttsReady) {
            startRecognition()
        }

        return START_NOT_STICKY
    }

    private fun startRecognition() {
        if (!active || isListening || processing) return

        if (mode == Mode.WAKE) {
            wakeTriggered = false
            updateNotification("Listening for Hey Jarvis")
        } else {
            updateNotification("Listening for your command")
        }

        val language = if (mode == Mode.WAKE) {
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
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, language)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
        }

        try {
            isListening = true
            recognizer?.startListening(speechIntent)
        } catch (e: Exception) {
            isListening = false
            scheduleRestart()
        }
    }

    private fun checkWakeWord(results: Bundle?): Boolean {
        if (wakeTriggered) return false

        val matches = results?.getStringArrayList(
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
            val spoken = match.lowercase(Locale.ROOT)
            wakeWords.any { spoken.contains(it) }
        }
    }

    private fun onWakeDetected() {
        if (wakeTriggered || !active) return

        wakeTriggered = true
        mode = Mode.COMMAND

        handler.removeCallbacks(restartRunnable)

        try {
            recognizer?.cancel()
        } catch (_: Exception) {
        }

        isListening = false

        speakAndResume("Yes sir?")
    }

    private fun speakAndResume(text: String) {
        if (!active) return

        speakText(text) {
            if (mode == Mode.WAKE) {
                startRecognition()
            } else {
                startRecognition()
            }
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

        tts?.speak(
            text,
            TextToSpeech.QUEUE_FLUSH,
            null,
            "JARVIS_${System.currentTimeMillis()}"
        )
    }

    private fun processCommand(command: String) {
        if (processing || !active) return

        processing = true
        updateNotification("JARVIS is thinking")

        val oldHistory = memory.getConversation()
            .lines()
            .takeLast(20)
            .joinToString("\n")

        memory.saveConversation("You: $command")

        Thread {
            var answer = ""

            try {
                val connection = URL(workerUrl)
                    .openConnection() as HttpURLConnection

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
                    put("history", oldHistory)
                }

                connection.outputStream.use {
                    it.write(body.toString().toByteArray(Charsets.UTF_8))
                }

                val response = connection.inputStream
                    .bufferedReader()
                    .use { it.readText() }

                val json = JSONObject(response)
                answer = json.optString(
                    "reply",
                    "Sorry sir, I could not understand."
                )

                connection.disconnect()

            } catch (e: Exception) {
                answer = "Sorry sir, I am having trouble connecting."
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

    private fun scheduleRestart() {
        if (!active || processing) return

        handler.removeCallbacks(restartRunnable)
        handler.postDelayed(restartRunnable, 1200)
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
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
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

            val manager =
                getSystemService(NotificationManager::class.java)

            manager.createNotificationChannel(channel)
        }
    }

    override fun onDestroy() {
        active = false
        handler.removeCallbacks(restartRunnable)

        try {
            recognizer?.cancel()
            recognizer?.destroy()
        } catch (_: Exception) {
        }

        recognizer = null

        tts?.stop()
        tts?.shutdown()
        tts = null

        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? {
        return null
    }
}
