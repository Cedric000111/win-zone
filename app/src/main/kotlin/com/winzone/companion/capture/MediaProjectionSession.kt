package com.winzone.companion.capture

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.MediaRecorder
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import com.winzone.companion.util.BitmapUtils
import com.winzone.companion.util.Constants
import timber.log.Timber
import java.io.File
import kotlin.math.max
import kotlin.math.roundToInt

data class RecordedVideoResult(
    val file: File,
    val durationMs: Long
)

class MediaProjectionSession(
    private val context: Context,
    private val onRevoked: () -> Unit
) {
    private var projection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null

    private var mediaRecorder: MediaRecorder? = null
    private var recorderDisplay: VirtualDisplay? = null
    private var currentOutputFile: File? = null
    private var recordingStartedAtMs: Long = 0L

    val isRunning: Boolean
        get() = projection != null && virtualDisplay != null

    val isRecordingVideo: Boolean
        get() = mediaRecorder != null

    fun start(resultCode: Int, data: Intent) {
        val mpm = context.getSystemService(MediaProjectionManager::class.java)
        projection = mpm.getMediaProjection(resultCode, data)

        projection?.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() {
                Timber.w("MediaProjection revoked or stopped by system")
                release()
                onRevoked()
            }
        }, Handler(Looper.getMainLooper()))

        val metrics = context.resources.displayMetrics
        val width = metrics.widthPixels
        val height = metrics.heightPixels
        val density = metrics.densityDpi

        Timber.i("Starting virtual display: %dx%d, density %d", width, height, density)

        imageReader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2)
        virtualDisplay = projection?.createVirtualDisplay(
            "winzone-capture",
            width, height, density,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            imageReader?.surface, null, null
        )
    }

    fun startVideoRecording(outputFile: File): Boolean {
        val activeProjection = projection ?: return false
        if (mediaRecorder != null) {
            Timber.d("Video recording already active")
            return false
        }

        return try {
            val metrics = context.resources.displayMetrics
            val (recWidth, recHeight) = computeEvenVideoSize(
                metrics.widthPixels,
                metrics.heightPixels,
                Constants.VIDEO_MAX_EDGE
            )

            val recorder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                MediaRecorder(context)
            } else {
                @Suppress("DEPRECATION")
                MediaRecorder()
            }

            recorder.apply {
                setVideoSource(MediaRecorder.VideoSource.SURFACE)
                setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                setOutputFile(outputFile.absolutePath)
                setVideoSize(recWidth, recHeight)
                setVideoEncoder(MediaRecorder.VideoEncoder.H264)
                setVideoEncodingBitRate(Constants.VIDEO_BIT_RATE)
                setVideoFrameRate(Constants.VIDEO_FRAME_RATE)
                prepare()
            }

            val display = activeProjection.createVirtualDisplay(
                "winzone-recorder",
                recWidth,
                recHeight,
                metrics.densityDpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                recorder.surface,
                null,
                null
            )

            recorder.start()
            mediaRecorder = recorder
            recorderDisplay = display
            currentOutputFile = outputFile
            recordingStartedAtMs = System.currentTimeMillis()
            Timber.i("Started MP4 video recording (%dx%d) -> %s", recWidth, recHeight, outputFile.name)
            true
        } catch (e: Exception) {
            Timber.e(e, "Failed to start MediaRecorder video recording")
            cleanupRecorderOnly()
            if (outputFile.exists()) {
                outputFile.delete()
            }
            false
        }
    }

    fun stopVideoRecording(): RecordedVideoResult? {
        val recorder = mediaRecorder ?: return null
        val file = currentOutputFile
        val durationMs = (System.currentTimeMillis() - recordingStartedAtMs).coerceAtLeast(0L)

        try {
            recorder.stop()
        } catch (e: Exception) {
            Timber.w(e, "MediaRecorder stop() threw exception")
        }

        cleanupRecorderOnly()

        return if (file != null && file.exists() && file.length() > 0L) {
            Timber.i("Stopped MP4 recording: %s (%d bytes, %d ms)", file.name, file.length(), durationMs)
            RecordedVideoResult(file = file, durationMs = durationMs)
        } else {
            file?.delete()
            null
        }
    }

    private fun cleanupRecorderOnly() {
        try {
            recorderDisplay?.release()
        } catch (e: Exception) {
            Timber.w(e, "Error releasing recorder VirtualDisplay")
        }
        recorderDisplay = null

        try {
            mediaRecorder?.reset()
            mediaRecorder?.release()
        } catch (e: Exception) {
            Timber.w(e, "Error releasing MediaRecorder")
        }
        mediaRecorder = null
        currentOutputFile = null
    }

    private fun computeEvenVideoSize(width: Int, height: Int, maxEdge: Int): Pair<Int, Int> {
        val longest = max(width, height).coerceAtLeast(2)
        val scale = if (longest > maxEdge) maxEdge.toFloat() / longest else 1f
        val scaledW = ((width * scale).roundToInt() and 1.inv()).coerceAtLeast(2)
        val scaledH = ((height * scale).roundToInt() and 1.inv()).coerceAtLeast(2)
        return scaledW to scaledH
    }

    fun acquireLatestBitmap(): Bitmap? {
        val reader = imageReader ?: return null
        val image = reader.acquireLatestImage() ?: return null
        return try {
            BitmapUtils.imageToBitmap(image)
        } catch (e: Exception) {
            Timber.w(e, "Error converting image to bitmap")
            null
        } finally {
            image.close()
        }
    }

    fun release() {
        try {
            cleanupRecorderOnly()
            virtualDisplay?.release()
            virtualDisplay = null
            imageReader?.close()
            imageReader = null
            projection?.stop()
            projection = null
            Timber.i("MediaProjectionSession released")
        } catch (e: Exception) {
            Timber.e(e, "Error releasing MediaProjectionSession")
        }
    }
}
