
package com.jarvis.assistant

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView

class DialerActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(24, 24, 24, 24)
        }

        val title = TextView(this).apply {
            text = "JARVIS PHONE"
            textSize = 26f
        }

        val numberInput = EditText(this).apply {
            hint = "Enter phone number"
            inputType = 3
            setSingleLine(true)
        }

        val callButton = Button(this).apply {
            text = "CALL"
            setOnClickListener {
                val number = numberInput.text.toString().trim()

                if (number.isNotEmpty()) {
                    val intent = Intent(
                        Intent.ACTION_DIAL,
                        Uri.parse("tel:$number")
                    )
                    startActivity(intent)
                } else {
                    numberInput.error = "Enter a phone number"
                }
            }
        }

        layout.addView(title)
        layout.addView(numberInput)
        layout.addView(callButton)

        setContentView(layout)
    }
}
