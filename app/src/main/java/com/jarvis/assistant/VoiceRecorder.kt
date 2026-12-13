
package com.jarvis.assistant

import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder

object VoiceRecorder {

    private const val SAMPLE_RATE = 16000

    fun record(durationMs: Int): ShortArray {
        require(durationMs > 0) {
            "Recording duration must be positive"
        }

        val minBuffer = AudioRecord.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )

        require(minBuffer > 0) {
            "Microphone buffer initialization failed"
        }

        val bufferSize = maxOf(minBuffer, 4096)

        val recorder = AudioRecord(
            MediaRecorder.AudioSource.VOICE_RECOGNITION,
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            bufferSize
        )

        try {
            check(recorder.state == AudioRecord.STATE_INITIALIZED) {
                "Microphone could not be initialized"
            }

            val totalSamples = SAMPLE_RATE * durationMs / 1000
            val output = ShortArray(totalSamples)
            val buffer = ShortArray(bufferSize / 2)

            recorder.startRecording()

            check(
                recorder.recordingState ==
                    AudioRecord.RECORDSTATE_RECORDING
            ) {
                "Microphone recording did not start"
            }

            var offset = 0

            while (offset < totalSamples) {
                val count = minOf(
                    buffer.size,
                    totalSamples - offset
                )

                val read = recorder.read(
                    buffer,
                    0,
                    count,
                    AudioRecord.READ_BLOCKING
                )

                if (read < 0) {
                    throw IllegalStateException(
                        "Audio recording failed: $read"
                    )
                }

                if (read > 0) {
                    System.arraycopy(
                        buffer,
                        0,
                        output,
                        offset,
                        read
                    )
                    offset += read
                }
            }

            return output

        } finally {
            try {
                if (
                    recorder.recordingState ==
                    AudioRecord.RECORDSTATE_RECORDING
                ) {
                    recorder.stop()
                }
            } catch (_: Exception) {
            }

            recorder.release()
        }
    }
}
