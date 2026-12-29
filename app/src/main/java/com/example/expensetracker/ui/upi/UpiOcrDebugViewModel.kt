package com.example.expensetracker.ui.upi

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.ExifInterface
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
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

internal enum class OcrInputPath {
    FILE,
    BITMAP,
    NONE,
}

internal data class OcrDebugUiState(
    val isReading: Boolean = false,
    val inputPath: OcrInputPath? = null,
    val widthPx: Int? = null,
    val heightPx: Int? = null,
    val foundText: Boolean? = null,
    val lineCount: Int? = null,
    val recognizedText: String? = null,
    val errorClassName: String? = null,
    val errorMessage: String? = null,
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
        var fallbackBitmap: Bitmap? = null
        var inputPath: OcrInputPath? = null
        var imageWidth: Int? = null
        var imageHeight: Int? = null

        try {
            copiedFile = copyToPrivateCache(uri)
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(copiedFile.absolutePath, bounds)
            imageWidth = bounds.outWidth
            imageHeight = bounds.outHeight
            validateImageDimensions(imageWidth, imageHeight)

            val inputImage = try {
                val image = InputImage.fromFilePath(context, Uri.fromFile(copiedFile))
                inputPath = OcrInputPath.FILE
                image
            } catch (filePathError: Exception) {
                try {
                    fallbackBitmap = BitmapFactory.decodeFile(copiedFile.absolutePath)
                        ?: throw IOException("The copied image could not be decoded as a bitmap.")
                    val rotationDegrees = readExifRotation(copiedFile)
                    InputImage.fromBitmap(fallbackBitmap, rotationDegrees).also {
                        inputPath = OcrInputPath.BITMAP
                    }
                } catch (bitmapError: Exception) {
                    inputPath = OcrInputPath.NONE
                    throw BitmapFallbackException(filePathError, bitmapError)
                }
            }

            val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
            val text = try {
                Tasks.await(recognizer.process(inputImage)).text
            } finally {
                recognizer.close()
            }
            OcrDebugUiState(
                inputPath = inputPath,
                widthPx = imageWidth,
                heightPx = imageHeight,
                foundText = text.isNotBlank(),
                lineCount = text.lineSequence().count(String::isNotBlank),
                recognizedText = text,
            )
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            val displayError = error.cause ?: error
            OcrDebugUiState(
                inputPath = inputPath,
                widthPx = imageWidth,
                heightPx = imageHeight,
                errorClassName = displayError.javaClass.simpleName,
                errorMessage = error.message ?: displayError.message.orEmpty(),
            )
        } finally {
            fallbackBitmap?.recycle()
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

    private fun errorState(error: Exception): OcrDebugUiState {
        val displayError = error.cause ?: error
        return OcrDebugUiState(
            errorClassName = displayError.javaClass.simpleName,
            errorMessage = error.message ?: displayError.message.orEmpty(),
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

    private class BitmapFallbackException(
        filePathError: Exception,
        bitmapError: Exception,
    ) : IOException(
        "File path input failed (${filePathError.javaClass.simpleName}); " +
            "bitmap fallback failed (${bitmapError.javaClass.simpleName}): ${bitmapError.message}",
        bitmapError,
    )

    private companion object {
        const val DEBUG_CACHE_DIRECTORY = "upi-ocr-debug"
        const val COPY_BUFFER_SIZE = 8 * 1024
        const val MAX_IMAGE_BYTES = 25L * 1024L * 1024L
        const val MAX_IMAGE_PIXELS = 24_000_000L
    }
}
