package com.example.expensetracker

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.lifecycleScope
import com.example.expensetracker.data.upi.PaymentShareProcessor
import com.example.expensetracker.data.upi.ShareOutcome
import com.example.expensetracker.data.upi.SharedImageImporter
import com.example.expensetracker.data.upi.UpiShareLog
import com.example.expensetracker.ui.ExpenseTrackerApp
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private val container by lazy { AppContainer(applicationContext) }
    private val imageImporter by lazy { SharedImageImporter(contentResolver, filesDir) }
    private val mutableShareOutcome = MutableStateFlow<ShareOutcome?>(null)
    private val shareOutcome = mutableShareOutcome.asStateFlow()
    private var lastSharedUri: Uri? = null
    private var lastUncopiedShareId: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val isIncomingImage = handleShareIntent(intent)
        enableEdgeToEdge()
        setContent {
            ExpenseTrackerApp(
                window = window,
                container = container,
                shareOutcome = shareOutcome,
                onRetryShare = ::retryShare,
                onDismissShare = { mutableShareOutcome.value = null },
            )
        }
        if (!isIncomingImage) {
            lifecycleScope.launch { container.paymentShareProcessor.recoverStaleProcessing() }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleShareIntent(intent)
    }

    private fun handleShareIntent(intent: Intent?): Boolean {
        val imageUri = intent?.takeIf {
            it.action == Intent.ACTION_SEND && it.type?.startsWith("image/") == true
        }?.let { sharedIntent ->
            @Suppress("DEPRECATION")
            sharedIntent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)
        } ?: return false

        UpiShareLog.received()
        startPrivateCopyAndProcessing(imageUri)
        return true
    }

    private fun startPrivateCopyAndProcessing(imageUri: Uri) {
        lastSharedUri = imageUri
        val queueId = UUID.randomUUID().toString()
        lastUncopiedShareId = queueId
        val startedAt = SystemClock.elapsedRealtime()
        mutableShareOutcome.value = null
        lifecycleScope.launch {
            try {
                val privateImage = imageImporter.copy(imageUri, queueId)
                UpiShareLog.copied()
                lastUncopiedShareId = null
                val remaining = PaymentShareProcessor.SHARE_TIMEOUT_MILLIS -
                    (SystemClock.elapsedRealtime() - startedAt)
                mutableShareOutcome.value = container.paymentShareProcessor.processCopied(
                    queueId,
                    privateImage,
                    remaining,
                )
            } catch (error: TimeoutCancellationException) {
                UpiShareLog.failed("COPIED", error)
                mutableShareOutcome.value = ShareOutcome.Failed(queueId, "timeout", "COPIED")
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                UpiShareLog.failed("COPIED", error)
                mutableShareOutcome.value = ShareOutcome.Failed(queueId, "share_uri_unreadable", "COPIED")
            }
        }
    }

    private fun retryShare(queueId: String) {
        if (queueId == lastUncopiedShareId && lastSharedUri != null) {
            startPrivateCopyAndProcessing(lastSharedUri!!)
            return
        }
        mutableShareOutcome.value = null
        lifecycleScope.launch {
            mutableShareOutcome.value = container.paymentShareProcessor.retry(queueId)
        }
    }
}
