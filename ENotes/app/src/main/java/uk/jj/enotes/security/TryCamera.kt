// SPDX-License-Identifier: GPL-3.0-only
// ENotes – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.enotes.security

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.SystemClock
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import java.io.ByteArrayOutputStream
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Takes one front-camera photo after a wrong try, if the user switched that on and allowed the camera.
 * The photo goes straight into the encrypted wrong-try log in memory; it is never written to storage as a picture.
 */
object TryCamera {
    private val executor = Executors.newSingleThreadExecutor()

    fun allowed(ctx: Context) = ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED

    fun capture(ctx: Context, owner: LifecycleOwner, onJpeg: (ByteArray) -> Unit) {
        if (!allowed(ctx)) return
        try {
            val future = ProcessCameraProvider.getInstance(ctx)
            val main = ContextCompat.getMainExecutor(ctx)
            future.addListener({
                try {
                    val provider = future.get()
                    if (!provider.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA)) return@addListener
                    val capture = ImageCapture.Builder().setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY).build()
                    provider.unbindAll()
                    provider.bindToLifecycle(owner, CameraSelector.DEFAULT_FRONT_CAMERA, capture)
                    capture.takePicture(executor, object : ImageCapture.OnImageCapturedCallback() {
                        override fun onCaptureSuccess(image: ImageProxy) {
                            try {
                                val buf = image.planes[0].buffer
                                val bytes = ByteArray(buf.remaining()).also { buf.get(it) }
                                val rot = image.imageInfo.rotationDegrees
                                image.close()
                                shrink(bytes, rot)?.let(onJpeg)
                                bytes.fill(0)
                            } catch (_: Throwable) {
                            } finally {
                                main.execute { runCatching { provider.unbind(capture) } }
                            }
                        }

                        override fun onError(exception: ImageCaptureException) {
                            main.execute { runCatching { provider.unbind(capture) } }
                        }
                    })
                } catch (_: Throwable) {
                }
            }, main)
        } catch (_: Throwable) {
        }
    }

    /** Turns the photo upright and makes it no bigger than 1024 pixels, so the log stays small. */
    private fun shrink(jpeg: ByteArray, rotation: Int): ByteArray? {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size, o)
        var sample = 1
        while (maxOf(o.outWidth, o.outHeight) / (sample * 2) >= 1024) sample *= 2
        val bmp = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null
        val turned = if (rotation != 0) Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, Matrix().apply { postRotate(rotation.toFloat()) }, true) else bmp
        return ByteArrayOutputStream().also { turned.compress(Bitmap.CompressFormat.JPEG, 80, it) }.toByteArray()
    }
}

/**
 * Locks ENotes when the phone is put face down or given a firm shake, if either is switched on.
 * Listens only while ENotes is on screen and unlocked, so it costs no battery the rest of the time.
 */
class MotionLock(private val ctx: Context, private val onLock: () -> Unit) : SensorEventListener {
    private var on = false
    private var faceDown = false
    private var shake = false
    private var faceDownSince = 0L

    fun update(listen: Boolean, faceDown: Boolean, shake: Boolean) {
        this.faceDown = faceDown; this.shake = shake
        val want = listen && (faceDown || shake)
        val sm = ctx.getSystemService(SensorManager::class.java) ?: return
        if (want && !on) {
            val acc = sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) ?: return
            sm.registerListener(this, acc, SensorManager.SENSOR_DELAY_NORMAL)
            on = true; faceDownSince = 0
        } else if (!want && on) {
            sm.unregisterListener(this); on = false
        }
    }

    override fun onSensorChanged(e: SensorEvent) {
        val x = e.values[0]; val y = e.values[1]; val z = e.values[2]
        if (faceDown) {
            val now = SystemClock.elapsedRealtime()
            if (z < -8.5f && abs(x) < 3f && abs(y) < 3f) {
                if (faceDownSince == 0L) faceDownSince = now
                else if (now - faceDownSince > 800) { faceDownSince = 0; onLock() }
            } else faceDownSince = 0
        }
        if (shake && sqrt(x * x + y * y + z * z) / SensorManager.GRAVITY_EARTH > 2.7f) onLock()
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
}
