
package com.jarvis.assistant

import android.app.Activity
import android.os.Bundle
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

class CallScreenActivity : Activity() {

    private lateinit var statusText: TextView
    private lateinit var answerButton: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(32, 32, 32, 32)
            setBackgroundColor(0xFF101820.toInt())
        }

        statusText = TextView(this).apply {
            text = if (CallControlService.isCallRinging()) {
                "Incoming Call"
            } else {
                "Call in Progress"
            }
            textSize = 26f
            setTextColor(0xFFFFFFFF.toInt())
            gravity = Gravity.CENTER
        }

        answerButton = Button(this).apply {
            text = "ANSWER CALL"
            setOnClickListener {
                val success = CallControlService.answerCall()
                statusText.text = if (success) {
                    "Answering call..."
                } else {
                    "No incoming call found"
                }
            }
        }

        val endButton = Button(this).apply {
            text = "END CALL"
            setOnClickListener {
                val success = CallControlService.endCall()
                statusText.text = if (success) {
                    "Ending call..."
                } else {
                    "No active call found"
                }
            }
        }

        layout.addView(statusText)
        layout.addView(answerButton)
        layout.addView(endButton)

        setContentView(layout)

        answerButton.isEnabled = CallControlService.isCallRinging()
    }
}
