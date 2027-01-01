package com.example.healthcoach.ui

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FlashOff
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.healthcoach.R
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import java.util.concurrent.atomic.AtomicBoolean

// The scanner always shows a dark camera surface, so its controls use fixed high-contrast colors
// independent of the light/dark app theme (white on black, readable in every theme).
private val ScanAccent = Color(0xFF6FD6B2)
private val ScanWarn = Color(0xFFE57A7A)

/** Camera preview (CameraX) + ML Kit barcode scanning. Calls [onCode] once with the first EAN/UPC value. */
@Suppress("UnsafeOptInUsageError")
@Composable
fun BarcodeScannerScreen(onCode: (String) -> Unit, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val haptic = LocalHapticFeedback.current
    val activity = remember(ctx) { ctx.findActivity() }
    var granted by remember { mutableStateOf(ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) }
    var denied by remember { mutableStateOf(false) }
    val perm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        granted = ok
        if (!ok) denied = true
    }
    LaunchedEffect(Unit) { if (!granted) perm.launch(Manifest.permission.CAMERA) }
    val done = remember { AtomicBoolean(false) }
    val disposed = remember { AtomicBoolean(false) }
    val providerFuture = remember(ctx) { runCatching { ProcessCameraProvider.getInstance(ctx) }.getOrNull() }
    val scanner = remember {
        BarcodeScanning.getClient(
            BarcodeScannerOptions.Builder()
                .setBarcodeFormats(Barcode.FORMAT_EAN_13, Barcode.FORMAT_EAN_8, Barcode.FORMAT_UPC_A, Barcode.FORMAT_UPC_E)
                .build()
        )
    }
    var camera by remember { mutableStateOf<Camera?>(null) }
    var hasTorch by remember { mutableStateOf(false) }
    var torchOn by remember { mutableStateOf(false) }
    var maxZoom by remember { mutableFloatStateOf(1f) }
    var zoomRatio by remember { mutableFloatStateOf(1f) }
    var cameraError by remember { mutableStateOf(providerFuture == null) }
    fun hit(code: String) {
        if (done.compareAndSet(false, true)) {
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            onCode(code)
        }
    }
    DisposableEffect(Unit) {
        onDispose {
            disposed.set(true)
            runCatching { scanner.close() }
            providerFuture?.let { future ->
                runCatching {
                    future.addListener(
                        { runCatching { future.get().unbindAll() } },
                        ContextCompat.getMainExecutor(ctx)
                    )
                }
            }
        }
    }
    // Apply pinch zoom and torch changes to the bound camera.
    LaunchedEffect(zoomRatio) { runCatching { camera?.cameraControl?.setZoomRatio(zoomRatio) } }
    LaunchedEffect(torchOn) { runCatching { camera?.cameraControl?.enableTorch(torchOn && hasTorch) } }
    val canAskAgain = activity == null || ActivityCompat.shouldShowRequestPermissionRationale(activity, Manifest.permission.CAMERA)
    // Manual entry fallback: camera missing/denied or a damaged barcode label.
    var manual by rememberSaveable { mutableStateOf("") }
    var manualError by remember { mutableStateOf(false) }
    fun submitManual() {
        val code = manual.filter { it.isDigit() }
        if (code.length in 8..14) {
            manualError = false
            hit(code)
        } else manualError = true
    }

    Box(
        Modifier.fillMaxSize().background(Color.Black)
            .pointerInput(camera, maxZoom) {
                detectTransformGestures { _, _, zoom, _ ->
                    if (camera != null && maxZoom > 1f) zoomRatio = (zoomRatio * zoom).coerceIn(1f, maxZoom)
                }
            }
    ) {
        if (granted && !cameraError) {
            AndroidView(modifier = Modifier.fillMaxSize(), factory = { c ->
                val view = PreviewView(c)
                val future = providerFuture
                if (future != null) {
                    future.addListener({
                        if (disposed.get()) return@addListener
                        val provider = runCatching { future.get() }.getOrNull()
                        if (provider == null) { cameraError = true; return@addListener }
                        if (disposed.get()) return@addListener
                        val preview = Preview.Builder().build().also { it.setSurfaceProvider(view.surfaceProvider) }
                        val analysis = ImageAnalysis.Builder()
                            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build()
                        analysis.setAnalyzer(ContextCompat.getMainExecutor(c)) { proxy ->
                            val img = proxy.image
                            if (img == null || done.get()) { proxy.close(); return@setAnalyzer }
                            scanner.process(InputImage.fromMediaImage(img, proxy.imageInfo.rotationDegrees))
                                .addOnSuccessListener { codes ->
                                    val v = codes.firstNotNullOfOrNull { it.rawValue }
                                    if (v != null) hit(v)
                                }
                                .addOnCompleteListener { proxy.close() }
                        }
                        val bound = runCatching {
                            provider.unbindAll()
                            provider.bindToLifecycle(owner, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis)
                        }.getOrNull()
                        if (bound != null) {
                            camera = bound
                            hasTorch = runCatching { bound.cameraInfo.hasFlashUnit() }.getOrDefault(false)
                            maxZoom = runCatching { bound.cameraInfo.zoomState.value?.maxZoomRatio ?: 1f }.getOrDefault(1f).coerceAtLeast(1f)
                        } else cameraError = true
                    }, ContextCompat.getMainExecutor(c))
                }
                view
            })
            Box(Modifier.align(Alignment.Center).size(width = 290.dp, height = 170.dp).border(2.dp, ScanAccent, RoundedCornerShape(18.dp)))
            Text(
                stringResource(R.string.scan_point), color = Color.White,
                modifier = Modifier.align(Alignment.Center).offset(y = 120.dp)
            )
            if (hasTorch) {
                IconButton(
                    onClick = { torchOn = !torchOn },
                    modifier = Modifier.align(Alignment.TopStart).statusBarsPadding().padding(12.dp)
                        .background(Color.Black.copy(alpha = 0.5f), CircleShape)
                ) {
                    Icon(
                        if (torchOn) Icons.Filled.FlashOn else Icons.Filled.FlashOff,
                        stringResource(if (torchOn) R.string.r2ui_scan_torch_off else R.string.r2ui_scan_torch_on),
                        tint = Color.White
                    )
                }
            }
            // Zoom buttons in addition to pinch: reliable with gloves and large fingers, 48 dp touch targets.
            if (maxZoom > 1.01f) {
                Column(
                    Modifier.align(Alignment.CenterEnd).padding(end = 6.dp)
                        .background(Color.Black.copy(alpha = 0.45f), RoundedCornerShape(28.dp)).padding(2.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    IconButton(onClick = { zoomRatio = (zoomRatio + 0.5f).coerceAtMost(maxZoom) }) {
                        Icon(Icons.Filled.Add, stringResource(R.string.r2ui_zoom_in), tint = Color.White)
                    }
                    IconButton(onClick = { zoomRatio = (zoomRatio - 0.5f).coerceAtLeast(1f) }) {
                        Icon(Icons.Filled.Remove, stringResource(R.string.r2ui_zoom_out), tint = Color.White)
                    }
                }
            }
        } else {
            Column(
                Modifier.align(Alignment.Center).padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    stringResource(if (cameraError) R.string.r2ui_scan_camera_unavailable else R.string.scan_permission_needed),
                    color = Color.White, textAlign = TextAlign.Center
                )
                if (denied) {
                    if (canAskAgain) {
                        Button(onClick = { perm.launch(Manifest.permission.CAMERA) }) {
                            Text(stringResource(R.string.scan_grant))
                        }
                    } else {
                        Button(onClick = { openAppSettings(ctx) }) {
                            Text(stringResource(R.string.scan_open_settings))
                        }
                    }
                }
            }
        }
        IconButton(
            onClick = onClose,
            modifier = Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(12.dp)
        ) { Icon(Icons.Filled.Close, stringResource(R.string.scan_close), tint = Color.White) }
        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                .background(Color.Black.copy(alpha = 0.72f)).imePadding().navigationBarsPadding().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(stringResource(R.string.scan_manual_hint), color = Color.White, fontSize = 12.sp)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = manual, onValueChange = { v -> manual = v.filter { it.isDigit() }.take(14); manualError = false },
                    modifier = Modifier.weight(1f), singleLine = true,
                    isError = manualError, label = { Text(stringResource(R.string.scan_manual_entry)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = Color.White, unfocusedTextColor = Color.White,
                        focusedLabelColor = ScanAccent, unfocusedLabelColor = Color.White.copy(alpha = 0.7f),
                        focusedBorderColor = ScanAccent, unfocusedBorderColor = Color.White.copy(alpha = 0.4f),
                        cursorColor = ScanAccent,
                        errorBorderColor = ScanWarn, errorLabelColor = ScanWarn, errorTextColor = Color.White, errorCursorColor = ScanWarn
                    )
                )
                TextButton(onClick = { submitManual() }, enabled = manual.length >= 8) {
                    Text(stringResource(R.string.scan_manual_confirm), color = ScanAccent)
                }
            }
            if (manualError) Text(stringResource(R.string.scan_invalid_code), color = ScanWarn, fontSize = 12.sp)
            Text(stringResource(R.string.r2ui_scan_not_found), color = Color.White.copy(alpha = 0.75f), fontSize = 11.sp)
        }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
