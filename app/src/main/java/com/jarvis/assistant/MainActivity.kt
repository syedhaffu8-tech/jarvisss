
package com.jarvis.assistant

import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.speech.RecognizerIntent
import android.speech.RecognitionListener
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : Activity(), TextToSpeech.OnInitListener {

    private var tts: TextToSpeech? = null
    private var recognizer: SpeechRecognizer? = null
    private lateinit var status: TextView
    private lateinit var resultText: TextView
    private var hindiMode = true
    private var ttsReady = false

    private val locale: String
        get() = if (hindiMode) "hi-IN" else "en-IN"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        tts = TextToSpeech(this, this)

        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(24, 30, 24, 30)
        }

        val title = TextView(this).apply {
            text = "J.A.R.V.I.S"
            textSize = 32f
            gravity = Gravity.CENTER
        }

        status = TextView(this).apply {
            text = "Namaste! Main Jarvis hoon."
            textSize = 20f
            gravity = Gravity.CENTER
        }

        resultText = TextView(this).apply {
            text = "Aapki command yahan dikhegi"
            textSize = 16f
            gravity = Gravity.CENTER
        }

        val hindi = Button(this).apply { text = "Hindi" }
        val english = Button(this).apply { text = "English" }
        val mic = Button(this).apply { text = "🎤 Speak to Jarvis" }

        layout.addView(title)
        layout.addView(status)
        layout.addView(resultText)
        layout.addView(hindi)
        layout.addView(english)
        layout.addView(mic)
        setContentView(layout)

        hindi.setOnClickListener {
            hindiMode = true
            updateLanguage()
        }

        english.setOnClickListener {
            hindiMode = false
            updateLanguage()
        }

        mic.setOnClickListener { listen() }

        if (checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(
                arrayOf(android.Manifest.permission.RECORD_AUDIO), 1
            )
        }

        if (SpeechRecognizer.isRecognitionAvailable(this)) {
            recognizer = SpeechRecognizer.createSpeechRecognizer(this)
            recognizer?.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {
                    status.text = "Sun raha hoon..."
                }
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(rmsdB: Float) {}
                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEndOfSpeech() {
                    status.text = "Samajh raha hoon..."
                }
                override fun onError(error: Int) {
                    status.text = "Dobara koshish karo."
                }
                override fun onResults(results: Bundle?) {
                    val words = results?.getStringArrayList(
                        SpeechRecognizer.RESULTS_RECOGNITION
                    )
                    val command = words?.firstOrNull() ?: return
                    resultText.text = command
                    handleCommand(command.lowercase(Locale.ROOT))
                }
                override fun onPartialResults(partialResults: Bundle?) {}
                override fun onEvent(eventType: Int, params: Bundle?) {}
            })
        }
    }

    override fun onInit(result: Int) {
        if (result == TextToSpeech.SUCCESS) {
            ttsReady = true
            updateLanguage()
        }
    }

    private fun updateLanguage() {
        val language = if (hindiMode) Locale("hi", "IN")
                       else Locale("en", "IN")
        val result = tts?.setLanguage(language)
        status.text = if (hindiMode) "Hindi mode chalu hai."
                      else "English mode is on."
        if (result == TextToSpeech.LANG_MISSING_DATA ||
            result == TextToSpeech.LANG_NOT_SUPPORTED) {
            status.text = "Voice language available nahi hai."
        }
    }

    private fun speak(message: String) {
        status.text = message
        if (ttsReady) {
            tts?.speak(message, TextToSpeech.QUEUE_FLUSH, null, "jarvis")
        }
    }

    private fun listen() {
        if (checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(
                arrayOf(android.Manifest.permission.RECORD_AUDIO), 1
            )
            return
        }

        val speech = recognizer
        if (speech == null) {
            speak("Speech service available nahi hai.")
            return
        }

        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(
                RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
            )
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, locale)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, locale)
        }
        speech.startListening(intent)
    }

    private fun handleCommand(raw: String) {
        val command = raw.lowercase(Locale.ROOT)

        when {
            has(command, "hello", "hi", "namaste", "salaam",
                "हेलो", "नमस्ते", "सलाम") -> {
                speak("Namaste! Aap kaise hain?")
            }

            has(command, "time", "samay", "kitne baje", "समय") -> {
                val time = SimpleDateFormat(
                    "hh:mm a", Locale.getDefault()
                ).format(Date())
                speak("Abhi $time baj rahe hain.")
            }

            has(command, "date", "today date", "tarikh", "तारीख") -> {
                val date = SimpleDateFormat(
                    "dd MMMM yyyy", Locale.getDefault()
                ).format(Date())
                speak("Aaj $date hai.")
            }

            has(command, "youtube", "यूट्यूब") -> {
                openApp("com.google.android.youtube", "YouTube")
            }

            has(command, "whatsapp", "व्हाट्सएप", "व्हाट्सऐप",
                "व्हाट्स अप") -> {
                openApp("com.whatsapp", "WhatsApp")
            }

            has(command, "instagram", "इंस्टाग्राम") -> {
                openApp("com.instagram.android", "Instagram")
            }

            has(command, "facebook", "फेसबुक") -> {
                openApp("com.facebook.katana", "Facebook")
            }

            has(command, "camera", "कैमरा") -> {
                val intent = Intent("android.media.action.IMAGE_CAPTURE")
                try {
                    startActivity(intent)
                    speak("Camera khol raha hoon.")
                } catch (e: Exception) {
                    speak("Camera nahi khul saka.")
                }
            }

            has(command, "google", "गूगल") &&
                !has(command, "search", "khojo", "खोजो") -> {
                openWeb("https://www.google.com")
            }

            has(command, "search", "khojo", "google par",
                "खोजो", "सर्च") -> {
                val query = command
                    .replace("search karo", "")
                    .replace("search", "")
                    .replace("google par", "")
                    .replace("khojo", "")
                    .replace("खोजो", "")
                    .replace("सर्च", "")
                    .trim()

                if (query.isNotBlank()) {
                    speak("Internet par search kar raha hoon.")
                    openWeb(
                        "https://www.google.com/search?q=${Uri.encode(query)}"
                    )
                } else {
                    speak("Kya search karna hai?")
                }
            }

            has(command, "open", "khol", "kholo", "chalao",
                "ओपन", "खोलो", "खोल") -> {
                openInstalledApp(command)
            }

            else -> {
                speak("Maaf kijiye, ye command abhi mujhe nahi aati.")
            }
        }
    }

    private fun has(text: String, vararg words: String): Boolean {
        return words.any { text.contains(it) }
    }

    private fun openApp(packageName: String, name: String) {
        val launch = packageManager.getLaunchIntentForPackage(packageName)
        if (launch != null) {
            speak("$name khol raha hoon.")
            startActivity(launch)
        } else {
            speak("$name phone mein nahi mila.")
        }
    }

    private fun openInstalledApp(command: String) {
        val packages = packageManager.getInstalledPackages(0)

        val app = packages.firstOrNull { info ->
            val label = info.applicationInfo?.loadLabel(packageManager)
                ?.toString()?.lowercase(Locale.ROOT) ?: ""
            val cleanCommand = command
                .replace("open", "")
                .replace("khol", "")
                .replace("kholo", "")
                .replace("chalao", "")
                .replace("ओपन", "")
                .replace("खोलो", "")
                .replace("खोल", "")
                .trim()

            cleanCommand.isNotBlank() &&
                (label == cleanCommand || label.contains(cleanCommand))
        }

        if (app != null) {
            val launch = packageManager.getLaunchIntentForPackage(
                app.packageName
            )
            if (launch != null) {
                speak("App khol raha hoon.")
                startActivity(launch)
            } else {
                speak("Is app ko nahi khol sakta.")
            }
        } else {
            speak("Ye app nahi mila.")
        }
    }

    private fun openWeb(url: String) {
        speak("Website khol raha hoon.")
        startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
    }

    override fun onDestroy() {
        recognizer?.destroy()
        tts?.shutdown()
        super.onDestroy()
    }
}

