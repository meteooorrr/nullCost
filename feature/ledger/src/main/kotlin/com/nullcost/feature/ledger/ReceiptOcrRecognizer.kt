package com.nullcost.feature.ledger

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import com.nullcost.core.storage.SafArtifactExporter
import com.nullcost.core.storage.SafStorageManager
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.time.LocalDate
import kotlin.coroutines.resume
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext

/**
 * Purely offline receipt OCR engine abstraction so ViewModel and Compose UI tests can inject
 * deterministic fakes while production uses bundled ML Kit Chinese Text Recognition.
 */
interface ReceiptOcrRecognizer {
    suspend fun recognizeText(imageUri: Uri): Result<String>
}

/**
 * Optional append-only receipt screenshot archiver writing into `Documents/NullCost/receipts/YYYY/MM/`.
 * Never throws or blocks ledger saving when SAF is unbound or unavailable.
 */
interface ReceiptScreenshotArchiver {
    suspend fun isAvailable(): Boolean

    suspend fun archive(
        imageUri: Uri,
        date: LocalDate,
        fileName: String,
    ): String?
}

/**
 * Bundled 100% offline ML Kit Chinese Text Recognition implementation (`text-recognition-chinese`,
 * zero Play Services dynamic model download, zero network calls). Runs strictly off the Main thread
 * with bounded image downsampling to prevent OOM on ultra-tall stitched screenshots.
 */
class MlKitChineseReceiptOcrRecognizer(
    context: Context,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : ReceiptOcrRecognizer {
    private val appContext: Context = context.applicationContext
    private val recognizerLock = Any()

    @Volatile
    private var recognizer: TextRecognizer? = null

    override suspend fun recognizeText(imageUri: Uri): Result<String> = withContext(ioDispatcher) {
        runCatching {
            val decoded = decodeBoundedBitmap(appContext, imageUri, MAX_IMAGE_EDGE_PX)
            try {
                val inputImage = InputImage.fromBitmap(decoded.bitmap, decoded.rotationDegrees)
                val visionText = getOrCreateRecognizer().processSuspending(inputImage)
                formatRecognizedText(visionText)
            } finally {
                if (!decoded.bitmap.isRecycled) {
                    decoded.bitmap.recycle()
                }
            }
        }.onFailure { error ->
            if (error is CancellationException) throw error
        }
    }

    /**
     * Releases the underlying ML Kit client if it was initialized. Safe to call multiple times
     * and never triggers lazy initialization if OCR was never invoked.
     */
    fun close() {
        val toClose = synchronized(recognizerLock) {
            val current = recognizer
            recognizer = null
            current
        }
        toClose?.close()
    }

    private fun getOrCreateRecognizer(): TextRecognizer {
        recognizer?.let { return it }
        return synchronized(recognizerLock) {
            recognizer ?: TextRecognition
                .getClient(ChineseTextRecognizerOptions.Builder().build())
                .also { recognizer = it }
        }
    }

    private suspend fun TextRecognizer.processSuspending(image: InputImage): Text =
        suspendCancellableCoroutine { continuation ->
            process(image)
                .addOnSuccessListener { result ->
                    if (continuation.isActive) {
                        continuation.resume(result)
                    }
                }
                .addOnFailureListener { error ->
                    if (continuation.isActive) {
                        continuation.resumeWith(Result.failure(error))
                    }
                }
                .addOnCanceledListener {
                    if (continuation.isActive) {
                        continuation.cancel()
                    }
                }
        }

    internal data class PositionedLine(
        val text: String,
        val left: Int,
        val centerY: Int,
        val height: Int,
    )

    internal companion object {
        const val MAX_IMAGE_EDGE_PX: Int = 2048

        /**
         * Computes bounded `(width, height)` preserving aspect ratio so the longest edge never
         * exceeds [maxEdgePx], preventing OOM on ultra-tall stitched screenshots.
         */
        fun computeBoundedDimensions(
            width: Int,
            height: Int,
            maxEdgePx: Int = MAX_IMAGE_EDGE_PX,
        ): Pair<Int, Int> {
            val longest = max(width, height)
            val invalidInput = width <= 0 || height <= 0 || maxEdgePx <= 0
            if (invalidInput || longest <= maxEdgePx) {
                return width to height
            }
            val targetWidth = max(1, (width.toLong() * maxEdgePx / longest).toInt())
            val targetHeight = max(1, (height.toLong() * maxEdgePx / longest).toInt())
            return targetWidth to targetHeight
        }

        /**
         * Computes a power-of-two [BitmapFactory.Options.inSampleSize] so decoded dimensions stay
         * safely bounded on API 26-27 devices before optional exact scaling.
         */
        fun computeInSampleSize(
            width: Int,
            height: Int,
            maxEdgePx: Int = MAX_IMAGE_EDGE_PX,
        ): Int {
            var sampleSize = 1
            var longest = max(width, height)
            while (longest > maxEdgePx * 2 && sampleSize < MAX_IN_SAMPLE_SIZE) {
                sampleSize *= 2
                longest /= 2
            }
            return sampleSize
        }

        /**
         * Reconstructs reading order from ML Kit [Text] lines by grouping horizontally aligned
         * two-column bill-detail entries (label on left, value on right) onto the same row.
         */
        fun formatRecognizedText(visionText: Text): String {
            val positioned = visionText.textBlocks
                .flatMap { block -> block.lines }
                .mapNotNull { line ->
                    val clean = line.text.trim()
                    val box = line.boundingBox
                    if (clean.isEmpty() || box == null) {
                        null
                    } else {
                        PositionedLine(
                            text = clean,
                            left = box.left,
                            centerY = (box.top + box.bottom) / 2,
                            height = max(1, box.height()),
                        )
                    }
                }
            if (positioned.isEmpty()) {
                return visionText.text.trim()
            }
            return joinPositionedLines(positioned)
        }

        internal fun joinPositionedLines(lines: List<PositionedLine>): String {
            val sorted = lines.sortedWith(compareBy<PositionedLine> { it.centerY }.thenBy { it.left })
            val rows = mutableListOf<MutableList<PositionedLine>>()
            for (line in sorted) {
                val targetRow = rows.lastOrNull()?.takeIf { row ->
                    val anchor = row.first()
                    val tolerance = max(anchor.height, line.height) / 2
                    abs(anchor.centerY - line.centerY) <= max(tolerance, 8)
                }
                if (targetRow != null) {
                    targetRow.add(line)
                } else {
                    rows.add(mutableListOf(line))
                }
            }
            return rows.joinToString("\n") { row ->
                row.sortedBy { it.left }.joinToString("  ") { it.text }
            }
        }

        private const val MAX_IN_SAMPLE_SIZE: Int = 64
    }
}

private data class DecodedOcrBitmap(
    val bitmap: Bitmap,
    val rotationDegrees: Int,
)

private fun decodeBoundedBitmap(
    context: Context,
    imageUri: Uri,
    maxEdgePx: Int,
): DecodedOcrBitmap = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
    decodeWithImageDecoder(context, imageUri, maxEdgePx)
} else {
    decodeWithBitmapFactory(context, imageUri, maxEdgePx)
}

@androidx.annotation.RequiresApi(Build.VERSION_CODES.P)
private fun decodeWithImageDecoder(
    context: Context,
    imageUri: Uri,
    maxEdgePx: Int,
): DecodedOcrBitmap {
    val source = ImageDecoder.createSource(context.contentResolver, imageUri)
    val bitmap = ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        val srcWidth = info.size.width
        val srcHeight = info.size.height
        val (targetWidth, targetHeight) = MlKitChineseReceiptOcrRecognizer.computeBoundedDimensions(
            width = srcWidth,
            height = srcHeight,
            maxEdgePx = maxEdgePx,
        )
        if (targetWidth != srcWidth || targetHeight != srcHeight) {
            decoder.setTargetSize(targetWidth, targetHeight)
        }
    }
    return DecodedOcrBitmap(bitmap = bitmap, rotationDegrees = 0)
}

private fun decodeWithBitmapFactory(
    context: Context,
    imageUri: Uri,
    maxEdgePx: Int,
): DecodedOcrBitmap {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    context.contentResolver.openInputStream(imageUri)?.use { stream ->
        BitmapFactory.decodeStream(stream, null, bounds)
    } ?: throw IOException("无法读取所选图片")

    val sampleSize = MlKitChineseReceiptOcrRecognizer.computeInSampleSize(
        width = bounds.outWidth,
        height = bounds.outHeight,
        maxEdgePx = maxEdgePx,
    )
    val decodeOpts = BitmapFactory.Options().apply {
        inSampleSize = sampleSize
        inPreferredConfig = Bitmap.Config.ARGB_8888
    }
    val rawBitmap = context.contentResolver.openInputStream(imageUri)?.use { stream ->
        BitmapFactory.decodeStream(stream, null, decodeOpts)
    } ?: throw IOException("图片解码失败")

    val bounded = scaleDownIfNeeded(rawBitmap, maxEdgePx)
    val rotation = readExifRotationDegrees(context, imageUri)
    return DecodedOcrBitmap(bitmap = bounded, rotationDegrees = rotation)
}

private fun scaleDownIfNeeded(bitmap: Bitmap, maxEdgePx: Int): Bitmap {
    val longest = max(bitmap.width, bitmap.height)
    if (longest <= maxEdgePx) return bitmap
    val scale = maxEdgePx.toDouble() / longest.toDouble()
    val targetWidth = max(1, (bitmap.width * scale).roundToInt())
    val targetHeight = max(1, (bitmap.height * scale).roundToInt())
    val scaled = Bitmap.createScaledBitmap(bitmap, targetWidth, targetHeight, true)
    if (scaled !== bitmap) {
        bitmap.recycle()
    }
    return scaled
}

private fun readExifRotationDegrees(context: Context, imageUri: Uri): Int =
    runCatching {
        context.contentResolver.openInputStream(imageUri)?.use { stream ->
            val orientation = ExifInterface(stream).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL,
            )
            when (orientation) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90
                ExifInterface.ORIENTATION_ROTATE_180 -> 180
                ExifInterface.ORIENTATION_ROTATE_270 -> 270
                else -> 0
            }
        } ?: 0
    }.getOrDefault(0)

/**
 * Streams raw screenshot bytes directly from [android.content.ContentResolver] off the Main thread
 * (never decoding bitmaps into memory) and appends them via [SafArtifactExporter].
 */
class SafReceiptScreenshotArchiver(
    context: Context,
    private val safArtifactExporter: SafArtifactExporter,
    private val safStorageManager: SafStorageManager? = null,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : ReceiptScreenshotArchiver {
    private val appContext: Context = context.applicationContext

    override suspend fun isAvailable(): Boolean = withContext(ioDispatcher) {
        safStorageManager?.checkHealth()?.isWritableRootAvailable ?: false
    }

    override suspend fun archive(
        imageUri: Uri,
        date: LocalDate,
        fileName: String,
    ): String? = withContext(ioDispatcher) {
        runCatching {
            val bytes = readBoundedBytes(imageUri) ?: return@runCatching null
            val mimeType = appContext.contentResolver.getType(imageUri)
            val result = safArtifactExporter.exportReceipt(
                date = date,
                fileName = fileName,
                imageBytes = bytes,
                mimeType = mimeType,
            )
            if (result.succeeded) result.relativePath else null
        }.onFailure { error ->
            if (error is CancellationException) throw error
        }.getOrNull()
    }

    private fun readBoundedBytes(imageUri: Uri): ByteArray? {
        val stream = appContext.contentResolver.openInputStream(imageUri) ?: return null
        stream.use { input ->
            val buffer = ByteArray(STREAM_BUFFER_BYTES)
            val output = ByteArrayOutputStream()
            var total = 0
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                total += read
                if (total > MAX_RECEIPT_BYTES) {
                    return null
                }
                output.write(buffer, 0, read)
            }
            val bytes = output.toByteArray()
            return bytes.takeIf { it.isNotEmpty() }
        }
    }

    private companion object {
        const val STREAM_BUFFER_BYTES: Int = 8 * 1024
        const val MAX_RECEIPT_BYTES: Int = 12 * 1024 * 1024
    }
}
