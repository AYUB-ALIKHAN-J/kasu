package com.example.expensetracker.data.upi

import android.util.Log

object SharePipelineTrace {
    private const val TAG = "ExpenseShare"

    fun log(stage: String, resultCode: Int) {
        Log.i(TAG, "$stage:$resultCode")
    }
}
