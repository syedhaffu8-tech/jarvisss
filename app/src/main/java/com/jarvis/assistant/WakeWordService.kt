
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

    // Preferred installed voices. The phone's TTS engine must provide these voices.
    private var britishVoice: android.speech.tts.Voice? = null
    private var hindiVoice: android.speech.tts.Voice? = null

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
