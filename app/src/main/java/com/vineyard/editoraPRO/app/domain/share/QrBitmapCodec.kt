package com.vineyard.editoraPRO.app.domain.share

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.net.Uri
import android.text.TextPaint
import android.text.TextUtils
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.barcode.BarcodeScanner
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.EncodeHintType
import com.google.zxing.MultiFormatWriter
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.GlobalHistogramBinarizer
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.multi.qrcode.QRCodeMultiReader
import com.google.zxing.qrcode.QRCodeReader
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Generates crisp pixel-aligned QR Bitmaps (both thumbnails and branded shareable PNG cards)
 * and decodes QR images imported from the user's gallery using a dual ML Kit + ZXing pipeline.
 */
object QrBitmapCodec {

    private data class CropRegion(
        val x: Int,
        val y: Int,
        val w: Int,
        val h: Int
    )

    fun generateQrThumbnailBitmap(payload: String, sizePx: Int = 360): Bitmap {
        return renderSharpQrMatrix(payload = payload, targetSizePx = sizePx.coerceIn(180, 1400))
    }

    fun generateQrCardBitmap(
        payload: String,
        title: String,
        subtitle: String,
        sizePx: Int = 960,
        partBadge: String? = null
    ): Bitmap {
        // Use higher resolution automatically for dense Version 40 payloads so every module is >= 6px
        val requestedW = if (sizePx == 960 && payload.length > 2600) 1280 else sizePx
        val cardW = requestedW.coerceIn(600, 1440)
        val headerH = (cardW * 0.16f).toInt()
        val footerH = (cardW * 0.10f).toInt()
        val qrPadding = (cardW * 0.05f).toInt()
        val qrSize = cardW - (qrPadding * 2)
        val cardH = headerH + qrSize + footerH
        val cleanBadge = partBadge?.trim()?.takeIf { it.isNotEmpty() }

        val outBmp = Bitmap.createBitmap(cardW, cardH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(outBmp)
        canvas.drawColor(Color.WHITE)

        val headerBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(15, 23, 42)
        }
        canvas.drawRect(0f, 0f, cardW.toFloat(), headerH.toFloat(), headerBgPaint)

        val accentPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(34, 211, 238)
        }
        canvas.drawRect(0f, headerH - 4f, cardW.toFloat(), headerH.toFloat(), accentPaint)

        val brandPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(34, 211, 238)
            textSize = cardW * 0.026f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        canvas.drawText("editoraPRO • AI Edit QR Preset", qrPadding.toFloat(), headerH * 0.36f, brandPaint)

        if (cleanBadge != null) {
            val badgeTextPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(15, 23, 42)
                textSize = cardW * 0.024f
                textAlign = Paint.Align.CENTER
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            }
            val padH = cardW * 0.022f
            val badgeW = badgeTextPaint.measureText(cleanBadge) + padH * 2f
            val badgeTop = headerH * 0.14f
            val badgeBottom = headerH * 0.46f
            val badgeRight = (cardW - qrPadding).toFloat()
            val badgeLeft = badgeRight - badgeW
            val badgeRect = RectF(badgeLeft, badgeTop, badgeRight, badgeBottom)
            val badgeBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(34, 211, 238)
            }
            canvas.drawRoundRect(badgeRect, (badgeBottom - badgeTop) * 0.5f, (badgeBottom - badgeTop) * 0.5f, badgeBgPaint)
            val fm = badgeTextPaint.fontMetrics
            val baseline = (badgeTop + badgeBottom) * 0.5f - (fm.ascent + fm.descent) * 0.5f
            canvas.drawText(cleanBadge, badgeRect.centerX(), baseline, badgeTextPaint)
        }

        val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = cardW * 0.036f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val cleanTitle = TextUtils.ellipsize(
            title.ifBlank { "Shared Edit Script" },
            titlePaint,
            (cardW - qrPadding * 2).toFloat(),
            TextUtils.TruncateAt.END
        ).toString()
        canvas.drawText(cleanTitle, qrPadding.toFloat(), headerH * 0.76f, titlePaint)

        val qrBmp = renderSharpQrMatrix(payload = payload, targetSizePx = qrSize)
        canvas.drawBitmap(qrBmp, qrPadding.toFloat(), headerH.toFloat(), null)
        qrBmp.recycle()

        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2f
            color = Color.rgb(226, 232, 240)
        }
        canvas.drawRoundRect(
            RectF((qrPadding - 2).toFloat(), headerH + 4f, (cardW - qrPadding + 2).toFloat(), (headerH + qrSize - 4).toFloat()),
            16f,
            16f,
            borderPaint
        )

        val footerPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(71, 85, 105)
            textSize = cardW * 0.024f
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val footerText = if (cleanBadge != null) {
            "$cleanBadge  •  Scan all parts in editoraPRO → No-API Mode"
        } else {
            "${subtitle.ifBlank { "No-API Preset" }}  •  Scan in editoraPRO → No-API Mode"
        }
        canvas.drawText(
            footerText,
            cardW / 2f,
            headerH + qrSize + footerH * 0.56f,
            footerPaint
        )

        return outBmp
    }

    private fun renderSharpQrMatrix(payload: String, targetSizePx: Int): Bitmap {
        val ecLevel = if (payload.length <= 3350) ErrorCorrectionLevel.M else ErrorCorrectionLevel.L
        val hints = mutableMapOf<EncodeHintType, Any>(
            EncodeHintType.ERROR_CORRECTION to ecLevel,
            EncodeHintType.MARGIN to 4
        )
        if (payload.any { it.code > 127 }) {
            hints[EncodeHintType.CHARACTER_SET] = "UTF-8"
        }

        val matrix = MultiFormatWriter().encode(payload, BarcodeFormat.QR_CODE, 0, 0, hints)
        val mW = matrix.width
        val mH = matrix.height

        val modulePx = max(1, min(targetSizePx / mW, targetSizePx / mH))
        val drawW = modulePx * mW
        val drawH = modulePx * mH
        val canvasSize = max(targetSizePx, max(drawW, drawH))
        val offsetX = (canvasSize - drawW) / 2
        val offsetY = (canvasSize - drawH) / 2

        val bmp = Bitmap.createBitmap(canvasSize, canvasSize, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawColor(Color.WHITE)

        val blackPaint = Paint().apply {
            color = Color.BLACK
            isAntiAlias = false
            style = Paint.Style.FILL
        }

        for (y in 0 until mH) {
            val top = (offsetY + y * modulePx).toFloat()
            val bottom = (offsetY + (y + 1) * modulePx).toFloat()
            for (x in 0 until mW) {
                if (matrix.get(x, y)) {
                    val left = (offsetX + x * modulePx).toFloat()
                    val right = (offsetX + (x + 1) * modulePx).toFloat()
                    canvas.drawRect(left, top, right, bottom, blackPaint)
                }
            }
        }
        return bmp
    }

    /**
     * Decodes a QR code from a user-selected gallery image Uri.
     * Attempts ML Kit and ZXing on the full image first, then retries on the cropped
     * card-body QR region (excluding dark header/footer bars) for dense Version 40 cards.
     */
    fun decodeQrFromUri(context: Context, uri: Uri): String? {
        val bitmap = decodeSampledBitmap(context, uri, maxEdge = 2400) ?: return null
        var croppedCardBody: Bitmap? = null
        return try {
            decodeWithMlKit(bitmap)
                ?: decodeWithZxing(bitmap)
                ?: run {
                    croppedCardBody = cropQrCardBodyRegion(bitmap)
                    val cropped = croppedCardBody ?: return@run null
                    decodeWithMlKit(cropped) ?: decodeWithZxing(cropped)
                }
        } finally {
            croppedCardBody?.let { if (!it.isRecycled) it.recycle() }
            if (!bitmap.isRecycled) bitmap.recycle()
        }
    }

    /**
     * Decodes one or multiple distinct QR codes from a single gallery image or paused video screenshot.
     * Dynamically sweeps the full frame first (ML Kit multi-barcode + ZXing multi-barcode), then
     * falls back to card-body cropping, proportional overlapping region sweeps, and crisp 2x upscale
     * (for smaller screenshots) when nothing was found or an EPQR2 multi-part group is still incomplete.
     */
    fun decodeQrsFromUri(context: Context, uri: Uri): List<String> {
        val bitmap = decodeSampledBitmap(context, uri, maxEdge = 2400) ?: return emptyList()
        val options = BarcodeScannerOptions.Builder()
            .setBarcodeFormats(Barcode.FORMAT_QR_CODE)
            .build()
        val scanner = BarcodeScanning.getClient(options)
        val found = LinkedHashSet<String>()

        try {
            // Pass 1: Full image (ML Kit multi-barcode + ZXing multi-barcode)
            found.addAll(decodeAllWithMlKit(scanner, bitmap))
            if (isSearchComplete(found)) return found.toList()

            found.addAll(decodeAllWithZxing(bitmap))
            if (isSearchComplete(found)) return found.toList()

            if (!shouldContinueDeepScan(found)) return found.toList()

            // Pass 2: Share-card body crop (excludes dark header/footer bars on branded QR cards)
            val croppedCardBody = cropQrCardBodyRegion(bitmap)
            if (croppedCardBody != null) {
                try {
                    found.addAll(decodeAllWithMlKit(scanner, croppedCardBody))
                    if (isSearchComplete(found)) return found.toList()

                    found.addAll(decodeAllWithZxing(croppedCardBody))
                    if (isSearchComplete(found)) return found.toList()
                } finally {
                    if (!croppedCardBody.isRecycled) croppedCardBody.recycle()
                }
            }

            if (!shouldContinueDeepScan(found)) return found.toList()

            // Pass 3: Proportional overlapping regions (quadrants + horizontal/vertical bands)
            val regions = buildProportionalCropRegions(bitmap.width, bitmap.height)
            for (region in regions) {
                val crop = runCatching {
                    Bitmap.createBitmap(bitmap, region.x, region.y, region.w, region.h)
                }.getOrNull() ?: continue
                try {
                    found.addAll(decodeAllWithMlKit(scanner, crop))
                    if (isSearchComplete(found)) return found.toList()

                    found.addAll(decodeAllWithZxing(crop))
                    if (isSearchComplete(found)) return found.toList()
                } finally {
                    if (!crop.isRecycled) crop.recycle()
                }
            }

            // Pass 4: Crisp nearest-neighbor 2x upscale retry for low-resolution paused video screenshots
            if (shouldContinueDeepScan(found) && max(bitmap.width, bitmap.height) in 120..1199) {
                val upW = (bitmap.width * 2).coerceAtMost(2400)
                val upH = (bitmap.height * 2).coerceAtMost(2400)
                val upscaled = runCatching {
                    Bitmap.createScaledBitmap(bitmap, upW, upH, false)
                }.getOrNull()
                if (upscaled != null && upscaled !== bitmap) {
                    try {
                        found.addAll(decodeAllWithMlKit(scanner, upscaled))
                        if (isSearchComplete(found)) return found.toList()

                        found.addAll(decodeAllWithZxing(upscaled))
                    } finally {
                        if (!upscaled.isRecycled) upscaled.recycle()
                    }
                }
            }

            return found.toList()
        } finally {
            runCatching { scanner.close() }
            if (!bitmap.isRecycled) bitmap.recycle()
        }
    }

    private fun buildProportionalCropRegions(w: Int, h: Int): List<CropRegion> {
        if (w < 160 || h < 160) return emptyList()
        val raw = mutableListOf<CropRegion>()

        fun addRegion(fx: Float, fy: Float, fw: Float, fh: Float) {
            val x = (w * fx).roundToInt().coerceIn(0, w - 1)
            val y = (h * fy).roundToInt().coerceIn(0, h - 1)
            val cw = (w * fw).roundToInt().coerceIn(1, w - x)
            val ch = (h * fh).roundToInt().coerceIn(1, h - y)
            if (cw >= 80 && ch >= 80 && (cw < w || ch < h)) {
                raw.add(CropRegion(x, y, cw, ch))
            }
        }

        // 2x2 overlapping quadrants (60% x 60% each, covers corners and 2x2 layouts without splitting center QRs)
        addRegion(0.00f, 0.00f, 0.60f, 0.60f)
        addRegion(0.40f, 0.00f, 0.60f, 0.60f)
        addRegion(0.00f, 0.40f, 0.60f, 0.60f)
        addRegion(0.40f, 0.40f, 0.60f, 0.60f)

        // 3 overlapping horizontal bands (full width x 46% height)
        addRegion(0.00f, 0.00f, 1.00f, 0.46f)
        addRegion(0.00f, 0.27f, 1.00f, 0.46f)
        addRegion(0.00f, 0.54f, 1.00f, 0.46f)

        // 3 overlapping vertical bands (46% width x full height)
        addRegion(0.00f, 0.00f, 0.46f, 1.00f)
        addRegion(0.27f, 0.00f, 0.46f, 1.00f)
        addRegion(0.54f, 0.00f, 0.46f, 1.00f)

        return raw.distinct()
    }

    private fun isSearchComplete(found: Set<String>): Boolean {
        if (found.isEmpty()) return false
        if (hasCompleteEpqr2Group(found)) return true
        val hasAnyEpqr2 = found.any { QrScriptCodec.parsePartHeader(it) != null }
        return !hasAnyEpqr2 && found.any { it.trimStart().startsWith("EPQR1:") }
    }

    private fun shouldContinueDeepScan(found: Set<String>): Boolean {
        if (found.isEmpty()) return true
        if (hasCompleteEpqr2Group(found)) return false
        return found.any { QrScriptCodec.parsePartHeader(it) != null }
    }

    private fun hasCompleteEpqr2Group(found: Set<String>): Boolean {
        val grouped = mutableMapOf<String, Pair<Int, MutableSet<Int>>>()
        for (raw in found) {
            val header = QrScriptCodec.parsePartHeader(raw) ?: continue
            val key = "${header.groupId}:${header.total}"
            val entry = grouped.getOrPut(key) { header.total to mutableSetOf() }
            entry.second.add(header.index)
            if (entry.second.size >= entry.first) return true
        }
        return false
    }

    private fun cropQrCardBodyRegion(bitmap: Bitmap): Bitmap? {
        val w = bitmap.width
        val h = bitmap.height
        if (w < 120 || h < 160) return null
        val top = (h * 0.13f).toInt().coerceIn(0, h - 1)
        val bottom = (h * 0.91f).toInt().coerceIn(top + 1, h)
        val cropH = bottom - top
        if (cropH < 80) return null
        return runCatching {
            Bitmap.createBitmap(bitmap, 0, top, w, cropH)
        }.getOrNull()
    }

    private fun decodeWithMlKit(bitmap: Bitmap): String? {
        val options = BarcodeScannerOptions.Builder()
            .setBarcodeFormats(Barcode.FORMAT_QR_CODE)
            .build()
        val scanner = BarcodeScanning.getClient(options)
        return try {
            val image = InputImage.fromBitmap(bitmap, 0)
            val barcodes = Tasks.await(scanner.process(image))
            barcodes.firstOrNull { !it.rawValue.isNullOrBlank() }?.rawValue
        } catch (_: Throwable) {
            null
        } finally {
            runCatching { scanner.close() }
        }
    }

    private fun decodeAllWithMlKit(scanner: BarcodeScanner, bitmap: Bitmap): List<String> {
        return try {
            val image = InputImage.fromBitmap(bitmap, 0)
            val barcodes = Tasks.await(scanner.process(image))
            barcodes.mapNotNull { it.rawValue?.takeIf { raw -> raw.isNotBlank() } }.distinct()
        } catch (_: Throwable) {
            emptyList()
        }
    }

    private fun decodeWithZxing(bitmap: Bitmap): String? {
        val w = bitmap.width
        val h = bitmap.height
        val pixels = IntArray(w * h)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
        val source = RGBLuminanceSource(w, h, pixels)
        val reader = QRCodeReader()
        val hints = mapOf(
            DecodeHintType.TRY_HARDER to true,
            DecodeHintType.CHARACTER_SET to "UTF-8"
        )

        val hybrid = runCatching {
            reader.decode(BinaryBitmap(HybridBinarizer(source)), hints).text
        }.getOrNull()
        if (!hybrid.isNullOrBlank()) return hybrid

        reader.reset()
        return runCatching {
            reader.decode(BinaryBitmap(GlobalHistogramBinarizer(source)), hints).text
        }.getOrNull()
    }

    private fun decodeAllWithZxing(bitmap: Bitmap): List<String> {
        val w = bitmap.width
        val h = bitmap.height
        val pixels = IntArray(w * h)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
        val source = RGBLuminanceSource(w, h, pixels)
        val hints = mapOf(
            DecodeHintType.TRY_HARDER to true,
            DecodeHintType.CHARACTER_SET to "UTF-8"
        )
        val results = LinkedHashSet<String>()

        val multiReader = QRCodeMultiReader()
        runCatching {
            multiReader.decodeMultiple(BinaryBitmap(HybridBinarizer(source)), hints)
                ?.forEach { r -> r?.text?.takeIf { it.isNotBlank() }?.let { results.add(it) } }
        }
        multiReader.reset()
        runCatching {
            multiReader.decodeMultiple(BinaryBitmap(GlobalHistogramBinarizer(source)), hints)
                ?.forEach { r -> r?.text?.takeIf { it.isNotBlank() }?.let { results.add(it) } }
        }

        // Single-QR fallback in case a dense Version 40 QR fails multi-detector edge heuristics
        if (results.isEmpty()) {
            val singleReader = QRCodeReader()
            runCatching {
                singleReader.decode(BinaryBitmap(HybridBinarizer(source)), hints)?.text
                    ?.takeIf { it.isNotBlank() }?.let { results.add(it) }
            }
            if (results.isEmpty()) {
                singleReader.reset()
                runCatching {
                    singleReader.decode(BinaryBitmap(GlobalHistogramBinarizer(source)), hints)?.text
                        ?.takeIf { it.isNotBlank() }?.let { results.add(it) }
                }
            }
        }

        return results.toList()
    }

    private fun decodeSampledBitmap(context: Context, uri: Uri, maxEdge: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, bounds)
        }
        val rawW = bounds.outWidth
        val rawH = bounds.outHeight
        if (rawW <= 0 || rawH <= 0) return null

        var sampleSize = 1
        val largest = max(rawW, rawH)
        while (largest / sampleSize > maxEdge * 2) {
            sampleSize *= 2
        }

        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        return context.contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, decodeOpts)
        }
    }
}