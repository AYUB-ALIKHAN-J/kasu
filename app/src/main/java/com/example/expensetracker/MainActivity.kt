package com.example.expensetracker

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.example.expensetracker.ui.upi.IncomingUpiShare
import com.example.expensetracker.ui.upi.toIncomingUpiShare
import com.example.expensetracker.ui.ExpenseTrackerApp
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

class MainActivity : ComponentActivity() {

    private val container by lazy { AppContainer(applicationContext) }
    private val incomingShare = MutableStateFlow<IncomingUpiShare?>(null)
    private val incomingShareState = incomingShare.asStateFlow()
    private var nextShareId = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        nextShareId = savedInstanceState?.getLong(KEY_NEXT_SHARE_ID) ?: System.currentTimeMillis()
        incomingShare.value = intent.toIncomingUpiShare(nextShareId, contentResolver)
        setContent {
            ExpenseTrackerApp(
                window = window,
                container = container,
                incomingShare = incomingShareState,
                onShareHandled = ::clearIncomingShare,
            )
        }
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        nextShareId++
        incomingShare.value = intent.toIncomingUpiShare(nextShareId, contentResolver)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putLong(KEY_NEXT_SHARE_ID, nextShareId)
        super.onSaveInstanceState(outState)
    }

    private fun clearIncomingShare(id: Long) {
        if (incomingShare.value?.id == id) incomingShare.value = null
    }

    private companion object {
        const val KEY_NEXT_SHARE_ID = "upi_share_id"
    }
}
