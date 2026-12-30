package com.delusions.camera.video

import android.Manifest
import android.annotation.SuppressLint
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.provider.MediaStore
import androidx.camera.video.MediaStoreOutputOptions
import androidx.camera.video.Recorder
import androidx.camera.video.Recording
import androidx.camera.video.VideoCapture
import androidx.camera.video.VideoRecordEvent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import com.delusions.camera.diagnostics.DebugLog
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Owns the single active recording. Main thread only. */
class VideoRecorderController {
    var videoCapture by mutableStateOf<VideoCapture<Recorder>?>(null)
    var isRecording by mutableStateOf(false)
        private set
    var durationNanos by mutableLongStateOf(0L)
        private set
    private var recording: Recording? = null

    @SuppressLint("MissingPermission")
    fun start(context: Context, onStatus: (String) -> Unit) {
        val capture = videoCapture ?: return onStatus("VIDEO IS STARTING OR UNAVAILABLE")
        if (isRecording) return
        val app = context.applicationContext
        val name = "DELUSIONS_" + SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, "$name.mp4")
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/DELUSIONS")
            }
        }
        val options = MediaStoreOutputOptions.Builder(app.contentResolver, MediaStore.Video.Media.EXTERNAL_CONTENT_URI)
            .setContentValues(values)
            .build()
        try {
            var pending = capture.output.prepareRecording(app, options)
            val audio = ContextCompat.checkSelfPermission(app, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
            if (audio) pending = pending.withAudioEnabled()
            durationNanos = 0L
            isRecording = true
            recording = pending.start(ContextCompat.getMainExecutor(app)) { event ->
                durationNanos = event.recordingStats.recordedDurationNanos
                if (event is VideoRecordEvent.Start) onStatus(if (audio) "RECORDING" else "RECORDING · NO AUDIO")
                if (event is VideoRecordEvent.Finalize) {
                    recording = null
                    isRecording = false
                    // Unbind / background also finalizes a playable file (SOURCE_INACTIVE).
                    val saved = !event.hasError() ||
                        event.error == VideoRecordEvent.Finalize.ERROR_SOURCE_INACTIVE
                    if (!saved) DebugLog.error("VIDEO", "Recording failed · code=${event.error} · ${event.cause?.message}")
                    onStatus(if (saved) "SAVED · VIDEO" else "VIDEO FAILED · ${event.error}")
                }
            }
        } catch (error: Exception) {
            isRecording = false
            DebugLog.exception("VIDEO", "Could not start recording", error)
            onStatus("VIDEO FAILED")
        }
    }

    fun stop() {
        recording?.stop()
    }
}
