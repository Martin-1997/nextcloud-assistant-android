package com.zeitlerit.ncassistant.data.local

import android.content.Context
import android.media.MediaRecorder
import android.os.Build
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject

/** Voice recording for audio inputs (interface so tests can fake it). */
interface VoiceRecorder {
    fun start()

    /** Stops recording and returns the recorded file, or null if nothing was recorded. */
    fun stop(): File?
}

/** Records microphone audio to an AAC/M4A file (for speech-to-text style inputs). */
class AudioRecorder
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val localFiles: LocalFiles,
    ) : VoiceRecorder {
        private var recorder: MediaRecorder? = null
        private var output: File? = null

        override fun start() {
            stopQuietly()
            val file = File(localFiles.tempDir(), "recording-${System.currentTimeMillis()}.m4a")
            val mediaRecorder =
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    MediaRecorder(context)
                } else {
                    @Suppress("DEPRECATION")
                    MediaRecorder()
                }
            mediaRecorder.apply {
                setAudioSource(MediaRecorder.AudioSource.MIC)
                setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                setAudioSamplingRate(SAMPLE_RATE)
                setAudioEncodingBitRate(BIT_RATE)
                setOutputFile(file.absolutePath)
                prepare()
                start()
            }
            recorder = mediaRecorder
            output = file
        }

        override fun stop(): File? {
            val file = output
            runCatching { recorder?.stop() }
            recorder?.release()
            recorder = null
            output = null
            return file?.takeIf { it.exists() && it.length() > 0 }
        }

        private fun stopQuietly() {
            runCatching { recorder?.release() }
            recorder = null
        }

        private companion object {
            const val SAMPLE_RATE = 44_100
            const val BIT_RATE = 96_000
        }
    }
