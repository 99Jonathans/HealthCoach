package com.example.healthcoach.ui

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.healthcoach.R
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.text.style.TextAlign
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import java.util.concurrent.atomic.AtomicBoolean

/** Camera preview (CameraX) + ML Kit barcode scanning. Calls [onCode] once with the first EAN/UPC value. */
@Suppress("UnsafeOptInUsageError")
@Composable
fun BarcodeScannerScreen(onCode: (String) -> Unit, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val owner = LocalLifecycleOwner.current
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
    val canAskAgain = activity == null || ActivityCompat.shouldShowRequestPermissionRationale(activity, Manifest.permission.CAMERA)
    // Manual entry fallback: camera missing/denied or a damaged barcode label.
    var manual by remember { mutableStateOf("") }
    var manualError by remember { mutableStateOf(false) }
    fun submitManual() {
        val code = manual.filter { it.isDigit() }
        if (code.length in 8..14) {
            manualError = false
            if (done.compareAndSet(false, true)) onCode(code)
        } else manualError = true
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        if (granted) {
            AndroidView(modifier = Modifier.fillMaxSize(), factory = { c ->
                val view = PreviewView(c)
                val future = providerFuture
                if (future != null) {
                    future.addListener({
                        if (disposed.get()) return@addListener
                        val provider = runCatching { future.get() }.getOrNull() ?: return@addListener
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
                                    if (v != null && done.compareAndSet(false, true)) onCode(v)
                                }
                                .addOnCompleteListener { proxy.close() }
                        }
                        runCatching {
                            provider.unbindAll()
                            provider.bindToLifecycle(owner, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis)
                        }
                    }, ContextCompat.getMainExecutor(c))
                }
                view
            })
            Box(Modifier.align(Alignment.Center).size(width = 290.dp, height = 170.dp).border(2.dp, Green, RoundedCornerShape(18.dp)))
            Text(
                stringResource(R.string.scan_point), color = Color.White,
                modifier = Modifier.align(Alignment.Center).offset(y = 120.dp)
            )
        } else {
            Column(
                Modifier.align(Alignment.Center).padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    stringResource(R.string.scan_permission_needed), color = Color.White,
                    textAlign = TextAlign.Center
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
        IconButton(onClick = onClose, Modifier.align(Alignment.TopEnd).padding(12.dp)) {
            Icon(Icons.Filled.Close, stringResource(R.string.scan_close), tint = Color.White)
        }
        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                .background(Color.Black.copy(alpha = 0.72f)).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(stringResource(R.string.scan_manual_hint), color = Color.White, fontSize = 12.sp)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = manual, onValueChange = { v -> manual = v.filter { it.isDigit() }.take(14); manualError = false },
                    modifier = Modifier.weight(1f), singleLine = true,
                    isError = manualError, label = { Text(stringResource(R.string.scan_manual_entry)) },
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                        keyboardType = androidx.compose.ui.text.input.KeyboardType.Number
                    )
                )
                TextButton(onClick = { submitManual() }, enabled = manual.length >= 8) {
                    Text(stringResource(R.string.scan_manual_confirm), color = Green)
                }
            }
            if (manualError) Text(stringResource(R.string.scan_invalid_code), color = Warn, fontSize = 12.sp)
        }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
