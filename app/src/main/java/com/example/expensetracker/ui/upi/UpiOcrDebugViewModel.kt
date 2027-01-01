package com.example.expensetracker.ui.upi

import android.content.Context
import android.graphics.BitmapFactory
import android.media.ExifInterface
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.expensetracker.data.upi.PaddleOcrRuntime
import com.example.expensetracker.data.upi.PaddleReceiptOcr
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException

internal data class OcrDebugUiState(
    val isReading: Boolean = false,
    val engine: String? = null,
    val widthPx: Int? = null,
    val heightPx: Int? = null,
    val foundText: Boolean? = null,
    val lineCount: Int? = null,
    val errorStage: String? = null,
    val errorClassName: String? = null,
)

internal class UpiOcrDebugViewModel(
    private val context: Context,
    private val ioDispatcher: CoroutineDispatcher,
) : ViewModel() {
    private val _uiState = MutableStateFlow(OcrDebugUiState())
    val uiState: StateFlow<OcrDebugUiState> = _uiState.asStateFlow()
    private var readJob: Job? = null

    fun readImage(uri: Uri) {
        readJob?.cancel()
        _uiState.value = OcrDebugUiState(isReading = true)
        readJob = viewModelScope.launch {
            _uiState.value = try {
                readOnIoDispatcher(uri)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                errorState(error)
            }
        }
    }

    private suspend fun readOnIoDispatcher(uri: Uri): OcrDebugUiState = withContext(ioDispatcher) {
        var copiedFile: File? = null
        var imageWidth: Int? = null
        var imageHeight: Int? = null
        var stage = "copy"

        try {
            copiedFile = copyToPrivateCache(uri)
            stage = "dimensions"
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(copiedFile.absolutePath, bounds)
            val orientation = readExifOrientation(copiedFile)
            val swapsDimensions = orientation in ORIENTATIONS_THAT_SWAP_DIMENSIONS
            imageWidth = if (swapsDimensions) bounds.outHeight else bounds.outWidth
            imageHeight = if (swapsDimensions) bounds.outWidth else bounds.outHeight
            validateImageDimensions(imageWidth, imageHeight)

            stage = "model-load"
            val paddle = PaddleOcrRuntime.modelOrThrow(context)
            stage = "recognition"
            val lines = paddle.recognize(
                file = copiedFile,
                imageWidth = imageWidth,
                imageHeight = imageHeight,
                coroutineContext = currentCoroutineContext(),
            )
            OcrDebugUiState(
                engine = PaddleReceiptOcr.ENGINE_NAME,
                widthPx = imageWidth,
                heightPx = imageHeight,
                foundText = lines.isNotEmpty(),
                lineCount = lines.size,
            )
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            OcrDebugUiState(
                engine = PaddleReceiptOcr.ENGINE_NAME,
                widthPx = imageWidth,
                heightPx = imageHeight,
                errorStage = stage,
                errorClassName = error.javaClass.simpleName,
            )
        } finally {
            copiedFile?.delete()
        }
    }

    private suspend fun copyToPrivateCache(uri: Uri): File {
        if (!uri.scheme.equals("content", ignoreCase = true)) {
            throw IOException("The selected image URI is not readable content.")
        }
        val mimeType = context.contentResolver.getType(uri)
        if (mimeType?.startsWith("image/", ignoreCase = true) != true) {
            throw IOException("The selected item is not an image.")
        }

        val directory = File(context.cacheDir, DEBUG_CACHE_DIRECTORY).apply {
            if (!exists() && !mkdirs()) throw IOException("Could not create private OCR test storage.")
        }
        val copiedFile = File.createTempFile("ocr-test-", ".img", directory)
        try {
            val source = context.contentResolver.openInputStream(uri)
                ?: throw IOException("The image provider returned no readable stream.")
            source.use { input ->
                FileOutputStream(copiedFile).use { output ->
                    val buffer = ByteArray(COPY_BUFFER_SIZE)
                    var totalBytes = 0L
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val count = input.read(buffer)
                        if (count < 0) break
                        totalBytes += count
                        if (totalBytes > MAX_IMAGE_BYTES) {
                            throw IOException("The selected image exceeds the debug screen size limit.")
                        }
                        output.write(buffer, 0, count)
                    }
                    if (totalBytes == 0L) throw IOException("The selected image is empty.")
                }
            }
            return copiedFile
        } catch (error: Throwable) {
            copiedFile.delete()
            throw error
        }
    }

    private fun validateImageDimensions(width: Int, height: Int) {
        if (width <= 0 || height <= 0 || width.toLong() * height > MAX_IMAGE_PIXELS) {
            throw IOException("The selected image dimensions are invalid or exceed the debug screen limit.")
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

    private fun errorState(error: Exception): OcrDebugUiState {
        val displayError = error.cause ?: error
        return OcrDebugUiState(
            errorClassName = displayError.javaClass.simpleName,
            errorStage = "copy",
        )
    }

    class Factory(
        context: Context,
        private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    ) : ViewModelProvider.Factory {
        private val applicationContext = context.applicationContext

        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            UpiOcrDebugViewModel(applicationContext, ioDispatcher) as T
    }

    private companion object {
        const val DEBUG_CACHE_DIRECTORY = "upi-ocr-debug"
        const val COPY_BUFFER_SIZE = 8 * 1024
        const val MAX_IMAGE_BYTES = 25L * 1024L * 1024L
        const val MAX_IMAGE_PIXELS = 24_000_000L
        val ORIENTATIONS_THAT_SWAP_DIMENSIONS = setOf(
            ExifInterface.ORIENTATION_TRANSPOSE,
            ExifInterface.ORIENTATION_ROTATE_90,
            ExifInterface.ORIENTATION_TRANSVERSE,
            ExifInterface.ORIENTATION_ROTATE_270,
        )
    }
}
