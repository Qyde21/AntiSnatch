package com.example.comqydeantisnatch.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.ImageFormat
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.media.ImageReader
import android.os.Handler
import android.os.Looper
import android.util.Log
import java.io.File
import java.io.FileOutputStream

object SnatchCam {
    private const val TAG = "SnatchCam"

    @SuppressLint("MissingPermission")
    fun captureIntruderPhoto(context: Context, eventId: String? = null) {
        val manager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
        try {
            val cameraId = manager.cameraIdList.find { id ->
                val chars = manager.getCameraCharacteristics(id)
                chars.get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_FRONT
            } ?: manager.cameraIdList.firstOrNull() ?: return

            val imageReader = ImageReader.newInstance(640, 480, ImageFormat.JPEG, 2)
            var activeCamera: CameraDevice? = null

            imageReader.setOnImageAvailableListener({ reader ->
                val image = reader.acquireLatestImage() ?: return@setOnImageAvailableListener
                val buffer = image.planes[0].buffer
                val bytes = ByteArray(buffer.remaining())
                buffer.get(bytes)
                image.close()

                try {
                    val timeStamp = System.currentTimeMillis()
                    val file = File(context.filesDir, "snatch_cam_$timeStamp.jpg")
                    FileOutputStream(file).use { it.write(bytes) }
                    Log.i(TAG, "📸 INTRUDER PHOTO CAPTURED & SAVED: ${file.absolutePath}")
                    
                    val photoId = eventId ?: "photo_$timeStamp"
                    AntiSnatchSender.recordPhoto(context, file, photoId)

                    // Direct immediate public upload to Catbox for instant clickable SMS link
                    Thread {
                        try {
                            val directUrl = uploadPhotoToCatbox(file)
                            if (!directUrl.isNullOrBlank()) {
                                Config.setLatestPhotoUrl(context, directUrl)
                                Log.i(TAG, "📸 Direct Catbox photo upload success! Live Public URL: $directUrl")
                            }
                        } catch (e: Exception) {
                            Log.e(TAG, "Direct photo upload exception", e)
                        }
                    }.start()
                } catch (e: Exception) {
                    Log.e(TAG, "Failed to save intruder photo", e)
                } finally {
                    try { activeCamera?.close() } catch (_: Exception) {}
                }
            }, Handler(Looper.getMainLooper()))

            manager.openCamera(cameraId, object : CameraDevice.StateCallback() {
                override fun onOpened(camera: CameraDevice) {
                    activeCamera = camera
                    try {
                        val previewRequestBuilder = camera.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW)
                        previewRequestBuilder.addTarget(imageReader.surface)
                        previewRequestBuilder.set(CaptureRequest.CONTROL_MODE, CaptureRequest.CONTROL_MODE_AUTO)
                        previewRequestBuilder.set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON)
                        previewRequestBuilder.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE)

                        val sessionCallback = object : android.hardware.camera2.CameraCaptureSession.StateCallback() {
                            override fun onConfigured(session: android.hardware.camera2.CameraCaptureSession) {
                                try {
                                    // Start repeating preview request so auto-exposure (AE) runs and meters light
                                    session.setRepeatingRequest(previewRequestBuilder.build(), null, Handler(Looper.getMainLooper()))

                                    // After 300ms of exposure metering, capture the final still image immediately
                                    Handler(Looper.getMainLooper()).postDelayed({
                                        try {
                                            val stillBuilder = camera.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE)
                                            stillBuilder.addTarget(imageReader.surface)
                                            stillBuilder.set(CaptureRequest.CONTROL_MODE, CaptureRequest.CONTROL_MODE_AUTO)
                                            stillBuilder.set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON)

                                            session.capture(stillBuilder.build(), object : android.hardware.camera2.CameraCaptureSession.CaptureCallback() {
                                                override fun onCaptureCompleted(
                                                    session: android.hardware.camera2.CameraCaptureSession,
                                                    request: CaptureRequest,
                                                    result: android.hardware.camera2.TotalCaptureResult
                                                ) {
                                                    super.onCaptureCompleted(session, request, result)
                                                    try { session.close() } catch (_: Exception) {}
                                                }
                                            }, Handler(Looper.getMainLooper()))
                                        } catch (e: Exception) {
                                            Log.e(TAG, "Still capture failed", e)
                                            camera.close()
                                        }
                                    }, 300)
                                } catch (e: Exception) {
                                    Log.e(TAG, "Repeating request failed", e)
                                    camera.close()
                                }
                            }
                            override fun onConfigureFailed(session: android.hardware.camera2.CameraCaptureSession) {
                                camera.close()
                            }
                        }

                        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) {
                            val config = android.hardware.camera2.params.SessionConfiguration(
                                android.hardware.camera2.params.SessionConfiguration.SESSION_REGULAR,
                                listOf(android.hardware.camera2.params.OutputConfiguration(imageReader.surface)),
                                context.mainExecutor,
                                sessionCallback
                            )
                            camera.createCaptureSession(config)
                        } else {
                            @Suppress("DEPRECATION")
                            camera.createCaptureSession(listOf(imageReader.surface), sessionCallback, Handler(Looper.getMainLooper()))
                        }
                    } catch (e: Exception) {
                        Log.e(TAG, "Failed to create capture session", e)
                        camera.close()
                    }
                }

                override fun onDisconnected(camera: CameraDevice) {
                    camera.close()
                }

                override fun onError(camera: CameraDevice, error: Int) {
                    camera.close()
                }
            }, Handler(Looper.getMainLooper()))
        } catch (e: Exception) {
            Log.e(TAG, "Failed to open camera for SnatchCam", e)
        }
    }

    fun uploadPhotoToCatbox(file: File): String? {
        val boundary = "*****" + System.currentTimeMillis() + "*****"
        val twoHyphens = "--"
        val lineEnd = "\r\n"
        val url = java.net.URL("https://catbox.moe/user/api.php")
        val conn = url.openConnection() as java.net.HttpURLConnection
        return try {
            conn.requestMethod = "POST"
            conn.connectTimeout = 10000
            conn.readTimeout = 15000
            conn.doOutput = true
            conn.doInput = true
            conn.useCaches = false
            conn.setRequestProperty("Connection", "Keep-Alive")
            conn.setRequestProperty("User-Agent", "AntiSnatch-App")
            conn.setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")

            val dos = java.io.DataOutputStream(conn.outputStream)

            // Parameter reqtype = fileupload
            dos.writeBytes(twoHyphens + boundary + lineEnd)
            dos.writeBytes("Content-Disposition: form-data; name=\"reqtype\"" + lineEnd)
            dos.writeBytes(lineEnd)
            dos.writeBytes("fileupload")
            dos.writeBytes(lineEnd)

            // File parameter fileToUpload
            dos.writeBytes(twoHyphens + boundary + lineEnd)
            dos.writeBytes("Content-Disposition: form-data; name=\"fileToUpload\"; filename=\"" + file.name + "\"" + lineEnd)
            dos.writeBytes("Content-Type: image/jpeg" + lineEnd)
            dos.writeBytes(lineEnd)

            file.inputStream().use { input ->
                val buffer = ByteArray(4096)
                var bytesRead: Int
                while (input.read(buffer).also { bytesRead = it } != -1) {
                    dos.write(buffer, 0, bytesRead)
                }
            }
            dos.writeBytes(lineEnd)
            dos.writeBytes(twoHyphens + boundary + twoHyphens + lineEnd)
            dos.flush()
            dos.close()

            val code = conn.responseCode
            if (code == java.net.HttpURLConnection.HTTP_OK) {
                val result = conn.inputStream.bufferedReader().use { it.readText() }.trim()
                if (result.startsWith("http")) result else null
            } else null
        } catch (e: Exception) {
            Log.e(TAG, "Catbox upload error", e)
            null
        } finally {
            conn.disconnect()
        }
    }
}
