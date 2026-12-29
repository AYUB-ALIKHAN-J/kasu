package com.example.expensetracker.data.upi

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.UUID

class UpiImageProcessor(
    private val context: Context,
    private val ioDispatcher: CoroutineDispatcher,
) {
    data class ImageDimensions(
        val widthPx: Int,
        val heightPx: Int,
    )

    data class OpenedOcrImage(
        val inputImage: InputImage,
    )

    suspend fun cleanupPrivateCopies() = withContext(ioDispatcher) {
        val directory = File(context.cacheDir, "upi-capture")
        directory.listFiles()?.forEach { file ->
            if (file.isFile && file.name.startsWith("share-")) {
                file.delete()
            }
        }
    }

    suspend fun copyToPrivateStorage(uri: Uri): File {
        var destination: File? = null
        return try {
            withContext(ioDispatcher) {
                if (!uri.scheme.equals("content", ignoreCase = true)) {
                    throw IOException("Unsupported image URI")
                }
                val mimeType = context.contentResolver.getType(uri)
                if (mimeType?.startsWith("image/", ignoreCase = true) != true) {
                    throw IOException("Unsupported image type")
                }

                val directory = File(context.cacheDir, "upi-capture").apply {
                    if (!exists() && !mkdirs()) throw IOException("Could not prepare private image storage")
                }
                val target = File.createTempFile("share-${UUID.randomUUID()}-", ".img", directory)
                destination = target
                try {
                    val input = context.contentResolver.openInputStream(uri)
                        ?: throw IOException("Could not open shared image")
                    input.use { source ->
                        FileOutputStream(target).use { output ->
                            val buffer = ByteArray(COPY_BUFFER_SIZE)
                            var totalBytes = 0L
                            while (true) {
                                currentCoroutineContext().ensureActive()
                                val read = source.read(buffer)
                                if (read < 0) break
                                totalBytes += read
                                if (totalBytes > MAX_IMAGE_BYTES) throw IOException("Shared image is too large")
                                output.write(buffer, 0, read)
                            }
                            if (totalBytes == 0L) throw IOException("Shared image is empty")
                        }
                    }
                    target
                } catch (error: Throwable) {
                    target.delete()
                    throw error
                }
            }
        } catch (error: Throwable) {
            destination?.delete()
            throw error
        }
    }

    suspend fun readImageDimensions(file: File): ImageDimensions = withContext(ioDispatcher) {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        validateDimensions(bounds.outWidth, bounds.outHeight)
        ImageDimensions(bounds.outWidth, bounds.outHeight)
    }

    suspend fun openForRecognition(file: File): OpenedOcrImage = withContext(ioDispatcher) {
        val image = InputImage.fromFilePath(context, Uri.fromFile(file))
        OpenedOcrImage(image)
    }

    suspend fun recognize(openedImage: OpenedOcrImage): String = withContext(ioDispatcher) {
        val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        try {
            Tasks.await(recognizer.process(openedImage.inputImage)).text
        } finally {
            recognizer.close()
        }
    }

    suspend fun thumbnail(file: File): Bitmap? = withContext(ioDispatcher) {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        validateDimensions(bounds.outWidth, bounds.outHeight)
        val sampleSize = calculateInSampleSize(bounds.outWidth, bounds.outHeight, THUMBNAIL_SIZE)
        BitmapFactory.decodeFile(
            file.absolutePath,
            BitmapFactory.Options().apply { inSampleSize = sampleSize },
        )
    }

    private fun validateDimensions(width: Int, height: Int) {
        if (width <= 0 || height <= 0 || width.toLong() * height > MAX_IMAGE_PIXELS) {
            throw IOException("Shared image dimensions are invalid")
        }
    }

    private fun calculateInSampleSize(width: Int, height: Int, requestedSize: Int): Int {
        var sampleSize = 1
        while (width / sampleSize > requestedSize || height / sampleSize > requestedSize) {
            sampleSize *= 2
        }
        return sampleSize
    }

    private companion object {
        const val COPY_BUFFER_SIZE = 8 * 1024
        const val MAX_IMAGE_BYTES = 20L * 1024L * 1024L
        const val MAX_IMAGE_PIXELS = 24_000_000L
        const val THUMBNAIL_SIZE = 320
    }
}