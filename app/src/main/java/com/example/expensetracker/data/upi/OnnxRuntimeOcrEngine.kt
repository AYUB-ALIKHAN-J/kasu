package com.example.expensetracker.data.upi

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import ai.onnxruntime.TensorInfo
import android.content.res.AssetManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.media.ExifInterface
import java.io.File
import java.nio.FloatBuffer
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** PP-OCRv6_small inference using the packaged detector, recognizer, and character dictionary. */
class OnnxRuntimeOcrEngine(
    assetManager: AssetManager,
    privateDirectory: File,
    private val inferenceDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : OcrEngine, AutoCloseable {

    private val assets = ModelAssetAccess(assetManager, privateDirectory)
    private val inferenceMutex = Mutex()
    private val environment by lazy(LazyThreadSafetyMode.SYNCHRONIZED) { OrtEnvironment.getEnvironment() }
    private var detectionSession: OrtSession? = null
    private var recognitionSession: OrtSession? = null
    private var dictionary: List<String>? = null

    override suspend fun recognize(image: File): OcrPage = withContext(inferenceDispatcher) {
        inferenceMutex.withLock {
            currentCoroutineContext().ensureActive()
            val bitmap = decodeOriented(image)
            try {
                val det = detectionSession ?: createSession("det.onnx").also { detectionSession = it }
                val rec = recognitionSession ?: createSession("rec.onnx").also { recognitionSession = it }
                val chars = dictionary ?: assets.readDictionary().also { dictionary = it }
                val map = detectTextMap(det, bitmap)
                val boxes = mergeLineComponents(map.values, map.width, map.height)
                    .map { it.scaleTo(bitmap.width, bitmap.height, map.width, map.height) }
                    .sortedWith(compareBy<TextBox> { it.top }.thenBy { it.left })
                val lines = boxes.mapNotNull { box ->
                    currentCoroutineContext().ensureActive()
                    val crop = crop(bitmap, box)
                    try {
                        val recognized = recognizeCrop(rec, crop, chars)
                        recognized.text.takeIf(String::isNotBlank)?.let {
                            OcrLine(
                                text = it,
                                conf = recognized.confidence,
                                xNorm = box.left.toFloat() / bitmap.width.coerceAtLeast(1),
                                yNorm = box.top.toFloat() / bitmap.height.coerceAtLeast(1),
                                hNorm = box.height.toFloat() / bitmap.height.coerceAtLeast(1),
                            )
                        }
                    } finally {
                        crop.recycle()
                    }
                }
                OcrPage(bitmap.width, bitmap.height, lines)
            } finally {
                bitmap.recycle()
            }
        }
    }

    private fun createSession(name: String): OrtSession =
        OrtSession.SessionOptions().use { options ->
            environment.createSession(assets.copyModelToPrivateStorage(name).absolutePath, options)
        }

    private fun decodeOriented(file: File): Bitmap {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        require(bounds.outWidth > 0 && bounds.outHeight > 0) { "invalid_image" }
        var sampleSize = 1
        while (maxOf(bounds.outWidth / sampleSize, bounds.outHeight / sampleSize) > MAX_DECODE_SIDE) {
            sampleSize *= 2
        }
        val decoded = BitmapFactory.decodeFile(
            file.absolutePath,
            BitmapFactory.Options().apply {
                inSampleSize = sampleSize
                inPreferredConfig = Bitmap.Config.ARGB_8888
            },
        ) ?: error("invalid_image")
        val orientation = runCatching {
            ExifInterface(file.absolutePath).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL,
            )
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
        val transform = Matrix().apply {
            when (orientation) {
                ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> setScale(-1f, 1f)
                ExifInterface.ORIENTATION_ROTATE_180 -> setRotate(180f)
                ExifInterface.ORIENTATION_FLIP_VERTICAL -> setScale(1f, -1f)
                ExifInterface.ORIENTATION_TRANSPOSE -> { setRotate(90f); postScale(-1f, 1f) }
                ExifInterface.ORIENTATION_ROTATE_90 -> setRotate(90f)
                ExifInterface.ORIENTATION_TRANSVERSE -> { setRotate(-90f); postScale(-1f, 1f) }
                ExifInterface.ORIENTATION_ROTATE_270 -> setRotate(-90f)
            }
        }
        if (transform.isIdentity) return decoded
        val oriented = Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, transform, true)
        if (oriented !== decoded) decoded.recycle()
        return oriented
    }

    private fun detectTextMap(session: OrtSession, bitmap: Bitmap): ProbabilityMap {
        val inputName = session.inputNames.firstOrNull() ?: error("detector_model_invalid")
        val inputInfo = session.inputInfo[inputName]?.info as? TensorInfo ?: error("detector_model_invalid")
        val (height, width) = modelInputSize(inputInfo.shape, bitmap.width, bitmap.height, DETECT_SIDE)
        val resized = Bitmap.createScaledBitmap(bitmap, width, height, true)
        try {
            val values = imageTensorValues(resized, width, height)
            val tensor = OnnxTensor.createTensor(
                environment,
                FloatBuffer.wrap(values),
                longArrayOf(1, 3, height.toLong(), width.toLong()),
            )
            try {
                session.run(mapOf(inputName to tensor)).use { result ->
                    val outputName = session.outputNames.firstOrNull() ?: error("detector_model_invalid")
                    val output = result.get(outputName) as? OnnxTensor ?: error("detector_output_invalid")
                    val shape = (output.info as TensorInfo).shape
                    val mapHeight = shape.getOrNull(shape.lastIndex - 1)?.takeIf { it > 0 }?.toInt()
                        ?: error("detector_output_invalid")
                    val mapWidth = shape.lastOrNull()?.takeIf { it > 0 }?.toInt()
                        ?: error("detector_output_invalid")
                    val buffer = output.floatBuffer.duplicate()
                    val count = mapWidth * mapHeight
                    require(buffer.remaining() >= count) { "detector_output_invalid" }
                    val probabilities = FloatArray(count)
                    buffer.get(probabilities)
                    if (probabilities.any { it !in 0f..1f }) {
                        for (index in probabilities.indices) {
                            probabilities[index] = 1f / (1f + kotlin.math.exp(-probabilities[index]))
                        }
                    }
                    return ProbabilityMap(probabilities, mapWidth, mapHeight)
                }
            } finally {
                tensor.close()
            }
        } finally {
            if (resized !== bitmap) resized.recycle()
        }
    }

    private fun recognizeCrop(session: OrtSession, crop: Bitmap, chars: List<String>): RecognizedText {
        val inputName = session.inputNames.firstOrNull() ?: error("recognizer_model_invalid")
        val info = session.inputInfo[inputName]?.info as? TensorInfo ?: error("recognizer_model_invalid")
        val shape = info.shape
        val height = shape.getOrNull(shape.lastIndex - 1)?.takeIf { it > 0 }?.toInt() ?: RECOGNITION_HEIGHT
        val width = shape.lastOrNull()?.takeIf { it > 0 }?.toInt() ?: RECOGNITION_WIDTH
        val fitted = fitCrop(crop, height, width)
        try {
            val tensor = OnnxTensor.createTensor(
                environment,
                FloatBuffer.wrap(imageTensorValues(fitted, width, height)),
                longArrayOf(1, 3, height.toLong(), width.toLong()),
            )
            try {
                session.run(mapOf(inputName to tensor)).use { result ->
                    val outputName = session.outputNames.firstOrNull() ?: error("recognizer_output_invalid")
                    val output = result.get(outputName) as? OnnxTensor ?: error("recognizer_output_invalid")
                    return decodeCtc(output.floatBuffer.duplicate(), (output.info as TensorInfo).shape, chars)
                }
            } finally {
                tensor.close()
            }
        } finally {
            if (fitted !== crop) fitted.recycle()
        }
    }

    private fun decodeCtc(buffer: FloatBuffer, shape: LongArray, chars: List<String>): RecognizedText {
        val first = shape.getOrNull(shape.lastIndex - 1)?.toInt() ?: error("recognizer_output_invalid")
        val last = shape.lastOrNull()?.toInt() ?: error("recognizer_output_invalid")
        val classCount = chars.size + 1
        val (timeSteps, classes, timeMajor) = when {
            first == classCount || first == classCount + 1 -> Triple(last, first, false)
            last == classCount || last == classCount + 1 -> Triple(first, last, true)
            else -> error("recognizer_output_invalid")
        }
        require(timeSteps > 0 && classes > 1 && buffer.remaining() >= timeSteps * classes) {
            "recognizer_output_invalid"
        }
        val values = FloatArray(timeSteps * classes)
        buffer.get(values)
        val decoded = StringBuilder()
        var previous = 0
        var confidenceSum = 0f
        var confidenceCount = 0
        for (time in 0 until timeSteps) {
            val base = if (timeMajor) time * classes else time
            var best = 0
            var maximum = Float.NEGATIVE_INFINITY
            for (index in 0 until classes) {
                val value = values[base + if (timeMajor) index else index * timeSteps]
                if (value > maximum) { maximum = value; best = index }
            }
            val probability = if (maximum in 0f..1f) {
                maximum
            } else {
                softmaxBest(values, base, classes, timeSteps, timeMajor, best)
            }
            if (best != 0 && best != previous) {
                chars.getOrNull(best - 1)?.let(decoded::append)
                confidenceSum += probability
                confidenceCount++
            }
            previous = best
        }
        return RecognizedText(decoded.toString().trim(), if (confidenceCount == 0) 0f else confidenceSum / confidenceCount)
    }

    private fun softmaxBest(
        values: FloatArray,
        base: Int,
        classes: Int,
        timeSteps: Int,
        timeMajor: Boolean,
        best: Int,
    ): Float {
        fun at(index: Int) = values[base + if (timeMajor) index else index * timeSteps]
        val max = (0 until classes).maxOf(::at)
        val total = (0 until classes).sumOf { kotlin.math.exp((at(it) - max).toDouble()) }
        return (kotlin.math.exp((at(best) - max).toDouble()) / total).toFloat()
    }

    private fun mergeLineComponents(values: FloatArray, width: Int, height: Int): List<TextBox> {
        val visited = BooleanArray(values.size)
        val queue = IntArray(values.size)
        val components = ArrayList<TextBox>()
        for (start in values.indices) {
            if (visited[start] || values[start] < DETECTION_THRESHOLD) continue
            var head = 0
            var tail = 0
            queue[tail++] = start
            visited[start] = true
            var left = width
            var top = height
            var right = 0
            var bottom = 0
            while (head < tail) {
                val index = queue[head++]
                val x = index % width
                val y = index / width
                left = minOf(left, x)
                top = minOf(top, y)
                right = maxOf(right, x)
                bottom = maxOf(bottom, y)
                for (dy in -1..1) for (dx in -1..1) {
                    if (dx == 0 && dy == 0) continue
                    val nx = x + dx
                    val ny = y + dy
                    if (nx !in 0 until width || ny !in 0 until height) continue
                    val neighbor = ny * width + nx
                    if (!visited[neighbor] && values[neighbor] >= DETECTION_THRESHOLD) {
                        visited[neighbor] = true
                        queue[tail++] = neighbor
                    }
                }
            }
            if (right - left >= 1 && bottom - top >= 2 && tail >= 3) {
                components += TextBox(left, top, right + 1, bottom + 1)
            }
        }
        val lines = ArrayList<TextBox>()
        for (box in components.sortedWith(compareBy<TextBox> { it.top }.thenBy { it.left })) {
            val line = lines.firstOrNull { candidate ->
                val overlap = minOf(candidate.bottom, box.bottom) - maxOf(candidate.top, box.top)
                overlap.toFloat() / minOf(candidate.height, box.height).coerceAtLeast(1) >= 0.35f &&
                    box.left - candidate.right <= maxOf(candidate.height, box.height) * 1.4f
            }
            if (line == null) {
                lines += box
            } else {
                line.left = minOf(line.left, box.left)
                line.top = minOf(line.top, box.top)
                line.right = maxOf(line.right, box.right)
                line.bottom = maxOf(line.bottom, box.bottom)
            }
        }
        return lines.filter { it.width >= 4 && it.height >= 4 }
    }

    private fun modelInputSize(shape: LongArray, imageWidth: Int, imageHeight: Int, maxSide: Int): Pair<Int, Int> {
        val height = shape.getOrNull(shape.lastIndex - 1)?.takeIf { it > 0 }?.toInt()
        val width = shape.lastOrNull()?.takeIf { it > 0 }?.toInt()
        if (height != null && width != null) return height to width
        val scale = minOf(maxSide.toFloat() / imageHeight, maxSide.toFloat() / imageWidth, 1f)
        val fittedHeight = ((imageHeight * scale).toInt().coerceAtLeast(32) / 32) * 32
        val fittedWidth = ((imageWidth * scale).toInt().coerceAtLeast(32) / 32) * 32
        return fittedHeight to fittedWidth
    }

    private fun imageTensorValues(bitmap: Bitmap, width: Int, height: Int): FloatArray {
        val pixels = IntArray(width * height)
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
        val plane = width * height
        return FloatArray(3 * plane).also { tensor ->
            for (index in pixels.indices) {
                val pixel = pixels[index]
                tensor[index] = (((pixel shr 16) and 0xff) / 255f - 0.485f) / 0.229f
                tensor[plane + index] = (((pixel shr 8) and 0xff) / 255f - 0.456f) / 0.224f
                tensor[2 * plane + index] = ((pixel and 0xff) / 255f - 0.406f) / 0.225f
            }
        }
    }

    private fun fitCrop(source: Bitmap, height: Int, width: Int): Bitmap {
        val result = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.WHITE) }
        val scale = minOf(height.toFloat() / source.height, width.toFloat() / source.width)
        val resizedWidth = (source.width * scale).toInt().coerceIn(1, width)
        val resizedHeight = (source.height * scale).toInt().coerceIn(1, height)
        val resized = Bitmap.createScaledBitmap(source, resizedWidth, resizedHeight, true)
        Canvas(result).drawBitmap(resized, 0f, (height - resizedHeight) / 2f, null)
        if (resized !== source) resized.recycle()
        return result
    }

    private fun crop(bitmap: Bitmap, box: TextBox): Bitmap {
        val left = box.left.coerceIn(0, bitmap.width - 1)
        val top = box.top.coerceIn(0, bitmap.height - 1)
        val right = box.right.coerceIn(left + 1, bitmap.width)
        val bottom = box.bottom.coerceIn(top + 1, bitmap.height)
        return Bitmap.createBitmap(bitmap, left, top, right - left, bottom - top)
    }

    override fun close() {
        recognitionSession?.close()
        detectionSession?.close()
        recognitionSession = null
        detectionSession = null
    }

    private data class ProbabilityMap(val values: FloatArray, val width: Int, val height: Int)
    private data class RecognizedText(val text: String, val confidence: Float)
    private data class TextBox(var left: Int, var top: Int, var right: Int, var bottom: Int) {
        val width get() = right - left
        val height get() = bottom - top

        fun scaleTo(targetWidth: Int, targetHeight: Int, sourceWidth: Int, sourceHeight: Int) = TextBox(
            left = (left.toFloat() * targetWidth / sourceWidth).toInt().coerceIn(0, targetWidth - 1),
            top = (top.toFloat() * targetHeight / sourceHeight).toInt().coerceIn(0, targetHeight - 1),
            right = (right.toFloat() * targetWidth / sourceWidth).toInt().coerceIn(1, targetWidth),
            bottom = (bottom.toFloat() * targetHeight / sourceHeight).toInt().coerceIn(1, targetHeight),
        )
    }

    private class ModelAssetAccess(private val manager: AssetManager, private val directory: File) {
        fun copyModelToPrivateStorage(name: String): File {
            val modelDirectory = File(directory, "ppocrv6_small").apply { mkdirs() }
            val target = File(modelDirectory, name)
            if (!target.exists() || target.length() == 0L) {
                val temporary = File(modelDirectory, "$name.tmp")
                manager.open("ocr/ppocrv6_small/$name").use { input ->
                    temporary.outputStream().use(input::copyTo)
                }
                check(temporary.renameTo(target)) { "model_copy_failed" }
            }
            return target
        }

        fun readDictionary(): List<String> = manager.open("ocr/ppocrv6_small/rec_dict.txt")
            .bufferedReader(Charsets.UTF_8)
            .useLines { it.toList() }
    }

    private companion object {
        const val MAX_DECODE_SIDE = 2200
        const val DETECT_SIDE = 960
        const val RECOGNITION_HEIGHT = 48
        const val RECOGNITION_WIDTH = 320
        const val DETECTION_THRESHOLD = 0.30f
    }
}