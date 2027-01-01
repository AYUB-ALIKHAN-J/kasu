package com.example.expensetracker.data.upi

import android.util.Log

/** Privacy-safe share pipeline diagnostics. Never include parsed or image contents. */
object UpiShareLog {
    const val TAG = "UpiShare"

    fun received() = success("RECEIVED", 100)
    fun copied() = success("COPIED", 120)
    fun ocrLoaded() = success("OCR_LOADED", 130)
    fun ocrRan() = success("OCR_RAN", 140)
    fun parsed() = success("PARSED", 150)
    fun saved() = success("SAVED", 200)
    fun review() = success("REVIEW", 210)
    fun duplicate() = success("DUPLICATE", 220)

    fun failed(stage: String, error: Throwable? = null) {
        val exception = error?.javaClass?.simpleName
            ?.takeIf(String::isNotBlank)
            ?.let { " exception=$it" }
            .orEmpty()
        Log.d(TAG, "stage=$stage result=500$exception")
    }

    private fun success(stage: String, resultCode: Int) {
        Log.d(TAG, "stage=$stage result=$resultCode")
    }
}
