package com.copy.account.ui.components

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.graphics.Matrix
import android.graphics.RectF
import android.graphics.SurfaceTexture
import android.os.Handler
import android.os.Looper
import android.view.Surface
import android.view.TextureView
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.SurfaceRequest
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.copy.account.R
import androidx.compose.ui.res.stringResource
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun ScanQrOverlay(onScanned: (String) -> Unit, onClose: () -> Unit) {
    val context = LocalContext.current
    val window = (context as? Activity)?.window
    var granted by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    var scanError by remember { mutableStateOf<String?>(null) }
    val requestPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> granted = ok }
    val owner = remember { context as? LifecycleOwner }
    val decodeExecutor = remember { Executors.newSingleThreadExecutor() }
    val mainHandler = remember { Handler(Looper.getMainLooper()) }
    val scanning = remember { AtomicBoolean(true) }
    val cameraUnavailableMsg = stringResource(R.string.scan_camera_unavailable)
    val cameraFailFmt = stringResource(R.string.scan_camera_start_failed)
    val unknownReasonMsg = stringResource(R.string.scan_unknown_reason)

    val previewSurface = remember {
        object {
            var textureView: TextureView? = null
            var pendingRequest: SurfaceRequest? = null
            var activeRequest: SurfaceRequest? = null
            var lastInfo: SurfaceRequest.TransformationInfo? = null
            var cameraProvider: ProcessCameraProvider? = null
            val lock = Any()
        }
    }
    val surfaceExecutor = ContextCompat.getMainExecutor(context)

    fun applyTransform(request: SurfaceRequest, info: SurfaceRequest.TransformationInfo) {
        val tv = previewSurface.textureView ?: return
        val viewW = tv.width
        val viewH = tv.height
        if (viewW == 0 || viewH == 0) return
        val res = request.resolution
        val rotated = info.rotationDegrees % 180 != 0
        val srcW = if (rotated) res.height else res.width
        val srcH = if (rotated) res.width else res.height
        val crop = info.cropRect
        val matrix = Matrix()
        if (srcW > 0 && srcH > 0) {
            val scale = maxOf(viewW.toFloat() / srcW, viewH.toFloat() / srcH)
            matrix.setScale(scale, scale)
            matrix.postTranslate(
                (viewW - srcW * scale) / 2f,
                (viewH - srcH * scale) / 2f
            )
        }
        if (!crop.isEmpty && crop.width() > 0 && crop.height() > 0 &&
            (crop.left != 0 || crop.top != 0 || crop.right != srcW || crop.bottom != srcH)
        ) {
            val full = RectF(0f, 0f, srcW.toFloat(), srcH.toFloat())
            val cropF = RectF(crop)
            val cropMatrix = Matrix()
            cropMatrix.setRectToRect(full, cropF, Matrix.ScaleToFit.FILL)
            matrix.preConcat(cropMatrix)
        }
        tv.post { tv.setTransform(matrix) }
    }

    fun serve(request: SurfaceRequest) {
        val tv = previewSurface.textureView ?: run {
            synchronized(previewSurface.lock) { previewSurface.pendingRequest = request }
            return
        }
        val st = tv.surfaceTexture ?: run {
            synchronized(previewSurface.lock) { previewSurface.pendingRequest = request }
            return
        }
        st.setDefaultBufferSize(request.resolution.width, request.resolution.height)
        val surface = Surface(st)
        previewSurface.activeRequest = request
        previewSurface.lastInfo = null
        request.setTransformationInfoListener(surfaceExecutor) { info ->
            previewSurface.lastInfo = info
            applyTransform(request, info)
        }
        request.provideSurface(surface, surfaceExecutor) { result ->
            if (result.resultCode != SurfaceRequest.Result.RESULT_SURFACE_USED_SUCCESSFULLY) {
                surface.release()
            }
        }
        request.addRequestCancellationListener(surfaceExecutor) {
            surface.release()
        }
    }

    DisposableEffect(Unit) {
        val hadSecure = window?.attributes?.flags?.and(WindowManager.LayoutParams.FLAG_SECURE) != 0
        if (hadSecure) window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        onDispose {
            if (hadSecure) window?.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
            scanError = null
            runCatching { previewSurface.cameraProvider?.unbindAll() }
            previewSurface.cameraProvider = null
            previewSurface.activeRequest = null
            previewSurface.pendingRequest = null
            previewSurface.lastInfo = null
            synchronized(previewSurface.lock) { }
            decodeExecutor.shutdownNow()
        }
    }
    BackHandler { onClose() }

    LaunchedEffect(Unit) {
        if (!granted) requestPermission.launch(Manifest.permission.CAMERA)
    }
    LaunchedEffect(granted, owner) {
        if (!granted || owner == null) return@LaunchedEffect
        val instance = withContext(Dispatchers.IO) {
            runCatching { ProcessCameraProvider.getInstance(context).get() }.getOrNull()
        }
        if (instance == null) {
            scanError = cameraUnavailableMsg
            return@LaunchedEffect
        }
        previewSurface.cameraProvider = instance
        val preview = Preview.Builder().build().also { p ->
            p.surfaceProvider = Preview.SurfaceProvider { request -> serve(request) }
        }
        val analysis = ImageAnalysis.Builder()
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
            .build()
        val frameCounter = AtomicInteger(0)
        val reader = QRCodeReader()
        val decodeHints = mapOf(DecodeHintType.TRY_HARDER to true)
        analysis.setAnalyzer(decodeExecutor) { image ->
            try {
                if (scanning.get()) {
                    val luminance = if (frameCounter.incrementAndGet() % 4 == 0) luminanceOf(image) else null
                    val text = luminance?.let { decodeQr(it, reader, decodeHints) }
                    if (text != null && scanning.compareAndSet(true, false)) {
                        mainHandler.post { onScanned(text) }
                    }
                }
            } finally {
                image.close()
            }
        }
        runCatching {
            instance.unbindAll()
            instance.bindToLifecycle(owner, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis)
        }.onFailure { scanError = cameraFailFmt.format(it.message ?: unknownReasonMsg) }
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        when {
            !granted -> Column(
                Modifier.align(Alignment.Center).padding(horizontal = 32.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(stringResource(R.string.scan_need_permission), color = Color.White)
                Text(
                    stringResource(R.string.scan_permission_rationale),
                    color = Color.White.copy(alpha = 0.7f),
                    modifier = Modifier.padding(top = 8.dp)
                )
                Row(
                    Modifier.padding(top = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    TextActionButton(stringResource(R.string.action_cancel), onClick = onClose, textColor = Color.White)
                    TextActionButton(stringResource(R.string.scan_grant), onClick = { requestPermission.launch(Manifest.permission.CAMERA) }, textColor = Color.White)
                }
            }
            scanError != null -> Column(
                Modifier.align(Alignment.Center).padding(horizontal = 32.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(scanError.orEmpty(), color = Color.White)
                TextActionButton(stringResource(R.string.action_close), onClick = onClose, modifier = Modifier.padding(top = 16.dp), textColor = Color.White)
            }
            else -> {
                AndroidView(
                    factory = { ctx ->
                        TextureView(ctx).apply {
                            previewSurface.textureView = this
                            surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                                override fun onSurfaceTextureAvailable(st: SurfaceTexture, width: Int, height: Int) {
                                    st.setDefaultBufferSize(width, height)
                                    previewSurface.pendingRequest?.let { pending ->
                                        previewSurface.pendingRequest = null
                                        serve(pending)
                                    }
                                }

                                override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, width: Int, height: Int) {
                                    val req = previewSurface.activeRequest
                                    val info = previewSurface.lastInfo
                                    if (req != null && info != null) applyTransform(req, info)
                                }

                                override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                                    if (previewSurface.textureView?.surfaceTexture === st) {
                                        previewSurface.activeRequest = null
                                        previewSurface.lastInfo = null
                                    }
                                    return true
                                }

                                override fun onSurfaceTextureUpdated(st: SurfaceTexture) = Unit
                            }
                        }
                    },
                    modifier = Modifier.fillMaxSize()
                )
                Box(
                    Modifier
                        .align(Alignment.Center)
                        .size(250.dp)
                        .border(2.dp, Color.White.copy(alpha = 0.85f))
                )
                Text(
                    stringResource(R.string.scan_align_hint),
                    color = Color.White,
                    modifier = Modifier.align(Alignment.TopCenter).padding(top = 60.dp)
                )
                TextActionButton(
                    stringResource(R.string.action_close),
                    onClick = onClose,
                    modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 40.dp),
                    textColor = Color.White
                )
            }
        }
    }
}

private class Luminance(val data: ByteArray, val width: Int, val height: Int)

private fun luminanceOf(image: ImageProxy): Luminance {
    val y = image.planes[0]
    val buffer = y.buffer
    val rowStride = y.rowStride
    val pixelStride = y.pixelStride
    val width = image.width
    val height = image.height
    buffer.rewind()
    val gray = ByteArray(width * height)
    if (rowStride == width && pixelStride == 1) {
        if (buffer.remaining() >= width * height) {
            buffer.get(gray)
        }
    } else {
        val row = ByteArray(rowStride)
        var offset = 0
        for (r in 0 until height) {
            buffer.position(r * rowStride)
            buffer.get(row, 0, rowStride)
            if (pixelStride == 1) {
                System.arraycopy(row, 0, gray, offset, width)
            } else {
                for (c in 0 until width) gray[offset + c] = row[c * pixelStride]
            }
            offset += width
        }
    }
    return when (image.imageInfo.rotationDegrees % 360) {
        90 -> rotatedTo(gray, width, height, height, width) { x, y -> x * height + (height - 1 - y) }
        180 -> rotatedTo(gray, width, height, width, height) { x, y -> (height - 1 - y) * width + (width - 1 - x) }
        270 -> rotatedTo(gray, width, height, height, width) { x, y -> (width - 1 - x) * height + y }
        else -> Luminance(gray, width, height)
    }
}

private fun rotatedTo(src: ByteArray, w: Int, h: Int, outW: Int, outH: Int, index: (x: Int, y: Int) -> Int): Luminance {
    val out = ByteArray(src.size)
    for (y in 0 until h) {
        for (x in 0 until w) out[index(x, y)] = src[y * w + x]
    }
    return Luminance(out, outW, outH)
}

private fun decodeQr(lum: Luminance, reader: QRCodeReader, hints: Map<DecodeHintType, *>): String? {
    val source = PlanarYUVLuminanceSource(lum.data, lum.width, lum.height, 0, 0, lum.width, lum.height, false)
    val bitmap = BinaryBitmap(HybridBinarizer(source))
    return try {
        reader.decode(bitmap, hints).text
    } catch (_: Exception) {
        null
    } finally {
        reader.reset()
    }
}
