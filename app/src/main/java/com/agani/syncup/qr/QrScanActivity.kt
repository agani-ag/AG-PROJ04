package com.agani.syncup.qr

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.HapticFeedbackConstants
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.FlashlightOff
import androidx.compose.material.icons.rounded.FlashlightOn
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.LuminanceSource
import com.google.zxing.MultiFormatReader
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * SyncUp's own QR scanner (user, 3 Dec 2026: "use a native scanner from the SyncUp app", not Google's): the camera
 * in SyncUp with a viewfinder, the torch, and "From a photo". ZXing reads the code on the phone; nothing leaves it.
 * [Qr.scan] opens it and gets the text back.
 */
class QrScanActivity : ComponentActivity() {
    private val done = AtomicBoolean(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { ScanScreen(onCode = ::found, onClose = { finish() }) }
    }

    /** A code was read: give it back once, with a little buzz. */
    private fun found(text: String) {
        if (!done.compareAndSet(false, true)) return
        runOnUiThread {
            window.decorView.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
            finish()
            Qr.deliver(text)
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        if (isFinishing && !done.get()) Qr.cancelled()
    }
}

/** Reads a QR code from a luminance picture (a camera frame or a photo), or null. */
internal object QrDecoder {
    private val reader = MultiFormatReader().apply {
        setHints(mapOf(DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE), DecodeHintType.TRY_HARDER to true))
    }

    @Synchronized
    fun decode(source: LuminanceSource): String? {
        // As it is, then light-on-dark (some QR codes are printed inverted).
        for (s in listOf(source, source.invert())) {
            val text = runCatching { reader.decodeWithState(BinaryBitmap(HybridBinarizer(s))).text }.getOrNull()
            reader.reset()
            if (!text.isNullOrEmpty()) return text
        }
        return null
    }

    fun decode(frame: ImageProxy): String? {
        val y = frame.planes[0]
        val buf = y.buffer
        val bytes = ByteArray(buf.remaining()).also { buf.get(it) }
        val stride = y.rowStride
        val height = frame.height
        if (bytes.size < stride * (height - 1) + frame.width) return null
        return decode(PlanarYUVLuminanceSource(bytes, stride, height, 0, 0, frame.width, height, false))
    }

    fun decode(bitmap: Bitmap): String? {
        val pixels = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        return decode(RGBLuminanceSource(bitmap.width, bitmap.height, pixels))
    }
}

@Composable
private fun ScanScreen(onCode: (String) -> Unit, onClose: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    var allowed by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    var asked by remember { mutableStateOf(false) }
    var torch by remember { mutableStateOf(false) }
    var camera by remember { mutableStateOf<Camera?>(null) }
    var photoMiss by remember { mutableStateOf(false) }
    val askCamera = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        allowed = ok
        asked = true
    }
    androidx.compose.runtime.LaunchedEffect(Unit) { if (!allowed) askCamera.launch(Manifest.permission.CAMERA) }
    val pickPhoto = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri: Uri? ->
        if (uri != null) {
            val text = runCatching { QrDecoder.decode(loadPhoto(context, uri)) }.getOrNull()
            if (text != null) onCode(text) else photoMiss = true
        }
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        if (allowed) {
            CameraFeed(onCode = onCode, onCamera = { camera = it })
            Viewfinder()
        } else if (asked) {
            Column(
                Modifier.fillMaxSize().padding(32.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(Icons.Rounded.QrCodeScanner, null, tint = Color.White, modifier = Modifier.size(56.dp))
                Text("Allow the camera to scan QR codes", color = Color.White, fontSize = 18.sp, textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = 16.dp))
                Text("Or pick a photo of one below.", color = Color.White.copy(alpha = .7f), fontSize = 14.sp, modifier = Modifier.padding(top = 6.dp))
                Button(onClick = {
                    runCatching {
                        context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)))
                    }
                }, modifier = Modifier.padding(top = 20.dp)) { Text("Open settings") }
            }
        }

        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
            Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                RoundButton(Icons.Rounded.Close, "Close", onClose)
                Text("Scan a QR code", color = Color.White, fontSize = 18.sp, modifier = Modifier.weight(1f).padding(start = 8.dp))
            }
            Box(Modifier.weight(1f))
            Text(
                if (photoMiss) "No QR code found in that photo." else "Point the camera at a QR code",
                color = Color.White, fontSize = 15.sp, textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(bottom = 18.dp),
            )
            Row(Modifier.fillMaxWidth().padding(bottom = 28.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    RoundButton(Icons.Rounded.Image, "From a photo") {
                        photoMiss = false
                        pickPhoto.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    }
                    Text("From a photo", color = Color.White, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
                }
                if (camera?.cameraInfo?.hasFlashUnit() == true) Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    RoundButton(if (torch) Icons.Rounded.FlashlightOn else Icons.Rounded.FlashlightOff, if (torch) "Torch off" else "Torch on") {
                        torch = !torch
                        camera?.cameraControl?.enableTorch(torch)
                    }
                    Text(if (torch) "Torch on" else "Torch", color = Color.White, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
                }
            }
        }
    }
}

@Composable
private fun RoundButton(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) {
    Box(
        Modifier.size(52.dp).clip(CircleShape).background(Color.White.copy(alpha = .16f)).clickable(onClickLabel = label, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, label, tint = Color.White) }
}

/** The camera, with every few frames checked for a QR code off the main thread. */
@Composable
private fun CameraFeed(onCode: (String) -> Unit, onCamera: (Camera?) -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val owner = LocalLifecycleOwner.current
    val view = remember { PreviewView(context).apply { scaleType = PreviewView.ScaleType.FILL_CENTER } }
    val worker = remember { Executors.newSingleThreadExecutor() }
    DisposableEffect(owner) {
        var provider: ProcessCameraProvider? = null
        val future = ProcessCameraProvider.getInstance(context)
        future.addListener({
            provider = runCatching { future.get() }.getOrNull() ?: return@addListener
            val preview = Preview.Builder().build().also { it.setSurfaceProvider(view.surfaceProvider) }
            val analysis = ImageAnalysis.Builder()
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .build()
                .also { a ->
                    a.setAnalyzer(worker) { frame ->
                        val text = runCatching { QrDecoder.decode(frame) }.getOrNull()
                        frame.close()
                        if (text != null) onCode(text)
                    }
                }
            runCatching {
                provider?.unbindAll()
                onCamera(provider?.bindToLifecycle(owner, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis))
            }
        }, ContextCompat.getMainExecutor(context))
        onDispose {
            runCatching { provider?.unbindAll() }
            worker.shutdown()
            onCamera(null)
        }
    }
    AndroidView({ view }, Modifier.fillMaxSize())
}

/** The rest of the picture dimmed, a clear rounded square with corner marks in the middle. */
@Composable
private fun Viewfinder() {
    Canvas(Modifier.fillMaxSize().graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }) {
        val side = minOf(size.width, size.height) * .68f
        val topLeft = Offset((size.width - side) / 2, (size.height - side) / 2.3f)
        val r = 28.dp.toPx()
        drawRect(Color.Black.copy(alpha = .55f))
        drawRoundRect(Color.Transparent, topLeft, Size(side, side), CornerRadius(r), blendMode = BlendMode.Clear)
        val stroke = Stroke(width = 5.dp.toPx(), cap = StrokeCap.Round)
        val arm = side * .16f
        val path = androidx.compose.ui.graphics.Path()
        fun corner(x: Float, y: Float, dx: Float, dy: Float) {
            path.moveTo(x, y + dy * arm)
            path.lineTo(x, y + dy * r)
            path.quadraticTo(x, y, x + dx * r, y)
            path.lineTo(x + dx * arm, y)
        }
        val l = topLeft.x
        val t = topLeft.y
        corner(l, t, 1f, 1f)
        corner(l + side, t, -1f, 1f)
        corner(l, t + side, 1f, -1f)
        corner(l + side, t + side, -1f, -1f)
        drawPath(path, Color.White, style = stroke)
    }
}

/** A photo from the picker, at most 1600 px on its longer side (enough for any QR code, light on memory). */
private fun loadPhoto(context: android.content.Context, uri: Uri): Bitmap {
    return if (Build.VERSION.SDK_INT >= 28) {
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { d, info, _ ->
            val side = maxOf(info.size.width, info.size.height)
            if (side > 1600) d.setTargetSize((info.size.width * 1600f / side).toInt(), (info.size.height * 1600f / side).toInt())
            d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }
    } else {
        context.contentResolver.openInputStream(uri).use { android.graphics.BitmapFactory.decodeStream(it) }
            ?: error("Couldn't read the photo")
    }
}
