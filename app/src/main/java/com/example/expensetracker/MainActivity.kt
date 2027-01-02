package com.example.expensetracker

import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.os.Process
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.lifecycleScope
import com.example.expensetracker.data.upi.PaymentShareProcessor
import com.example.expensetracker.data.upi.ShareOutcome
import com.example.expensetracker.data.upi.UpiShareLog
import com.example.expensetracker.ui.ExpenseTrackerApp
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private val container by lazy { AppContainer(applicationContext) }
    private val mutableShareOutcome = MutableStateFlow<ShareOutcome?>(null)
    private val shareOutcome = mutableShareOutcome.asStateFlow()
    private var lastSharedUri: Uri? = null
    private var lastUncopiedShareId: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        handleShareIntent(intent)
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
        lifecycleScope.launch {
            container.paymentShareProcessor.recoverStaleProcessing()
            container.paymentShareProcessor.cleanupAbandonedFiles()
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleShareIntent(intent)
    }

    private fun handleShareIntent(intent: Intent?): Boolean {
        val sharedIntent = intent?.takeIf {
            it.action == Intent.ACTION_SEND && it.type?.startsWith("image/") == true
        } ?: return false

        @Suppress("DEPRECATION")
        val imageUri = sharedIntent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)
        val queueId = UUID.randomUUID().toString()
        if (imageUri == null) {
            mutableShareOutcome.value = ShareOutcome.Failed(queueId, "share_uri_unreadable", "COPIED")
            return true
        }

        UpiShareLog.received()
        if (!hasIncomingReadGrant(sharedIntent, imageUri)) {
            lastSharedUri = imageUri
            lastUncopiedShareId = queueId
            mutableShareOutcome.value = ShareOutcome.Failed(queueId, "share_permission_denied", "COPIED")
            return true
        }
        startPrivateCopyAndProcessing(imageUri)
        return true
    }

    private fun hasIncomingReadGrant(intent: Intent, uri: Uri): Boolean {
        val readGrant = Intent.FLAG_GRANT_READ_URI_PERMISSION
        return intent.flags and readGrant != 0 ||
            checkUriPermission(uri, Process.myPid(), Process.myUid(), readGrant) == PackageManager.PERMISSION_GRANTED
    }

    private fun startPrivateCopyAndProcessing(imageUri: Uri) {
        lastSharedUri = imageUri
        val queueId = UUID.randomUUID().toString()
        lastUncopiedShareId = queueId
        mutableShareOutcome.value = null
        lifecycleScope.launch {
            val outcome = container.paymentShareProcessor.process(queueId, imageUri)
            if (outcome !is ShareOutcome.Failed || outcome.failedStage != "COPIED") {
                lastUncopiedShareId = null
            }
            mutableShareOutcome.value = outcome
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
