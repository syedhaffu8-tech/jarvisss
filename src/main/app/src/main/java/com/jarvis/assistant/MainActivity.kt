
package com.jarvis.assistant

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.RecognitionListener
import android.speech.tts.TextToSpeech
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import java.util.Locale

class MainActivity : Activity(), TextToSpeech.OnInitListener {

    private var tts: TextToSpeech? = null
    private var speechRecognizer: SpeechRecognizer? = null
    private lateinit var status: TextView
    private lateinit var resultText: TextView

    private var hindiMode = true
    private var ttsReady = false

    private val speechLocale: String
        get() = if (hindiMode) "hi-IN" else "en-IN"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        tts = TextToSpeech(this, this)

        val layout = LinearLayout(this)
        layout.orientation = LinearLayout.VERTICAL
        layout.gravity = Gravity.CENTER
        layout.setPadding(25, 30, 25, 30)

        val title = TextView(this)
        title.text = "JARVIS"
        title.textSize = 34f
        title.gravity = Gravity.CENTER

        status = TextView(this)
        status.text = "Namaste! Main Jarvis hoon."
        status.textSize = 20f
        status.gravity = Gravity.CENTER

        resultText = TextView(this)
        resultText.text = "Aapki command yahan dikhegi"
        resultText.textSize = 17f
        resultText.gravity = Gravity.CENTER

        val hindiButton = Button(this)
        hindiButton.text = "Hindi"

        val englishButton = Button(this)
        englishButton.text = "English"

        val micButton = Button(this)
        micButton.text = "🎤 Speak to Jarvis"

        layout.addView(title)
        layout.addView(status)
        layout.addView(resultText)
        layout.addView(hindiButton)
        layout.addView(englishButton)
        layout.addView(micButton)

        setContentView(layout)

        hindiButton.setOnClickListener {
            hindiMode = true
            updateLanguage()
        }

        englishButton.setOnClickListener {
            hindiMode = false
            updateLanguage()
        }

        micButton.setOnClickListener {
            startListening()
        }

        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(
                arrayOf(Manifest.permission.RECORD_AUDIO), 1
            )
        }

        if (SpeechRecognizer.isRecognitionAvailable(this)) {
            speechRecognizer = SpeechRecognizer.createSpeechRecognizer(this)
            speechRecognizer?.setRecognitionListener(object : RecognitionListener {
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
                    status.text = if (hindiMode) {
                        "Dobara koshish karo."
                    } else {
                        "Please try again."
                    }
                }

                override fun onResults(results: Bundle?) {
                    val matches = results?.getStringArrayList(
                        SpeechRecognizer.RESULTS_RECOGNITION
                    )
                    val command = matches?.firstOrNull() ?: return
                    resultText.text = command
                    handleCommand(command.lowercase(Locale.ROOT))
                }

                override fun onPartialResults(partialResults: Bundle?) {}
                override fun onEvent(eventType: Int, params: Bundle?) {}
            })
        }
    }

    override fun onInit(statusCode: Int) {
        if (statusCode == TextToSpeech.SUCCESS) {
            ttsReady = true
            updateLanguage()
        }
    }

    private fun updateLanguage() {
        val locale = if (hindiMode) Locale("hi", "IN")
                     else Locale("en", "IN")

        val result = tts?.setLanguage(locale)

        status.text = if (hindiMode) {
            "Hindi mode chalu hai."
        } else {
            "English mode is on."
        }

        if (result == TextToSpeech.LANG_MISSING_DATA ||
            result == TextToSpeech.LANG_NOT_SUPPORTED) {
            status.text = "Is language ka voice phone mein available nahi hai."
        }
    }

    private fun speak(message: String) {
        status.text = message
        if (ttsReady) {
            tts?.speak(message, TextToSpeech.QUEUE_FLUSH, null, "jarvis")
        }
    }

    private fun startListening() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 1)
            return
        }

        if (speechRecognizer == null) {
            speak("Speech service available nahi hai.")
            return
        }

        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
        intent.putExtra(
            RecognizerIntent.EXTRA_LANGUAGE_MODEL,
            RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
        )
        intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE, speechLocale)
        intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, speechLocale)

        speechRecognizer?.startListening(intent)
    }

    private fun handleCommand(command: String) {
        when {
            command.contains("hello") || command.contains("hi") ||
            command.contains("namaste") || command.contains("salaam") -> {
                speak(if (hindiMode) "Namaste! Aap kaise hain?"
                      else "Hello! How are you?")
            }

            command.contains("time") || command.contains("samay") ||
            command.contains("kitne baje") -> {
                val time = java.text.SimpleDateFormat(
                    "hh:mm a", Locale.getDefault()
                ).format(java.util.Date())
                speak(if (hindiMode) "Abhi $time baj rahe hain."
                      else "The time is $time")
            }

            command.contains("youtube") -> {
                speak(if (hindiMode) "YouTube khol raha hoon."
                      else "Opening YouTube.")
                val launch = packageManager.getLaunchIntentForPackage(
                    "com.google.android.youtube"
                )
                if (launch != null) startActivity(launch)
                else openWeb("https://www.youtube.com")
            }

            command.contains("google") -> {
                speak(if (hindiMode) "Google khol raha hoon."
                      else "Opening Google.")
                openWeb("https://www.google.com")
            }

            command.startsWith("search ") ||
            command.startsWith("google par ") ||
            command.startsWith("search karo ") ||
            command.startsWith("khojo ") -> {
                val query = command
                    .removePrefix("search ")
                    .removePrefix("google par ")
                    .removePrefix("search karo ")
                    .removePrefix("khojo ")
                speak(if (hindiMode) "Internet par search kar raha hoon."
                      else "Searching the internet.")
                openWeb("https://www.google.com/search?q=${Uri.encode(query)}")
            }

            else -> {
                speak(if (hindiMode) "Maaf kijiye, ye command abhi mujhe nahi aati."
                      else "Sorry, I don't know that command yet.")
            }
        }
    }

    private fun openWeb(url: String) {
        startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
    }

    override fun onDestroy() {
        speechRecognizer?.destroy()
        tts?.shutdown()
        super.onDestroy()
    }
}
