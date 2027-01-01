package com.example.expensetracker.data.upi

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.ExifInterface
import android.net.Uri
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
    private val receiptOcrAdapter: ReceiptOcrAdapter = AndroidReceiptOcrAdapter(context, ioDispatcher),
) {
    data class ImageDimensions(
        val widthPx: Int,
        val heightPx: Int,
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
                if (mimeType != null && !mimeType.startsWith("image/", ignoreCase = true)) {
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
        val orientation = readExifOrientation(file)
        if (orientation in ORIENTATIONS_THAT_SWAP_DIMENSIONS) {
            ImageDimensions(bounds.outHeight, bounds.outWidth)
        } else {
            ImageDimensions(bounds.outWidth, bounds.outHeight)
        }
    }

    suspend fun recognizeReceipt(
        file: File,
        imageWidth: Int,
        imageHeight: Int,
    ): ReceiptOcrOutput = receiptOcrAdapter.recognize(file, imageWidth, imageHeight)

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

    private fun readExifOrientation(file: File): Int = try {
        ExifInterface(file.absolutePath).getAttributeInt(
            ExifInterface.TAG_ORIENTATION,
            ExifInterface.ORIENTATION_NORMAL,
        )
    } catch (_: IOException) {
        ExifInterface.ORIENTATION_NORMAL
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
        val ORIENTATIONS_THAT_SWAP_DIMENSIONS = setOf(
            ExifInterface.ORIENTATION_TRANSPOSE,
            ExifInterface.ORIENTATION_ROTATE_90,
            ExifInterface.ORIENTATION_TRANSVERSE,
            ExifInterface.ORIENTATION_ROTATE_270,
        )
    }
}