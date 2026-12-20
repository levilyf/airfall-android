package com.airfall.agent

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.SystemClock
import android.util.DisplayMetrics
import android.view.WindowManager
import java.io.ByteArrayOutputStream

class ScreenCaptureService : Service() {
    private var projection: MediaProjection? = null
    private var display: VirtualDisplay? = null
    private var reader: ImageReader? = null
    private var worker: HandlerThread? = null
    private var lastFrameAt = 0L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            BrainClient.disconnect()
            stopSelf()
            return START_NOT_STICKY
        }
        createChannel()
        val stopIntent = Intent(this, ScreenCaptureService::class.java).setAction(ACTION_STOP)
        val stopPending = PendingIntent.getService(this, 732, stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val notification = Notification.Builder(this, CHANNEL)
            .setContentTitle("Airfall is sharing your screen")
            .setContentText("Screen frames are sent to your configured brain connection.")
            .setSmallIcon(android.R.drawable.ic_menu_view)
            .addAction(Notification.Action.Builder(null, "Stop Airfall", stopPending).build())
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        } else startForeground(NOTIFICATION_ID, notification)

        val resultCode = intent?.getIntExtra(EXTRA_RESULT_CODE, 0) ?: 0
        @Suppress("DEPRECATION")
        val data = intent?.getParcelableExtra(EXTRA_RESULT_DATA) as? Intent
        if (data == null || resultCode == 0) {
            BrainClient.disconnect()
            stopSelf()
            return START_NOT_STICKY
        }
        try {
            val manager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            projection = manager.getMediaProjection(resultCode, data)
            projection?.registerCallback(object : MediaProjection.Callback() {
                override fun onStop() {
                    BrainClient.disconnect()
                    stopSelf()
                }
            }, Handler(mainLooper))
            startCapture()
            if (display == null) {
                BrainClient.disconnect()
                stopSelf()
            }
        } catch (e: Exception) {
            BrainClient.disconnect()
            stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun startCapture() {
        val metrics = DisplayMetrics()
        @Suppress("DEPRECATION")
        (getSystemService(WINDOW_SERVICE) as WindowManager).defaultDisplay.getRealMetrics(metrics)
        val width = metrics.widthPixels.coerceAtMost(1440)
        val height = (metrics.heightPixels * (width.toFloat() / metrics.widthPixels)).toInt()
        AirfallCoordinates.scaleX = metrics.widthPixels.toFloat() / width
        AirfallCoordinates.scaleY = metrics.heightPixels.toFloat() / height
        AirfallCoordinates.maxX = (metrics.widthPixels - 1).coerceAtLeast(0).toFloat()
        AirfallCoordinates.maxY = (metrics.heightPixels - 1).coerceAtLeast(0).toFloat()
        val density = metrics.densityDpi
        worker = HandlerThread("airfall-screen").also { it.start() }
        val handler = Handler(worker!!.looper)
        reader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2)
        reader!!.setOnImageAvailableListener({ source ->
            val now = SystemClock.elapsedRealtime()
            if (now - lastFrameAt < 700L) {
                source.acquireLatestImage()?.close()
                return@setOnImageAvailableListener
            }
            val image = source.acquireLatestImage() ?: return@setOnImageAvailableListener
            try {
                val secureField = AirfallAccessibilityService.instance?.hasSecureField() != false
                if (secureField) {
                    BrainClient.updateCaptureHold("Accessibility cannot verify that the visible screen has no password field.")
                    return@setOnImageAvailableListener
                }
                BrainClient.updateCaptureHold(null)
                val plane = image.planes[0]
                val pixelStride = plane.pixelStride
                val rowPadding = plane.rowStride - pixelStride * image.width
                val paddedWidth = image.width + rowPadding / pixelStride
                val bitmap = Bitmap.createBitmap(paddedWidth, image.height, Bitmap.Config.ARGB_8888)
                var cropped: Bitmap? = null
                try {
                    bitmap.copyPixelsFromBuffer(plane.buffer)
                    cropped = Bitmap.createBitmap(bitmap, 0, 0, image.width, image.height)
                    val output = ByteArrayOutputStream()
                    cropped.compress(Bitmap.CompressFormat.JPEG, 55, output)
                    BrainClient.sendFrame(output.toByteArray(), image.width, image.height)
                    lastFrameAt = now
                } finally {
                    cropped?.recycle()
                    bitmap.recycle()
                }
            } catch (_: Exception) {
            } finally {
                image.close()
            }
        }, handler)
        display = projection?.createVirtualDisplay(
            "AirfallCapture", width, height, density,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            reader!!.surface, null, handler
        )
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            val channel = NotificationChannel(CHANNEL, "Airfall screen sharing", NotificationManager.IMPORTANCE_LOW)
            (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).createNotificationChannel(channel)
        }
    }

    override fun onDestroy() {
        display?.release()
        reader?.close()
        projection?.stop()
        worker?.quitSafely()
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }

    companion object {
        const val EXTRA_RESULT_CODE = "result_code"
        const val EXTRA_RESULT_DATA = "result_data"
        private const val CHANNEL = "airfall_screen"
        private const val NOTIFICATION_ID = 731
        private const val ACTION_STOP = "com.airfall.agent.STOP"
    }
}
