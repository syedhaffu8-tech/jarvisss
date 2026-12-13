
package com.jarvis.assistant

import android.telecom.Call
import android.telecom.InCallService
import android.telecom.VideoProfile
import android.util.Log

class CallControlService : InCallService() {

    companion object {
        private const val TAG = "JarvisCallControl"

        @Volatile
        private var currentService: CallControlService? = null

        fun answerCall(): Boolean {
            val service = currentService ?: return false

            val ringingCall = service.calls.firstOrNull {
                it.state == Call.STATE_RINGING
            } ?: return false

            return try {
                ringingCall.answer(VideoProfile.STATE_AUDIO_ONLY)
                Log.i(TAG, "Incoming call answered")
                true
            } catch (e: Exception) {
                Log.e(TAG, "Could not answer call", e)
                false
            }
        }

        fun endCall(): Boolean {
            val service = currentService ?: return false

            val call = service.calls.firstOrNull {
                it.state == Call.STATE_ACTIVE ||
                it.state == Call.STATE_RINGING ||
                it.state == Call.STATE_DIALING ||
                it.state == Call.STATE_CONNECTING
            } ?: return false

            return try {
                call.disconnect()
                Log.i(TAG, "Call disconnected")
                true
            } catch (e: Exception) {
                Log.e(TAG, "Could not end call", e)
                false
            }
        }

        fun isCallRinging(): Boolean {
            return currentService?.calls?.any {
                it.state == Call.STATE_RINGING
            } == true
        }
    }

    override fun onCreate() {
        super.onCreate()
        currentService = this
        Log.i(TAG, "Call control service created")
    }

    override fun onCallAdded(call: Call) {
        super.onCallAdded(call)
        currentService = this
        Log.i(TAG, "Call added. State: ${call.state}")
    }

    override fun onCallRemoved(call: Call) {
        super.onCallRemoved(call)
        Log.i(TAG, "Call removed")

        if (calls.isEmpty()) {
            currentService = this
        }
    }

    override fun onDestroy() {
        if (currentService === this) {
            currentService = null
        }

        super.onDestroy()
        Log.i(TAG, "Call control service destroyed")
    }
}
