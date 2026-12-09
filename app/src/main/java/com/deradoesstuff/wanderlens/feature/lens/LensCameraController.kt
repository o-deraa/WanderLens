package com.deradoesstuff.wanderlens.feature.lens

import android.content.Context
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

/**
 * Thin wrapper over CameraX (P6.1).
 *
 * Responsibilities kept to three things: bind the preview to a lifecycle, expose what the
 * device actually supports (front camera, flash), and capture one JPEG. Everything else —
 * permission, state, processing — belongs to the ViewModel and the screen.
 *
 * The camera is always unbound when the Lens surface leaves composition, so a backgrounded
 * or navigated-away tab never holds the hardware.
 */
class LensCameraController(private val context: Context) {

    private var provider: ProcessCameraProvider? = null
    private var imageCapture: ImageCapture? = null
    private var preview: Preview? = null

    /** True when the device has a front-facing camera to switch to. */
    var hasFrontCamera: Boolean = false
        private set

    /** True when the bound camera supports flash. */
    var hasFlash: Boolean = false
        private set

    /** Bind (or rebind) the preview to [owner] for the given [lensFacing]. */
    suspend fun bind(
        owner: LifecycleOwner,
        previewView: PreviewView,
        lensFacing: Int,
    ): Result<Unit> = try {
        val processCameraProvider = provider ?: suspendCancellableCoroutine { cont ->
            val future = ProcessCameraProvider.getInstance(context)
            future.addListener(
                { cont.resume(future.get()) },
                ContextCompat.getMainExecutor(context),
            )
        }.also { provider = it }

        hasFrontCamera = processCameraProvider.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA)
        val selector = CameraSelector.Builder().requireLensFacing(lensFacing).build()

        val newPreview = Preview.Builder().build().also {
            it.setSurfaceProvider(previewView.surfaceProvider)
        }
        val newCapture = ImageCapture.Builder()
            // Minimise shutter lag: the user is photographing something in front of them.
            .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
            .build()

        // Unbind first: rebinding without it throws when switching cameras.
        processCameraProvider.unbindAll()
        val camera = processCameraProvider.bindToLifecycle(owner, selector, newPreview, newCapture)

        preview = newPreview
        imageCapture = newCapture
        hasFlash = camera.cameraInfo.hasFlashUnit()
        Result.success(Unit)
    } catch (e: CancellationException) {
        // Leaving the screen is not a camera fault. `runCatching` swallowed this and reported
        // Compose's "scope left the composition" as a hardware error, which then disabled the
        // whole camera stage for the rest of the session.
        throw e
    } catch (e: Exception) {
        Result.failure(e)
    }

    /** Capture one JPEG into [target]. Returns the file, or a failure with a reason. */
    suspend fun capture(target: File): Result<File> = suspendCancellableCoroutine { cont ->
        val capture = imageCapture
        if (capture == null) {
            cont.resume(Result.failure(IllegalStateException("The camera is not ready.")))
            return@suspendCancellableCoroutine
        }
        val options = ImageCapture.OutputFileOptions.Builder(target).build()
        capture.takePicture(
            options,
            ContextCompat.getMainExecutor(context),
            object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(output: ImageCapture.OutputFileResults) {
                    cont.resume(Result.success(target))
                }

                override fun onError(exception: ImageCaptureException) {
                    // The message is mapped to a user-facing string by the screen.
                    cont.resume(Result.failure(exception))
                }
            },
        )
    }

    /** Set flash mode when the hardware supports it. */
    fun setFlashEnabled(enabled: Boolean) {
        val capture = imageCapture ?: return
        if (!hasFlash) return
        capture.flashMode = if (enabled) ImageCapture.FLASH_MODE_ON else ImageCapture.FLASH_MODE_OFF
    }

    /** Toggle between the two lens facings. */
    fun nextLensFacing(current: Int): Int =
        if (current == CameraSelector.LENS_FACING_FRONT) CameraSelector.LENS_FACING_BACK
        else CameraSelector.LENS_FACING_FRONT

    /** Release the camera. Called when Lens leaves the foreground. */
    fun release() {
        provider?.unbindAll()
        preview = null
        imageCapture = null
    }
}
