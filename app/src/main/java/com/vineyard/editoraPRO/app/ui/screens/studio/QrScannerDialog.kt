package com.vineyard.editoraPRO.app.ui.screens.studio

import android.Manifest
import android.content.pm.PackageManager
import android.util.Size
import android.view.ViewGroup
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.material.icons.outlined.FlashOff
import androidx.compose.material.icons.outlined.FlashOn
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.common.GlobalHistogramBinarizer
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.multi.qrcode.QRCodeMultiReader
import com.google.zxing.qrcode.QRCodeReader
import com.vineyard.editoraPRO.app.domain.share.QrScriptCodec
import com.vineyard.editoraPRO.app.ui.theme.EditoraAccentCyan
import com.vineyard.editoraPRO.app.ui.theme.EditoraBorder
import com.vineyard.editoraPRO.app.ui.theme.EditoraSuccessGreen
import com.vineyard.editoraPRO.app.ui.theme.EditoraSurface
import com.vineyard.editoraPRO.app.ui.theme.EditoraSurface2
import com.vineyard.editoraPRO.app.ui.theme.EditoraTextMuted
import com.vineyard.editoraPRO.app.ui.theme.EditoraTextPrimary
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Real-time CameraX QR Scanner overlay opened from the QR dropdown in ExternalScriptCard.
 * Supports single-QR (EPQR1), sequential multi-part QR (EPQR2), and multiple simultaneous
 * QR codes visible in a single camera frame (e.g., paused video screen), safely wrapping
 * ML Kit initialization and falling back automatically to pure ZXing live YUV decoding.
 */
@Composable
fun QrScannerDialog(
    onQrScanned: (String) -> Unit,
    onDismiss: () -> Unit,
    collectedPartIndices: Set<Int> = emptySet(),
    expectedPartTotal: Int = 0,
    onResetPendingParts: () -> Unit = {},
    onQrsScanned: (List<String>) -> Unit = { list -> list.forEach(onQrScanned) },
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    var cameraError by remember { mutableStateOf<String?>(null) }
    var statusText by remember { mutableStateOf("Align the editoraPRO QR code inside the frame") }
    var lastWarnMs by remember { mutableLongStateOf(0L) }
    var lastGroupId by remember { mutableStateOf("") }
    var lastPartKey by remember { mutableStateOf("") }
    var lastPartMs by remember { mutableLongStateOf(0L) }
    var lastBatchKey by remember { mutableStateOf("") }
    var lastBatchMs by remember { mutableLongStateOf(0L) }
    var torchEnabled by remember { mutableStateOf(false) }
    var boundCamera by remember { mutableStateOf<Camera?>(null) }

    LaunchedEffect(collectedPartIndices, expectedPartTotal) {
        if (expectedPartTotal > 1) {
            statusText = "Collected ${collectedPartIndices.size}/$expectedPartTotal parts — scan the next QR part"
        } else if (expectedPartTotal == 0) {
            lastGroupId = ""
            lastBatchKey = ""
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasCameraPermission = granted
    }

    LaunchedEffect(Unit) {
        if (!hasCameraPermission) {
            permissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = modifier
                .fillMaxWidth(0.95f)
                .clip(RoundedCornerShape(18.dp))
                .testTag("qr_scanner_dialog"),
            shape = RoundedCornerShape(18.dp),
            color = EditoraSurface,
            border = BorderStroke(1.dp, EditoraBorder),
            shadowElevation = 16.dp
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                // ---- Header ----
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Outlined.QrCodeScanner,
                        contentDescription = null,
                        tint = EditoraAccentCyan,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = if (expectedPartTotal > 1) {
                            "Scan QR Parts (${collectedPartIndices.size}/$expectedPartTotal)"
                        } else {
                            "Scan Preset QR Code"
                        },
                        color = EditoraTextPrimary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f)
                    )
                    if (hasCameraPermission && boundCamera?.cameraInfo?.hasFlashUnit() == true) {
                        IconButton(
                            onClick = {
                                val next = !torchEnabled
                                torchEnabled = next
                                boundCamera?.cameraControl?.enableTorch(next)
                            },
                            modifier = Modifier.size(36.dp)
                        ) {
                            Icon(
                                imageVector = if (torchEnabled) Icons.Outlined.FlashOn else Icons.Outlined.FlashOff,
                                contentDescription = "Toggle Flashlight",
                                tint = if (torchEnabled) EditoraAccentCyan else EditoraTextMuted,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .size(36.dp)
                            .testTag("qr_scanner_close_btn")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription = "Close Scanner",
                            tint = EditoraTextMuted,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }

                // ---- Camera Viewport or Permission Prompt ----
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(380.dp)
                        .background(Color.Black),
                    contentAlignment = Alignment.Center
                ) {
                    when {
                        !hasCameraPermission -> {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.CameraAlt,
                                    contentDescription = null,
                                    tint = EditoraAccentCyan,
                                    modifier = Modifier.size(44.dp)
                                )
                                Text(
                                    text = "Camera Permission Required",
                                    color = EditoraTextPrimary,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = "Grant camera access to scan shared editoraPRO QR presets, or use 'Upload QR Image' from the QR dropdown to import a screenshot.",
                                    color = EditoraTextMuted,
                                    fontSize = 12.sp,
                                    lineHeight = 17.sp,
                                    textAlign = TextAlign.Center
                                )
                                Surface(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(10.dp))
                                        .clickable {
                                            permissionLauncher.launch(Manifest.permission.CAMERA)
                                        },
                                    shape = RoundedCornerShape(10.dp),
                                    color = EditoraAccentCyan.copy(alpha = 0.16f),
                                    border = BorderStroke(1.dp, EditoraAccentCyan)
                                ) {
                                    Text(
                                        text = "Grant Camera Permission",
                                        color = EditoraTextPrimary,
                                        fontSize = 12.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
                                    )
                                }
                            }
                        }

                        cameraError != null -> {
                            Text(
                                text = cameraError ?: "Camera unavailable",
                                color = Color(0xFFF87171),
                                fontSize = 13.sp,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.padding(24.dp)
                            )
                        }

                        else -> {
                            CameraQrPreviewView(
                                onCameraBound = { boundCamera = it },
                                onCameraError = { cameraError = it },
                                onRawBarcodes = { rawList ->
                                    val unique = rawList.filter { it.isNotBlank() }.distinct()
                                    if (unique.isEmpty()) {
                                        false
                                    } else if (unique.size == 1) {
                                        val raw = unique.first()
                                        val partHeader = QrScriptCodec.parsePartHeader(raw)
                                        if (partHeader != null) {
                                            val now = System.currentTimeMillis()
                                            val partKey = "${partHeader.groupId}:${partHeader.index}:${partHeader.total}"
                                            val alreadyHaveThisPart = expectedPartTotal == partHeader.total &&
                                                (lastGroupId.isEmpty() || lastGroupId == partHeader.groupId) &&
                                                collectedPartIndices.contains(partHeader.index)
                                            if (alreadyHaveThisPart) {
                                                if (now - lastWarnMs > 1500L) {
                                                    lastWarnMs = now
                                                    statusText = "Part ${partHeader.index}/${partHeader.total} already scanned — aim at remaining part(s)"
                                                }
                                                false
                                            } else if (partKey == lastPartKey && now - lastPartMs < 1200L) {
                                                false
                                            } else {
                                                lastGroupId = partHeader.groupId
                                                lastPartKey = partKey
                                                lastPartMs = now
                                                val willComplete = (partHeader.total == 1) ||
                                                    (expectedPartTotal == partHeader.total &&
                                                        (collectedPartIndices + partHeader.index).size >= partHeader.total)
                                                onQrScanned(raw)
                                                willComplete
                                            }
                                        } else if (QrScriptCodec.decodePackage(raw) != null) {
                                            onQrScanned(raw)
                                            true
                                        } else {
                                            val now = System.currentTimeMillis()
                                            if (now - lastWarnMs > 1500L) {
                                                lastWarnMs = now
                                                statusText = "Not an editoraPRO preset QR — keep aiming at preset QR"
                                            }
                                            false
                                        }
                                    } else {
                                        val now = System.currentTimeMillis()
                                        val multiParts = unique.mapNotNull { raw ->
                                            QrScriptCodec.parsePartHeader(raw)?.let { it to raw }
                                        }
                                        if (multiParts.isNotEmpty()) {
                                            val grouped = multiParts.groupBy { "${it.first.groupId}:${it.first.total}" }
                                            val pendingKey = if (lastGroupId.isNotEmpty() && expectedPartTotal > 0) {
                                                "$lastGroupId:$expectedPartTotal"
                                            } else {
                                                null
                                            }
                                            val completeEntry = grouped.entries.firstOrNull { (_, entries) ->
                                                val total = entries.first().first.total
                                                val groupId = entries.first().first.groupId
                                                val existing = if (groupId == lastGroupId && total == expectedPartTotal) {
                                                    collectedPartIndices
                                                } else {
                                                    emptySet()
                                                }
                                                (existing + entries.map { it.first.index }).size >= total
                                            }
                                            val chosenEntries = completeEntry?.value
                                                ?: pendingKey?.let { grouped[it] }
                                                ?: grouped.values.maxByOrNull { it.map { p -> p.first.index }.toSet().size }
                                                ?: emptyList()

                                            if (chosenEntries.isEmpty()) {
                                                false
                                            } else {
                                                val groupId = chosenEntries.first().first.groupId
                                                val total = chosenEntries.first().first.total
                                                val visibleIndices = chosenEntries.map { it.first.index }.toSet()
                                                val isSameGroup = (groupId == lastGroupId && total == expectedPartTotal)
                                                val existingIndices = if (isSameGroup) collectedPartIndices else emptySet()
                                                val newIndices = visibleIndices - existingIndices

                                                if (isSameGroup && newIndices.isEmpty()) {
                                                    if (now - lastWarnMs > 1500L) {
                                                        lastWarnMs = now
                                                        val shown = visibleIndices.sorted().joinToString(",")
                                                        statusText = "Part(s) $shown/$total already scanned — aim at remaining part(s)"
                                                    }
                                                    false
                                                } else {
                                                    val batchKey = "$groupId:${visibleIndices.sorted().joinToString(",")}:$total"
                                                    if (batchKey == lastBatchKey && now - lastBatchMs < 1200L) {
                                                        false
                                                    } else {
                                                        lastGroupId = groupId
                                                        lastBatchKey = batchKey
                                                        lastBatchMs = now
                                                        val orderedPayloads = chosenEntries
                                                            .distinctBy { it.first.index }
                                                            .sortedBy { it.first.index }
                                                            .map { it.second }
                                                        val willComplete = (existingIndices + visibleIndices).size >= total
                                                        onQrsScanned(orderedPayloads)
                                                        willComplete
                                                    }
                                                }
                                            }
                                        } else {
                                            val validPackages = unique.filter { QrScriptCodec.decodePackage(it) != null }
                                            if (validPackages.isNotEmpty()) {
                                                onQrsScanned(validPackages)
                                                true
                                            } else {
                                                if (now - lastWarnMs > 1500L) {
                                                    lastWarnMs = now
                                                    statusText = "Not an editoraPRO preset QR — keep aiming at preset QR"
                                                }
                                                false
                                            }
                                        }
                                    }
                                }
                            )

                            // Viewfinder corner guides
                            Canvas(modifier = Modifier.fillMaxSize()) {
                                val boxSize = size.minDimension * 0.64f
                                val left = (size.width - boxSize) / 2f
                                val top = (size.height - boxSize) / 2f
                                val right = left + boxSize
                                val bottom = top + boxSize
                                val cornerLen = boxSize * 0.14f
                                val stroke = 4.dp.toPx()

                                drawRoundRect(
                                    color = Color.White.copy(alpha = 0.15f),
                                    topLeft = Offset(left, top),
                                    size = androidx.compose.ui.geometry.Size(boxSize, boxSize),
                                    cornerRadius = CornerRadius(14.dp.toPx(), 14.dp.toPx()),
                                    style = androidx.compose.ui.graphics.drawscope.Stroke(width = 1.5.dp.toPx())
                                )

                                // Top-Left bracket
                                drawLine(EditoraAccentCyan, Offset(left, top + cornerLen), Offset(left, top), stroke, StrokeCap.Round)
                                drawLine(EditoraAccentCyan, Offset(left, top), Offset(left + cornerLen, top), stroke, StrokeCap.Round)
                                // Top-Right bracket
                                drawLine(EditoraAccentCyan, Offset(right - cornerLen, top), Offset(right, top), stroke, StrokeCap.Round)
                                drawLine(EditoraAccentCyan, Offset(right, top), Offset(right, top + cornerLen), stroke, StrokeCap.Round)
                                // Bottom-Left bracket
                                drawLine(EditoraAccentCyan, Offset(left, bottom - cornerLen), Offset(left, bottom), stroke, StrokeCap.Round)
                                drawLine(EditoraAccentCyan, Offset(left, bottom), Offset(left + cornerLen, bottom), stroke, StrokeCap.Round)
                                // Bottom-Right bracket
                                drawLine(EditoraAccentCyan, Offset(right - cornerLen, bottom), Offset(right, bottom), stroke, StrokeCap.Round)
                                drawLine(EditoraAccentCyan, Offset(right, bottom - cornerLen), Offset(right, bottom), stroke, StrokeCap.Round)
                            }
                        }
                    }
                }

                // ---- Footer Guidance & Multi-Part Progress ----
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    color = EditoraSurface2
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (expectedPartTotal > 1) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    for (idx in 1..expectedPartTotal.coerceAtMost(10)) {
                                        val collected = collectedPartIndices.contains(idx)
                                        Surface(
                                            shape = RoundedCornerShape(6.dp),
                                            color = if (collected) EditoraSuccessGreen.copy(alpha = 0.2f) else EditoraSurface,
                                            border = BorderStroke(
                                                1.dp,
                                                if (collected) EditoraSuccessGreen else EditoraBorder
                                            )
                                        ) {
                                            Text(
                                                text = "$idx",
                                                color = if (collected) EditoraSuccessGreen else EditoraTextMuted,
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.Bold,
                                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                                            )
                                        }
                                    }
                                    if (expectedPartTotal > 10) {
                                        Text(
                                            text = "…/$expectedPartTotal",
                                            color = EditoraTextMuted,
                                            fontSize = 11.sp,
                                            modifier = Modifier.align(Alignment.CenterVertically)
                                        )
                                    }
                                }
                                Spacer(modifier = Modifier.width(10.dp))
                                Text(
                                    text = "Reset",
                                    color = EditoraAccentCyan,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .clickable {
                                            lastGroupId = ""
                                            lastPartKey = ""
                                            lastBatchKey = ""
                                            statusText = "Align the editoraPRO QR code inside the frame"
                                            onResetPendingParts()
                                        }
                                        .padding(horizontal = 6.dp, vertical = 3.dp)
                                )
                            }
                        }

                        Text(
                            text = statusText,
                            color = EditoraTextMuted,
                            fontSize = 12.sp,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalGetImage::class)
@Composable
private fun CameraQrPreviewView(
    onCameraBound: (Camera) -> Unit,
    onCameraError: (String) -> Unit,
    onRawBarcodes: (List<String>) -> Boolean
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val latestOnRawBarcodes by rememberUpdatedState(onRawBarcodes)
    val mainExecutor = remember(context) { ContextCompat.getMainExecutor(context) }
    val analysisExecutor = remember { Executors.newSingleThreadExecutor() }
    val previewView = remember {
        PreviewView(context).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            scaleType = PreviewView.ScaleType.FILL_CENTER
        }
    }
    val mlKitScanner = remember {
        runCatching {
            BarcodeScanning.getClient(
                BarcodeScannerOptions.Builder()
                    .setBarcodeFormats(Barcode.FORMAT_QR_CODE)
                    .build()
            )
        }.getOrNull()
    }
    val zxingMultiReader = remember { QRCodeMultiReader() }
    val zxingSingleReader = remember { QRCodeReader() }
    val zxingHints = remember {
        mapOf(
            DecodeHintType.TRY_HARDER to true,
            DecodeHintType.CHARACTER_SET to "UTF-8"
        )
    }
    val useZxingFallback = remember { AtomicBoolean(mlKitScanner == null) }
    val delivered = remember { AtomicBoolean(false) }

    DisposableEffect(lifecycleOwner) {
        val cameraProviderFuture = ProcessCameraProvider.getInstance(context)
        var providerRef: ProcessCameraProvider? = null

        cameraProviderFuture.addListener(
            {
                runCatching {
                    val provider = cameraProviderFuture.get()
                    providerRef = provider

                    val preview = Preview.Builder().build().apply {
                        surfaceProvider = previewView.surfaceProvider
                    }

                    val resolutionSelector = ResolutionSelector.Builder()
                        .setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY)
                        .setResolutionStrategy(
                            ResolutionStrategy(
                                Size(1280, 960),
                                ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER
                            )
                        )
                        .build()

                    val analysis = ImageAnalysis.Builder()
                        .setResolutionSelector(resolutionSelector)
                        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                        .build()

                    analysis.setAnalyzer(analysisExecutor) { imageProxy ->
                        if (delivered.get()) {
                            imageProxy.close()
                            return@setAnalyzer
                        }

                        val activeScanner = if (useZxingFallback.get()) null else mlKitScanner
                        if (activeScanner == null) {
                            try {
                                val zxingTexts = decodeFramesWithZxing(
                                    imageProxy = imageProxy,
                                    multiReader = zxingMultiReader,
                                    singleReader = zxingSingleReader,
                                    hints = zxingHints
                                )
                                if (zxingTexts.isNotEmpty()) {
                                    mainExecutor.execute {
                                        if (!delivered.get() && latestOnRawBarcodes(zxingTexts)) {
                                            delivered.set(true)
                                        }
                                    }
                                }
                            } finally {
                                imageProxy.close()
                            }
                            return@setAnalyzer
                        }

                        val mediaImage = imageProxy.image
                        if (mediaImage == null) {
                            imageProxy.close()
                            return@setAnalyzer
                        }

                        val inputImage = runCatching {
                            InputImage.fromMediaImage(mediaImage, imageProxy.imageInfo.rotationDegrees)
                        }.getOrNull()

                        if (inputImage == null) {
                            imageProxy.close()
                            return@setAnalyzer
                        }

                        runCatching {
                            activeScanner.process(inputImage)
                                .addOnSuccessListener { barcodes ->
                                    if (delivered.get()) return@addOnSuccessListener
                                    val raws = barcodes
                                        .mapNotNull { it.rawValue?.takeIf { raw -> raw.isNotBlank() } }
                                        .distinct()
                                    if (raws.isNotEmpty()) {
                                        mainExecutor.execute {
                                            if (!delivered.get() && latestOnRawBarcodes(raws)) {
                                                delivered.set(true)
                                            }
                                        }
                                    }
                                }
                                .addOnFailureListener {
                                    useZxingFallback.set(true)
                                }
                                .addOnCompleteListener {
                                    imageProxy.close()
                                }
                        }.onFailure {
                            useZxingFallback.set(true)
                            imageProxy.close()
                        }
                    }

                    provider.unbindAll()
                    val camera = provider.bindToLifecycle(
                        lifecycleOwner,
                        CameraSelector.DEFAULT_BACK_CAMERA,
                        preview,
                        analysis
                    )
                    onCameraBound(camera)
                }.onFailure { err ->
                    onCameraError("Unable to start camera: ${err.message}")
                }
            },
            mainExecutor
        )

        onDispose {
            runCatching { providerRef?.unbindAll() }
            runCatching { mlKitScanner?.close() }
            runCatching { analysisExecutor.shutdown() }
        }
    }

    AndroidView(
        factory = { previewView },
        modifier = Modifier.fillMaxSize()
    )
}

private fun decodeFramesWithZxing(
    imageProxy: ImageProxy,
    multiReader: QRCodeMultiReader,
    singleReader: QRCodeReader,
    hints: Map<DecodeHintType, Any>
): List<String> {
    val w = imageProxy.width
    val h = imageProxy.height
    if (w <= 0 || h <= 0 || imageProxy.planes.isEmpty()) return emptyList()

    val plane = imageProxy.planes[0]
    val buf = plane.buffer
    val rowStride = plane.rowStride
    val pixelStride = plane.pixelStride
    val yBytes = ByteArray(w * h)

    buf.rewind()
    if (pixelStride == 1 && rowStride == w && buf.remaining() >= w * h) {
        buf.get(yBytes, 0, w * h)
    } else {
        var dst = 0
        val limit = buf.limit()
        for (row in 0 until h) {
            val rowStart = row * rowStride
            for (col in 0 until w) {
                val idx = rowStart + col * pixelStride
                yBytes[dst++] = if (idx < limit) buf.get(idx) else 0
            }
        }
    }

    val source = PlanarYUVLuminanceSource(yBytes, w, h, 0, 0, w, h, false)
    val results = LinkedHashSet<String>()

    runCatching {
        multiReader.decodeMultiple(BinaryBitmap(HybridBinarizer(source)), hints)
            ?.forEach { r -> r?.text?.takeIf { it.isNotBlank() }?.let { results.add(it) } }
    }
    multiReader.reset()

    if (results.isEmpty()) {
        runCatching {
            multiReader.decodeMultiple(BinaryBitmap(GlobalHistogramBinarizer(source)), hints)
                ?.forEach { r -> r?.text?.takeIf { it.isNotBlank() }?.let { results.add(it) } }
        }
        multiReader.reset()
    }

    // Fallback to single-QR reader for dense single Version 40 QRs
    if (results.isEmpty()) {
        runCatching {
            singleReader.decode(BinaryBitmap(HybridBinarizer(source)), hints)?.text
                ?.takeIf { it.isNotBlank() }?.let { results.add(it) }
        }
        singleReader.reset()
    }

    return results.toList()
}