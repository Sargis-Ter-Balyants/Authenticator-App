package com.example.authvault.transfer

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.view.CameraController
import androidx.camera.view.LifecycleCameraController
import androidx.camera.view.PreviewView
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.LuminanceSource
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import com.google.zxing.qrcode.QRCodeWriter
import java.security.MessageDigest
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

private fun decode(source: LuminanceSource): String? {
    for (image in listOf(source, source.invert())) {
        try {
            return QRCodeReader().decode(BinaryBitmap(HybridBinarizer(image))).text
        } catch (_: com.google.zxing.ReaderException) {
            continue
        }
    }
    return null
}

internal fun decodeImage(bytes: ByteArray): String {
    require(bytes.size <= MAX_INPUT)
    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
    require(options.outWidth in 1..16_384 && options.outHeight in 1..16_384)
    var sample = 1
    while (maxOf(options.outWidth, options.outHeight) / sample > 2048) sample *= 2
    options.inJustDecodeBounds = false
    options.inSampleSize = sample
    val bitmap = requireNotNull(BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options))
    try {
        val pixels = IntArray(bitmap.width * bitmap.height)
        return try {
            bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
            requireNotNull(decode(RGBLuminanceSource(bitmap.width, bitmap.height, pixels)))
        } finally {
            pixels.fill(0)
        }
    } finally {
        bitmap.recycle()
    }
}

internal fun exportImage(text: String): Bitmap {
    val matrix = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 640, 640)
    val pixels =
        IntArray(matrix.width * matrix.height) {
            if (matrix[it % matrix.width, it / matrix.width]) android.graphics.Color.BLACK else android.graphics.Color.WHITE
        }
    return try {
        Bitmap.createBitmap(pixels, matrix.width, matrix.height, Bitmap.Config.ARGB_8888)
    } finally {
        pixels.fill(0)
    }
}

private fun frameText(frame: ImageProxy): String? {
    val plane = frame.planes.firstOrNull() ?: return null
    val w = frame.width
    val h = frame.height
    require(w > 0 && h > 0 && w.toLong() * h <= 4_194_304)
    val pixels = ByteArray(w * h)
    val buffer = plane.buffer.duplicate()
    val start = buffer.position()
    return try {
        for (y in 0 until h) {
            val row = start + y * plane.rowStride
            if (plane.pixelStride == 1) {
                buffer.position(row)
                buffer.get(pixels, y * w, w)
            } else {
                for (x in 0 until w) pixels[y * w + x] = buffer.get(row + x * plane.pixelStride)
            }
        }
        decode(PlanarYUVLuminanceSource(pixels, w, h, 0, 0, w, h, false))
    } finally {
        pixels.fill(0)
    }
}

@Composable internal fun CameraScanner(activity: FragmentActivity, onScan: (String) -> Unit, onManual: () -> Unit) {
    var allowed by remember { mutableStateOf(ContextCompat.checkSelfPermission(activity, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) }
    var denied by remember { mutableStateOf(false) }
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event ==
                androidx.lifecycle.Lifecycle.Event.ON_RESUME
            ) {
                allowed =
                    ContextCompat.checkSelfPermission(activity, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
            }
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        allowed = it
        denied = !it
    }
    if (!allowed) {
        Text(stringResource(R.string.camera_permission))
        if (denied && !activity.shouldShowRequestPermissionRationale(Manifest.permission.CAMERA)) {
            TextButton({
                activity.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", activity.packageName, null)))
            }) { Text(stringResource(R.string.open_settings)) }
        } else {
            Button({ ask.launch(Manifest.permission.CAMERA) }) { Text(stringResource(R.string.enable_camera)) }
        }
        TextButton(onManual) { Text(stringResource(R.string.manual_fallback)) }
        return
    }
    val controller = remember(activity) { LifecycleCameraController(activity) }
    val callback by rememberUpdatedState(onScan)
    var torch by remember { mutableStateOf(false) }
    var hasFlash by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    DisposableEffect(controller, owner) {
        val active = AtomicBoolean(true)
        val executor = Executors.newSingleThreadExecutor()
        val main = ContextCompat.getMainExecutor(activity)
        var previous: ByteArray? = null
        try {
            controller.setEnabledUseCases(CameraController.IMAGE_ANALYSIS)
            controller.setImageAnalysisBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
            controller.setImageAnalysisAnalyzer(executor) { frame ->
                try {
                    val raw = frameText(frame)
                    if (raw != null && raw.length <= 16_384) {
                        val hash = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray())
                        if (previous?.contentEquals(hash) != true) {
                            previous = hash
                            main.execute { if (active.get()) callback(raw) }
                        }
                    }
                } catch (_: RuntimeException) {
                    // A closed or unsupported camera frame is discarded.
                } finally {
                    frame.close()
                }
            }
            controller.bindToLifecycle(owner)
            controller.initializationFuture.addListener({
                try {
                    controller.initializationFuture.get()
                    if (active.get()) hasFlash = controller.cameraInfo?.hasFlashUnit() == true
                } catch (
                    _: Exception
                ) {
                    if (active.get()) {
                        failed =
                            true
                    }
                }
            }, main)
        } catch (_: RuntimeException) {
            failed = true
        }
        onDispose {
            active.set(false)
            controller.clearImageAnalysisAnalyzer()
            controller.unbind()
            executor.shutdown()
        }
    }
    if (failed) {
        Text(stringResource(R.string.camera_unavailable))
    } else {
        Box(Modifier.fillMaxWidth().height(300.dp), contentAlignment = Alignment.Center) {
            AndroidView({ ctx ->
                PreviewView(ctx).apply {
                    implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                    this.controller = controller
                }
            }, Modifier.fillMaxSize())
            Box(Modifier.size(200.dp).border(2.dp, Color.White, RoundedCornerShape(14.dp)))
        }
        Text(stringResource(R.string.frame_hint))
        TextButton({
            if (controller.cameraInfo?.hasFlashUnit() == true) {
                val next = !torch
                val result = controller.enableTorch(next)
                result.addListener({
                    try {
                        result.get()
                        torch = next
                    } catch (_: Exception) {
                        torch = false
                    }
                }, ContextCompat.getMainExecutor(activity))
            }
        }, enabled = hasFlash) {
            Text(stringResource(if (torch) R.string.flash_off else R.string.flash_on))
        }
    }
    TextButton(onManual) { Text(stringResource(R.string.manual_fallback)) }
}
