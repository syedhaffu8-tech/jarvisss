
package com.jarvis.assistant

import android.telecom.Call
import android.telecom.InCallService
import android.telecom.VideoProfile
import android.util.Log

class CallControlService : InCallService() {

    companion object {
        private const val TAG = "JarvisCallControl"

        private val trackedCalls = LinkedHashSet<Call>()

        @Synchronized
        fun answerCall(): Boolean {
            val call = trackedCalls.firstOrNull {
                it.state == Call.STATE_RINGING
            } ?: return false

            return try {
                call.answer(VideoProfile.STATE_AUDIO_ONLY)
                Log.i(TAG, "Call answer requested")
                true
            } catch (e: Exception) {
                Log.e(TAG, "Answer failed", e)
                false
            }
        }

        @Synchronized
        fun endCall(): Boolean {
            val call = trackedCalls.firstOrNull {
                it.state == Call.STATE_ACTIVE ||
                it.state == Call.STATE_RINGING ||
                it.state == Call.STATE_DIALING ||
                it.state == Call.STATE_CONNECTING
            } ?: return false

            return try {
                call.disconnect()
                Log.i(TAG, "Call end requested")
                true
            } catch (e: Exception) {
                Log.e(TAG, "End call failed", e)
                false
            }
        }

        @Synchronized
        fun isCallRinging(): Boolean {
            return trackedCalls.any {
                it.state == Call.STATE_RINGING
            }
        }
    }

    override fun onCallAdded(call: Call) {
        super.onCallAdded(call)

        synchronized(trackedCalls) {
            trackedCalls.add(call)
        }

        Log.i(TAG, "Call added: ${call.state}")

        call.registerCallback(object : Call.Callback() {
            override fun onStateChanged(
                call: Call,
                state: Int
            ) {
                Log.i(TAG, "Call state changed: $state")
            }
        })
    }

    override fun onCallRemoved(call: Call) {
        synchronized(trackedCalls) {
            trackedCalls.remove(call)
        }

        super.onCallRemoved(call)
        Log.i(TAG, "Call removed")
    }

    override fun onDestroy() {
        synchronized(trackedCalls) {
            trackedCalls.clear()
        }

        super.onDestroy()
    }
}
