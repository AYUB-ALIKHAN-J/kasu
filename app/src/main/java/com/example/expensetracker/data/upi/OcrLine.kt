package com.example.expensetracker.data.upi

/** Geometry is normalized against the EXIF-corrected image dimensions. */
data class OcrLine(
    val text: String,
    val conf: Float,
    val xNorm: Float,
    val yNorm: Float,
    val hNorm: Float,
)

/** Image dimensions are retained so parsers can reproduce pixel-based reference thresholds. */
data class OcrPage(
    val width: Int,
    val height: Int,
    val lines: List<OcrLine>,
)

/** OCR boundary; implementations can be replaced without changing receipt parsing. */
interface OcrEngine {
    suspend fun recognize(image: java.io.File): OcrPage
}