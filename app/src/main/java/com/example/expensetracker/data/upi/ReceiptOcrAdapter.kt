package com.example.expensetracker.data.upi

import android.content.Context
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.withContext
import java.io.File

interface ReceiptOcrAdapter {
    suspend fun recognize(file: File, imageWidth: Int, imageHeight: Int): ReceiptOcrOutput
}

internal class AndroidReceiptOcrAdapter(
    private val context: Context,
    private val ioDispatcher: CoroutineDispatcher,
) : ReceiptOcrAdapter {

    override suspend fun recognize(file: File, imageWidth: Int, imageHeight: Int): ReceiptOcrOutput =
        withContext(ioDispatcher) {
            val paddle = PaddleOcrRuntime.modelOrThrow(context)
            ReceiptOcrOutput(
                lines = paddle.recognize(
                    file = file,
                    imageWidth = imageWidth,
                    imageHeight = imageHeight,
                    coroutineContext = currentCoroutineContext(),
                ),
                engine = PaddleReceiptOcr.ENGINE_NAME,
            )
        }
}