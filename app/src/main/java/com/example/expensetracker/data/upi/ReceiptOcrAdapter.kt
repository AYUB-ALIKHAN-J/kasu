package com.example.expensetracker.data.upi

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.ExifInterface
import android.net.Uri
import com.google.android.gms.tasks.Task
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

interface ReceiptOcrAdapter {
    suspend fun recognize(file: File, imageWidth: Int, imageHeight: Int): ReceiptOcrOutput
}

internal class AndroidReceiptOcrAdapter(
    private val context: Context,
    private val ioDispatcher: CoroutineDispatcher,
) : ReceiptOcrAdapter {

    override suspend fun recognize(file: File, imageWidth: Int, imageHeight: Int): ReceiptOcrOutput =
        withContext(ioDispatcher) {
            ReceiptOcrOutput(
                lines = recognizeWithMlKit(file, imageWidth, imageHeight),
                engine = "ML Kit",
            )
        }

    private suspend fun recognizeWithMlKit(
        file: File,
        imageWidth: Int,
        imageHeight: Int,
    ): List<ReceiptLine> {
        var fallbackBitmap: Bitmap? = null
        val image = try {
            InputImage.fromFilePath(context, Uri.fromFile(file))
        } catch (filePathError: Exception) {
            try {
                val bitmap = BitmapFactory.decodeFile(file.absolutePath)
                    ?: throw IOException("Copied image could not be decoded")
                fallbackBitmap = bitmap
                InputImage.fromBitmap(bitmap, readExifRotation(file))
            } catch (bitmapError: Exception) {
                fallbackBitmap?.recycle()
                throw IOException(
                    "File input failed (${filePathError.javaClass.simpleName}); " +
                        "bitmap input failed (${bitmapError.javaClass.simpleName})",
                    bitmapError,
                )
            }
        }
        val recognizer = try {
            TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        } catch (error: Exception) {
            fallbackBitmap?.recycle()
            throw error
        }
        try {
            val recognized = recognizer.process(image).awaitResult()
            val detectedLines = recognized.textBlocks.flatMap { it.lines }.mapNotNull { line ->
                val bounds = line.boundingBox
                val polygon = line.cornerPoints?.map { point ->
                    ReceiptPoint(point.x.toDouble(), point.y.toDouble())
                } ?: bounds?.let { rect ->
                    listOf(
                        ReceiptPoint(rect.left.toDouble(), rect.top.toDouble()),
                        ReceiptPoint(rect.right.toDouble(), rect.top.toDouble()),
                        ReceiptPoint(rect.right.toDouble(), rect.bottom.toDouble()),
                        ReceiptPoint(rect.left.toDouble(), rect.bottom.toDouble()),
                    )
                }
                if (polygon.isNullOrEmpty()) null else {
                    DetectedReceiptText(
                        text = line.text,
                        confidence = line.confidence.toDouble(),
                        polygon = polygon,
                    )
                }
            }
            return ReceiptParser.extractLines(detectedLines, imageWidth, imageHeight)
        } finally {
            recognizer.close()
            fallbackBitmap?.recycle()
        }
    }

    private fun readExifRotation(file: File): Int = try {
        when (
            ExifInterface(file.absolutePath).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL,
            )
        ) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90
            ExifInterface.ORIENTATION_ROTATE_180 -> 180
            ExifInterface.ORIENTATION_ROTATE_270 -> 270
            else -> 0
        }
    } catch (_: IOException) {
        0
    }

    private suspend fun <T> Task<T>.awaitResult(): T = suspendCancellableCoroutine { continuation ->
        addOnCompleteListener { task ->
            if (!continuation.isActive) return@addOnCompleteListener
            if (task.isSuccessful) {
                continuation.resume(task.result)
            } else {
                continuation.resumeWithException(task.exception ?: IllegalStateException("OCR task failed"))
            }
        }
    }
}