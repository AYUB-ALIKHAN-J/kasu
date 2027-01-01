package com.example.expensetracker.data.upi

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import com.baidu.paddle.lite.MobileConfig
import com.baidu.paddle.lite.PaddlePredictor
import com.baidu.paddle.lite.PowerMode
import kotlinx.coroutines.ensureActive
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import kotlin.coroutines.CoroutineContext
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

internal class PaddleModelLoadException(cause: Throwable) : Exception("Paddle model could not be loaded", cause)

internal class PaddleReceiptOcr private constructor(
    private val detector: PaddlePredictor,
    private val recognizer: PaddlePredictor,
    private val characters: List<String>,
) {
    @Synchronized
    fun recognize(
        file: File,
        imageWidth: Int,
        imageHeight: Int,
        coroutineContext: CoroutineContext,
    ): List<ReceiptLine> {
        coroutineContext.ensureActive()
        val source = decodeReceiptBitmap(file)
        try {
            val detInput = detectorInput(source)
            setInput(detector, detInput.data, detInput.shape)
            check(detector.run()) { "Paddle detector inference failed" }
            coroutineContext.ensureActive()

            val output = detector.getOutput(0)
            val shape = output.shape()
            check(shape.size >= 2) { "Paddle detector output shape is invalid" }
            val mapHeight = shape[shape.size - 2].toInt()
            val mapWidth = shape.last().toInt()
            check(mapHeight > 0 && mapWidth > 0) { "Paddle detector output is empty" }
            val probabilities = output.floatData
            check(probabilities.size >= mapHeight * mapWidth) { "Paddle detector output is incomplete" }
            val mapOffset = probabilities.size - mapHeight * mapWidth
            val boxes = detectTextBoxes(probabilities, mapOffset, mapWidth, mapHeight)
                .map { box ->
                    box.scaleTo(
                        scaleX = source.width.toDouble() / mapWidth,
                        scaleY = source.height.toDouble() / mapHeight,
                    ).expanded(source.width, source.height)
                }
                .sortedWith(compareBy<TextBox> { it.top }.thenBy { it.left })
                .take(MAX_RECOGNITION_BOXES)

            val detected = ArrayList<DetectedReceiptText>(boxes.size)
            boxes.forEach { box ->
                coroutineContext.ensureActive()
                val crop = crop(source, box) ?: return@forEach
                try {
                    val recInput = recognitionInput(crop)
                    setInput(recognizer, recInput, longArrayOf(1, 3, RECOGNITION_HEIGHT.toLong(), RECOGNITION_WIDTH.toLong()))
                    check(recognizer.run()) { "Paddle recognizer inference failed" }
                    val output = recognizer.getOutput(0)
                    val decoded = decodeCtc(output.floatData, output.shape())
                    if (decoded.text.isNotBlank()) {
                        detected += DetectedReceiptText(
                            text = decoded.text,
                            confidence = decoded.confidence.toDouble(),
                            polygon = listOf(
                                ReceiptPoint(box.left * imageWidth.toDouble() / source.width, box.top * imageHeight.toDouble() / source.height),
                                ReceiptPoint(box.right * imageWidth.toDouble() / source.width, box.top * imageHeight.toDouble() / source.height),
                                ReceiptPoint(box.right * imageWidth.toDouble() / source.width, box.bottom * imageHeight.toDouble() / source.height),
                                ReceiptPoint(box.left * imageWidth.toDouble() / source.width, box.bottom * imageHeight.toDouble() / source.height),
                            ),
                        )
                    }
                } finally {
                    crop.recycle()
                }
            }
            return ReceiptParser.extractLines(detected, imageWidth, imageHeight)
        } finally {
            source.recycle()
        }
    }

    private fun detectorInput(bitmap: Bitmap): DetectorInput {
        val longest = max(bitmap.width, bitmap.height)
        val scale = min(1.0, DETECTOR_LONG_SIDE.toDouble() / longest)
        val resizedWidth = alignDetectorDimension((bitmap.width * scale).roundToInt())
        val resizedHeight = alignDetectorDimension((bitmap.height * scale).roundToInt())
        val resized = Bitmap.createScaledBitmap(bitmap, resizedWidth, resizedHeight, false)
        try {
            val pixels = IntArray(resizedWidth * resizedHeight)
            resized.getPixels(pixels, 0, resizedWidth, 0, 0, resizedWidth, resizedHeight)
            val planeSize = pixels.size
            val tensor = FloatArray(planeSize * 3)
            for (index in pixels.indices) {
                val pixel = pixels[index]
                val red = (pixel shr 16 and 0xff) / 255f
                val green = (pixel shr 8 and 0xff) / 255f
                val blue = (pixel and 0xff) / 255f
                tensor[index] = (blue - DET_MEAN[0]) / DET_STD[0]
                tensor[planeSize + index] = (green - DET_MEAN[1]) / DET_STD[1]
                tensor[planeSize * 2 + index] = (red - DET_MEAN[2]) / DET_STD[2]
            }
            return DetectorInput(tensor, longArrayOf(1, 3, resizedHeight.toLong(), resizedWidth.toLong()), resizedWidth, resizedHeight)
        } finally {
            if (resized !== bitmap) resized.recycle()
        }
    }

    private fun recognitionInput(crop: Bitmap): FloatArray {
        val scaledWidth = min(
            RECOGNITION_WIDTH,
            max(1, ceil(RECOGNITION_HEIGHT * crop.width.toDouble() / crop.height).toInt()),
        )
        val resized = Bitmap.createScaledBitmap(crop, scaledWidth, RECOGNITION_HEIGHT, true)
        try {
            val pixels = IntArray(scaledWidth * RECOGNITION_HEIGHT)
            resized.getPixels(pixels, 0, scaledWidth, 0, 0, scaledWidth, RECOGNITION_HEIGHT)
            val planeSize = RECOGNITION_HEIGHT * RECOGNITION_WIDTH
            val tensor = FloatArray(planeSize * 3) { -1f }
            for (y in 0 until RECOGNITION_HEIGHT) {
                for (x in 0 until scaledWidth) {
                    val pixel = pixels[y * scaledWidth + x]
                    val target = y * RECOGNITION_WIDTH + x
                    tensor[target] = ((pixel and 0xff) / 255f - 0.5f) / 0.5f
                    tensor[planeSize + target] = ((pixel shr 8 and 0xff) / 255f - 0.5f) / 0.5f
                    tensor[planeSize * 2 + target] = ((pixel shr 16 and 0xff) / 255f - 0.5f) / 0.5f
                }
            }
            return tensor
        } finally {
            if (resized !== crop) resized.recycle()
        }
    }

    private fun crop(bitmap: Bitmap, box: TextBox): Bitmap? {
        val left = box.left.coerceIn(0, bitmap.width - 1)
        val top = box.top.coerceIn(0, bitmap.height - 1)
        val right = box.right.coerceIn(left + 1, bitmap.width)
        val bottom = box.bottom.coerceIn(top + 1, bitmap.height)
        if (right - left < MIN_CROP_SIDE || bottom - top < MIN_CROP_SIDE) return null
        return Bitmap.createBitmap(bitmap, left, top, right - left, bottom - top)
    }

    private fun setInput(predictor: PaddlePredictor, data: FloatArray, shape: LongArray) {
        val input = predictor.getInput(0)
        check(input.resize(shape)) { "Paddle input tensor resize failed" }
        check(input.setData(data)) { "Paddle input tensor data was rejected" }
    }

    private fun decodeCtc(data: FloatArray, shape: LongArray): DecodedText {
        check(shape.size >= 2) { "Paddle recognizer output shape is invalid" }
        val classCount = shape.last().toInt()
        check(classCount in 96..97) { "Paddle recognizer dictionary does not match the model" }
        val timestepCount = data.size / classCount
        check(timestepCount > 0 && timestepCount * classCount == data.size) { "Paddle recognizer output is empty" }

        val text = StringBuilder()
        var previousIndex = 0
        var confidenceTotal = 0f
        var characterCount = 0
        for (time in 0 until timestepCount) {
            val offset = time * classCount
            var bestIndex = 0
            var bestScore = Float.NEGATIVE_INFINITY
            for (index in 0 until classCount) {
                if (data[offset + index] > bestScore) {
                    bestScore = data[offset + index]
                    bestIndex = index
                }
            }
            if (bestIndex > 0 && bestIndex != previousIndex) {
                text.append(
                    if (bestIndex <= characters.size) characters[bestIndex - 1] else " ",
                )
                confidenceTotal += bestScore
                characterCount++
            }
            previousIndex = bestIndex
        }
        val confidence = if (characterCount == 0) 0f else confidenceTotal / characterCount
        return DecodedText(text.toString(), confidence)
    }

    private fun alignDetectorDimension(value: Int): Int = when {
        value <= 32 -> 32
        value % 32 == 0 -> value
        else -> max(32, (value / 32 - 1) * 32)
    }

    private data class DetectorInput(val data: FloatArray, val shape: LongArray, val width: Int, val height: Int)

    private data class DecodedText(val text: String, val confidence: Float)

    companion object {
        internal const val DETECTOR_LONG_SIDE = 960
        internal const val ENGINE_NAME = "Paddle Lite / PP-OCRv3 slim"
        private const val RECOGNITION_HEIGHT = 48
        private const val RECOGNITION_WIDTH = 320
        private const val MIN_CROP_SIDE = 3
        private const val MAX_RECOGNITION_BOXES = 100
        private val DET_MEAN = floatArrayOf(0.485f, 0.456f, 0.406f)
        private val DET_STD = floatArrayOf(0.229f, 0.224f, 0.225f)

        fun load(context: Context): PaddleReceiptOcr {
            System.loadLibrary("paddle_lite_jni")
            val modelDirectory = File(context.cacheDir, "paddleocr-models").apply {
                if (!exists() && !mkdirs()) throw IOException("Could not prepare Paddle model storage")
            }
            val detectorFile = copyAssetIfNeeded(context, DETECTOR_ASSET, File(modelDirectory, "detector.nb"))
            val recognizerFile = copyAssetIfNeeded(context, RECOGNIZER_ASSET, File(modelDirectory, "recognizer.nb"))
            val dictionary = context.assets.open(DICTIONARY_ASSET).bufferedReader(Charsets.UTF_8).use { it.readLines() }
            require(dictionary.size == 95 && dictionary.last() == " ") { "Paddle English dictionary is invalid" }

            fun predictorFor(model: File): PaddlePredictor {
                val config = MobileConfig().apply {
                    setModelFromFile(model.absolutePath)
                    setThreads(PREDICTOR_THREADS)
                    setPowerMode(PowerMode.LITE_POWER_HIGH)
                }
                return PaddlePredictor.createPaddlePredictor(config)
                    ?: throw IOException("Paddle predictor initialization failed")
            }

            return PaddleReceiptOcr(
                detector = predictorFor(detectorFile),
                recognizer = predictorFor(recognizerFile),
                characters = dictionary,
            )
        }

        private fun copyAssetIfNeeded(context: Context, assetName: String, destination: File): File {
            if (destination.isFile && destination.length() > 0L) return destination
            val temporary = File(destination.parentFile, "${destination.name}.tmp")
            try {
                context.assets.open(assetName).use { input ->
                    FileOutputStream(temporary).use { output -> input.copyTo(output) }
                }
                if (!temporary.renameTo(destination)) throw IOException("Could not prepare Paddle model")
            } finally {
                temporary.delete()
            }
            return destination
        }

        private const val DETECTOR_ASSET = "paddleocr/en_PP-OCRv3_det_slim_infer.nb"
        private const val RECOGNIZER_ASSET = "paddleocr/en_PP-OCRv3_rec_slim_infer.nb"
        private const val DICTIONARY_ASSET = "paddleocr/en_dict.txt"
        private const val PREDICTOR_THREADS = 2
    }
}

internal object PaddleOcrRuntime {
    private val lock = Any()
    private var model: PaddleReceiptOcr? = null
    private var loadFailure: Throwable? = null
    private var loadAttempted = false

    fun modelOrThrow(context: Context): PaddleReceiptOcr = synchronized(lock) {
        model?.let { return@synchronized it }
        loadFailure?.let { throw PaddleModelLoadException(it) }
        if (loadAttempted) throw PaddleModelLoadException(IllegalStateException("Paddle model loading did not complete"))
        loadAttempted = true
        try {
            PaddleReceiptOcr.load(context.applicationContext).also { model = it }
        } catch (error: Throwable) {
            if (error is VirtualMachineError || error is ThreadDeath) throw error
            loadFailure = error
            throw PaddleModelLoadException(error)
        }
    }
}

data class ReceiptOcrOutput(
    val lines: List<ReceiptLine>,
    val engine: String,
)

private data class TextBox(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
    val confidence: Float,
) {
    fun scaleTo(scaleX: Double, scaleY: Double) = copy(
        left = (left * scaleX).toInt(),
        top = (top * scaleY).toInt(),
        right = (right * scaleX).toInt(),
        bottom = (bottom * scaleY).toInt(),
    )

    fun expanded(width: Int, height: Int): TextBox {
        val marginX = max(2, ((right - left) * 0.08).roundToInt())
        val marginY = max(2, ((bottom - top) * 0.15).roundToInt())
        return copy(
            left = (left - marginX).coerceAtLeast(0),
            top = (top - marginY).coerceAtLeast(0),
            right = (right + marginX).coerceAtMost(width),
            bottom = (bottom + marginY).coerceAtMost(height),
        )
    }
}

private fun detectTextBoxes(
    probabilities: FloatArray,
    offset: Int,
    width: Int,
    height: Int,
): List<TextBox> {
    val size = width * height
    val binary = BooleanArray(size) { probabilities[offset + it] > DB_THRESHOLD }
    val dilated = BooleanArray(size)
    for (y in 0 until height) {
        for (x in 0 until width) {
            val index = y * width + x
            if (binary[index]) {
                for (dy in 0..1) {
                    for (dx in 0..1) {
                        val targetX = x + dx
                        val targetY = y + dy
                        if (targetX < width && targetY < height) dilated[targetY * width + targetX] = true
                    }
                }
            }
        }
    }

    val visited = BooleanArray(size)
    val queue = IntArray(size)
    val boxes = ArrayList<TextBox>()
    for (start in 0 until size) {
        if (!dilated[start] || visited[start]) continue
        var head = 0
        var tail = 0
        queue[tail++] = start
        visited[start] = true
        var minX = width
        var minY = height
        var maxX = 0
        var maxY = 0
        var scoreSum = 0f
        var scoreCount = 0
        var area = 0
        while (head < tail) {
            val index = queue[head++]
            val x = index % width
            val y = index / width
            minX = min(minX, x)
            minY = min(minY, y)
            maxX = max(maxX, x)
            maxY = max(maxY, y)
            if (binary[index]) {
                scoreSum += probabilities[offset + index]
                scoreCount++
                area++
            }
            for (dy in -1..1) {
                val neighborY = y + dy
                if (neighborY !in 0 until height) continue
                for (dx in -1..1) {
                    val neighborX = x + dx
                    if (neighborX !in 0 until width) continue
                    val neighbor = neighborY * width + neighborX
                    if (dilated[neighbor] && !visited[neighbor]) {
                        visited[neighbor] = true
                        queue[tail++] = neighbor
                    }
                }
            }
        }
        val confidence = if (scoreCount == 0) 0f else scoreSum / scoreCount
        if (area >= 3 && maxX - minX >= 2 && maxY - minY >= 2 && confidence >= DB_BOX_THRESHOLD) {
            boxes += TextBox(minX, minY, maxX + 1, maxY + 1, confidence)
        }
    }
    return mergeNearbyBoxes(boxes)
}

private fun mergeNearbyBoxes(boxes: List<TextBox>): List<TextBox> {
    val merged = ArrayList<TextBox>()
    boxes.sortedWith(compareBy<TextBox> { it.top }.thenBy { it.left }).forEach { box ->
        val previous = merged.lastOrNull()
        val previousHeight = previous?.let { it.bottom - it.top } ?: 0
        val boxHeight = box.bottom - box.top
        val verticalOverlap = previous?.let {
            (min(it.bottom, box.bottom) - max(it.top, box.top)).coerceAtLeast(0)
        } ?: 0
        val sameTextRow = previous != null &&
            verticalOverlap >= min(previousHeight, boxHeight) * 0.45 &&
            box.left - previous.right <= max(previousHeight, boxHeight) * 3
        if (!sameTextRow) {
            merged += box
        } else {
            val combinedWidth = max(previous.right, box.right) - min(previous.left, box.left)
            val combinedHeight = max(previous.bottom, box.bottom) - min(previous.top, box.top)
            val previousArea = (previous.right - previous.left) * (previous.bottom - previous.top)
            val boxArea = (box.right - box.left) * (box.bottom - box.top)
            val totalArea = (previousArea + boxArea).coerceAtLeast(1)
            merged[merged.lastIndex] = TextBox(
                left = min(previous.left, box.left),
                top = min(previous.top, box.top),
                right = min(previous.left, box.left) + combinedWidth,
                bottom = min(previous.top, box.top) + combinedHeight,
                confidence = (previous.confidence * previousArea + box.confidence * boxArea) / totalArea,
            )
        }
    }
    return merged
}

private fun decodeReceiptBitmap(file: File): Bitmap {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.absolutePath, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) throw IOException("Shared image could not be decoded")
    val maxDimension = max(bounds.outWidth, bounds.outHeight)
    var sampleSize = 1
    while (maxDimension / sampleSize > MAX_DECODED_SIDE) sampleSize *= 2
    val decoded = BitmapFactory.decodeFile(
        file.absolutePath,
        BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        },
    ) ?: throw IOException("Shared image could not be decoded")
    val oriented = orientBitmap(decoded, exifOrientation(file))
    if (oriented !== decoded) decoded.recycle()
    val scale = min(1.0, PaddleReceiptOcr.DETECTOR_LONG_SIDE.toDouble() / max(oriented.width, oriented.height))
    val width = max(1, (oriented.width * scale).roundToInt())
    val height = max(1, (oriented.height * scale).roundToInt())
    if (oriented.width == width && oriented.height == height) return oriented
    return try {
        Bitmap.createScaledBitmap(oriented, width, height, true)
    } finally {
        oriented.recycle()
    }
}

private fun exifOrientation(file: File): Int = try {
    ExifInterface(file.absolutePath).getAttributeInt(
        ExifInterface.TAG_ORIENTATION,
        ExifInterface.ORIENTATION_NORMAL,
    )
} catch (_: IOException) {
    ExifInterface.ORIENTATION_NORMAL
}

private fun orientBitmap(bitmap: Bitmap, orientation: Int): Bitmap {
    val matrix = Matrix()
    when (orientation) {
        ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.setScale(-1f, 1f)
        ExifInterface.ORIENTATION_ROTATE_180 -> matrix.setRotate(180f)
        ExifInterface.ORIENTATION_FLIP_VERTICAL -> {
            matrix.setRotate(180f)
            matrix.postScale(-1f, 1f)
        }
        ExifInterface.ORIENTATION_TRANSPOSE -> {
            matrix.setRotate(90f)
            matrix.postScale(-1f, 1f)
        }
        ExifInterface.ORIENTATION_ROTATE_90 -> matrix.setRotate(90f)
        ExifInterface.ORIENTATION_TRANSVERSE -> {
            matrix.setRotate(-90f)
            matrix.postScale(-1f, 1f)
        }
        ExifInterface.ORIENTATION_ROTATE_270 -> matrix.setRotate(-90f)
        else -> return bitmap
    }
    return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
}

private const val DB_THRESHOLD = 0.3f
private const val DB_BOX_THRESHOLD = 0.5f
private const val MAX_DECODED_SIDE = 1920