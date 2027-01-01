package com.example.expensetracker

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.lifecycleScope
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.ExistingWorkPolicy
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.example.expensetracker.data.upi.SharePipelineTrace
import com.example.expensetracker.data.upi.UpiShareQueueItem
import com.example.expensetracker.data.upi.UpiShareQueueStatus
import com.example.expensetracker.data.upi.UpiShareQueueStore
import com.example.expensetracker.data.upi.UpiShareWorker
import com.example.expensetracker.data.upi.UpiShareTimeoutPolicy
import com.example.expensetracker.data.upi.UpiShareTimeoutWorker
import com.example.expensetracker.data.upi.UpiSource
import com.example.expensetracker.data.upi.UpiImageProcessor
import com.example.expensetracker.ui.upi.IncomingUpiShare
import com.example.expensetracker.ui.upi.toIncomingUpiShare
import com.example.expensetracker.ui.ExpenseTrackerApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.util.concurrent.TimeUnit

class MainActivity : ComponentActivity() {

    private val container by lazy { AppContainer(applicationContext) }
    private val incomingShare = MutableStateFlow<IncomingUpiShare?>(null)
    private val incomingShareState = incomingShare.asStateFlow()
    private var nextShareId = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        nextShareId = savedInstanceState?.getLong(KEY_NEXT_SHARE_ID) ?: System.currentTimeMillis()
        val incoming = intent.toIncomingUpiShare(nextShareId, contentResolver)
        if (incoming?.imageUri != null) {
            enqueueImageShare(incoming.imageUri)
        } else {
            incomingShare.value = incoming
        }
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
        val incoming = intent.toIncomingUpiShare(nextShareId, contentResolver)
        if (incoming?.imageUri != null) {
            enqueueImageShare(incoming.imageUri)
        } else {
            incomingShare.value = incoming
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putLong(KEY_NEXT_SHARE_ID, nextShareId)
        super.onSaveInstanceState(outState)
    }

    private fun clearIncomingShare(id: Long) {
        if (incomingShare.value?.id == id) incomingShare.value = null
    }

    private fun enqueueImageShare(imageUri: android.net.Uri) {
        lifecycleScope.launch(Dispatchers.IO) {
            val queueStore = UpiShareQueueStore(applicationContext)
            val queueId = nextShareId.toString()
            SharePipelineTrace.log("SHARE_RECEIVED", 100)
            val queued = UpiShareQueueItem(
                id = queueId,
                status = UpiShareQueueStatus.QUEUED,
                source = UpiSource.OTHER_UPI,
                stage = "SHARE_RECEIVED",
                resultCode = 100,
            )
            var copied: File? = null
            try {
                queueStore.enqueue(queued)
                val timeoutRequest = OneTimeWorkRequestBuilder<UpiShareTimeoutWorker>()
                    .setInputData(workDataOf(UpiShareTimeoutWorker.KEY_QUEUE_ID to queueId))
                    .setInitialDelay(UpiShareTimeoutPolicy.TIMEOUT_MILLIS, TimeUnit.MILLISECONDS)
                    .build()
                WorkManager.getInstance(applicationContext).enqueueUniqueWork(
                    UpiShareTimeoutWorker.uniqueWorkName(queueId),
                    ExistingWorkPolicy.KEEP,
                    timeoutRequest,
                )

                try {
                    contentResolver.takePersistableUriPermission(
                        imageUri,
                        android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION,
                    )
                } catch (_: SecurityException) {
                }

                val processor = UpiImageProcessor(applicationContext, Dispatchers.IO)
                copied = withTimeoutOrNull(UpiShareTimeoutPolicy.TIMEOUT_MILLIS) {
                    processor.copyToPrivateStorage(imageUri)
                }
                if (copied == null) {
                    val failed = withContext(NonCancellable) {
                        queueStore.failIfActive(
                            queueId,
                            UpiShareTimeoutPolicy.TIMEOUT_STAGE,
                            UpiShareTimeoutPolicy.TIMEOUT_RESULT_CODE,
                        )
                    }
                    if (failed) {
                        SharePipelineTrace.log(
                            UpiShareTimeoutPolicy.TIMEOUT_STAGE,
                            UpiShareTimeoutPolicy.TIMEOUT_RESULT_CODE,
                        )
                    }
                    return@launch
                }
                queueStore.attachImagePath(queueId, copied.absolutePath)
                if (!queueStore.isActive(queueId)) return@launch
                queueStore.updateIfActive(queueId) {
                    it.copy(stage = "IMAGE_COPIED", resultCode = 120)
                }
                SharePipelineTrace.log("IMAGE_COPIED", 120)

                val request = OneTimeWorkRequestBuilder<UpiShareWorker>()
                    .setInputData(workDataOf(UpiShareWorker.KEY_QUEUE_ID to queueId))
                    .addTag("upi-share-$queueId")
                    .build()
                WorkManager.getInstance(applicationContext).enqueue(request)
                SharePipelineTrace.log("WORK_ENQUEUED", 111)
            } catch (error: kotlinx.coroutines.CancellationException) {
                val failed = withContext(NonCancellable) {
                    queueStore.failIfActive(queueId, "JOB_CANCELLED", 190)
                }
                if (failed) SharePipelineTrace.log("JOB_CANCELLED", 190)
                throw error
            } catch (error: Exception) {
                val resultCode = when (error) {
                    is SecurityException -> 204
                    is java.io.FileNotFoundException -> 205
                    is java.io.IOException -> 206
                    else -> 201
                }
                withContext(NonCancellable) {
                    queueStore.updateIfActive(queueId) {
                        it.copy(
                            status = UpiShareQueueStatus.FAILED,
                            stage = "URI_READ",
                            resultCode = resultCode,
                            imagePath = copied?.absolutePath ?: it.imagePath,
                        )
                    }
                }
                SharePipelineTrace.log("URI_READ", resultCode)
            }
        }
    }

    private companion object {
        const val KEY_NEXT_SHARE_ID = "upi_share_id"
    }
}
