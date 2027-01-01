package com.example.expensetracker.data.upi

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import com.google.android.gms.tasks.Task
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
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
            val paddle = try {
                PaddleOcrRuntime.modelOrThrow(context)
            } catch (_: PaddleModelLoadException) {
                null
            }
            if (paddle != null) {
                ReceiptOcrOutput(
                    lines = paddle.recognize(file, imageWidth, imageHeight, coroutineContext),
                    engine = "Paddle Lite",
                )
            } else {
                ReceiptOcrOutput(
                    lines = recognizeWithMlKit(file, imageWidth, imageHeight),
                    engine = "ML Kit (fallback)",
                )
            }
        }

    private suspend fun recognizeWithMlKit(
        file: File,
        imageWidth: Int,
        imageHeight: Int,
    ): List<ReceiptLine> {
        val image = InputImage.fromFilePath(context, Uri.fromFile(file))
        val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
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
        }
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