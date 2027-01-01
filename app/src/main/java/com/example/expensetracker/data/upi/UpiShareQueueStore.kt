package com.example.expensetracker.data.upi

import android.content.Context
import android.net.Uri
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.example.expensetracker.data.db.AppDatabase
import com.example.expensetracker.data.db.UpiShareQueueEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File

private val Context.upiShareQueueStore by preferencesDataStore(name = "upi_share_queue")

enum class UpiShareQueueStatus {
    QUEUED,
    PROCESSING,
    NEEDS_REVIEW,
    SAVED,
    DUPLICATE,
    FAILED,
}

data class UpiShareQueueItem(
    val id: String,
    val status: UpiShareQueueStatus,
    val source: UpiSource,
    val imagePath: String? = null,
    val stage: String = "SHARE_RECEIVED",
    val resultCode: Int = 0,
    val amountPaise: Long? = null,
    val payee: String? = null,
    val note: String? = null,
    val timestampMillis: Long? = null,
    val accountLastFourDigits: String? = null,
    val reference: String? = null,
    val kind: String? = null,
    val existingTransactionId: Long? = null,
    val dedupKey: String? = null,
    val reviewReasons: List<String> = emptyList(),
    val paymentStatus: UpiPaymentStatus? = null,
)

class UpiShareQueueStore(context: Context) {
    private val appContext = context.applicationContext
    private val legacyDataStore = appContext.upiShareQueueStore
    private val dao = AppDatabase.getInstance(appContext).upiShareQueueDao()
    private val migrationMutex = Mutex()

    val items: Flow<List<UpiShareQueueItem>> = flow {
        migrateLegacyItemsIfNeeded()
        emitAll(dao.observeAll().map { rows -> rows.map { row -> row.toQueueItem() } })
    }

    suspend fun enqueue(item: UpiShareQueueItem) = update(item)

    suspend fun update(item: UpiShareQueueItem) {
        migrateLegacyItemsIfNeeded()
        dao.upsert(item.toEntity())
    }

    suspend fun updateIfActive(
        id: String,
        transform: (UpiShareQueueItem) -> UpiShareQueueItem,
    ): Boolean {
        migrateLegacyItemsIfNeeded()
        return dao.updateIfActive(id) { row -> transform(row.toQueueItem()).toEntity() }
    }

    suspend fun failIfActive(id: String, stage: String, resultCode: Int): Boolean =
        updateIfActive(id) { item ->
            item.copy(
                status = UpiShareQueueStatus.FAILED,
                stage = stage,
                resultCode = resultCode,
            )
        }

    suspend fun attachImagePath(id: String, imagePath: String) {
        migrateLegacyItemsIfNeeded()
        IMAGE_REPLACEMENT_MUTEX.withLock {
            val file = File(imagePath)
            val imageHash = UpiShareImageHash.calculate(file)
            val current = dao.get(id)?.toQueueItem() ?: return
            val queueItems = dao.observeAll().first().map { it.toQueueItem() }
            val replacedIds = UpiShareQueuePolicy.duplicatePendingImageIds(queueItems, id, imageHash)
            val replacedFiles = replacedIds.mapNotNull { duplicateId ->
                dao.get(duplicateId)?.imagePath?.takeIf { it != imagePath }
            }
            dao.upsert(current.copy(imagePath = imagePath, dedupKey = imageHash).toEntity())
            replacedIds.forEach { duplicateId -> dao.delete(duplicateId) }
            replacedFiles.forEach(UpiShareQueueFileCleaner::deleteScreenshot)
        }
    }

    suspend fun retryFailed(id: String): Boolean {
        migrateLegacyItemsIfNeeded()
        val item = dao.get(id)?.toQueueItem() ?: return false
        if (item.status != UpiShareQueueStatus.FAILED || item.imagePath?.let(::File)?.isFile != true) return false
        val updated = dao.updateIfStatus(id, UpiShareQueueStatus.FAILED.name) { row ->
            row.copy(
                status = UpiShareQueueStatus.QUEUED.name,
                stage = "SHARE_RECEIVED",
                resultCode = 100,
                amountPaise = null,
                payee = null,
                note = null,
                timestampMillis = null,
                accountLastFourDigits = null,
                reference = null,
                kind = null,
                existingTransactionId = null,
                reviewReasons = "",
                paymentStatus = null,
            )
        }
        if (updated) {
            val workManager = WorkManager.getInstance(appContext)
            val timeoutRequest = OneTimeWorkRequestBuilder<UpiShareTimeoutWorker>()
                .setInputData(workDataOf(UpiShareTimeoutWorker.KEY_QUEUE_ID to id))
                .setInitialDelay(UpiShareTimeoutPolicy.TIMEOUT_MILLIS, java.util.concurrent.TimeUnit.MILLISECONDS)
                .build()
            workManager.enqueueUniqueWork(
                UpiShareTimeoutWorker.uniqueWorkName(id),
                ExistingWorkPolicy.REPLACE,
                timeoutRequest,
            )
            val request = OneTimeWorkRequestBuilder<UpiShareWorker>()
                .setInputData(workDataOf(UpiShareWorker.KEY_QUEUE_ID to id))
                .addTag("upi-share-$id")
                .build()
            workManager.enqueueUniqueWork("upi-share-retry-$id", ExistingWorkPolicy.REPLACE, request)
        }
        return updated
    }

    suspend fun expireAutoSaved(id: String) {
        migrateLegacyItemsIfNeeded()
        val item = dao.get(id)?.toQueueItem() ?: return
        if (UpiShareQueuePolicy.shouldExpireAutoSaved(item, System.currentTimeMillis())) dismiss(id)
    }

    suspend fun isActive(id: String): Boolean {
        val status = get(id)?.status
        return status == UpiShareQueueStatus.QUEUED || status == UpiShareQueueStatus.PROCESSING
    }

    suspend fun dismiss(id: String) {
        migrateLegacyItemsIfNeeded()
        val item = dao.get(id)?.toQueueItem()
        if (item == null) {
            dao.delete(id)
        } else {
            UpiShareQueuePolicy.dismiss(item) { queueId -> dao.delete(queueId) }
        }
    }

    suspend fun get(id: String): UpiShareQueueItem? {
        migrateLegacyItemsIfNeeded()
        return dao.get(id)?.toQueueItem()
    }

    private suspend fun migrateLegacyItemsIfNeeded() {
        migrationMutex.withLock {
            val preferences = legacyDataStore.data.first()
            if (preferences[LEGACY_MIGRATED_KEY] == true) return

            val legacyItems = preferences.asMap().mapNotNull { (key, value) ->
                if (!key.name.startsWith(KEY_PREFIX) || value !is String) null else decode(value)
        }
            dao.upsertAll(legacyItems.map { it.toEntity() })
            legacyDataStore.edit { current ->
                current.asMap().keys
                    .filter { it.name.startsWith(KEY_PREFIX) }
                    .forEach { current.remove(stringPreferencesKey(it.name)) }
                current[LEGACY_MIGRATED_KEY] = true
            }
            }
    }

    private fun decode(value: String): UpiShareQueueItem? {
        val fields = value.split('|')
        if (fields.size !in 14..17) return null
        val decoded = fields.map(Uri::decode)
        val status = runCatching { UpiShareQueueStatus.valueOf(decoded[1]) }.getOrNull() ?: return null
        val source = runCatching { UpiSource.valueOf(decoded[2]) }.getOrDefault(UpiSource.OTHER_UPI)
        return UpiShareQueueItem(
            id = decoded[0],
            status = status,
            source = source,
            imagePath = decoded[3].takeIf(String::isNotBlank),
            stage = decoded[4],
            resultCode = decoded[5].toIntOrNull() ?: 0,
            amountPaise = decoded[6].toLongOrNull(),
            payee = decoded[7].takeIf(String::isNotBlank),
            note = decoded[8].takeIf(String::isNotBlank),
            timestampMillis = decoded[9].toLongOrNull(),
            accountLastFourDigits = decoded[10].takeIf(String::isNotBlank),
            reference = decoded[11].takeIf(String::isNotBlank),
            kind = decoded[12].takeIf(String::isNotBlank),
            existingTransactionId = decoded[13].toLongOrNull(),
            dedupKey = decoded.getOrNull(14)?.takeIf(String::isNotBlank),
            reviewReasons = decoded.getOrNull(15)?.takeIf(String::isNotBlank)
                ?.split(',')
                .orEmpty(),
            paymentStatus = decoded.getOrNull(16)?.let { value ->
                runCatching { UpiPaymentStatus.valueOf(value) }.getOrNull()
            },
        )
    }

    private fun UpiShareQueueItem.toEntity() = UpiShareQueueEntity(
        id = id,
        status = status.name,
        source = source.name,
        imagePath = imagePath,
        stage = stage,
        resultCode = resultCode,
        amountPaise = amountPaise,
        payee = payee,
        note = note,
        timestampMillis = timestampMillis,
        accountLastFourDigits = accountLastFourDigits,
        reference = reference,
        kind = kind,
        existingTransactionId = existingTransactionId,
        dedupKey = dedupKey,
        reviewReasons = reviewReasons.joinToString("\n"),
        paymentStatus = paymentStatus?.name,
    )

    private fun UpiShareQueueEntity.toQueueItem() = UpiShareQueueItem(
        id = id,
        status = UpiShareQueueStatus.valueOf(status),
        source = runCatching { UpiSource.valueOf(source) }.getOrDefault(UpiSource.OTHER_UPI),
        imagePath = imagePath,
        stage = stage,
        resultCode = resultCode,
        amountPaise = amountPaise,
        payee = payee,
        note = note,
        timestampMillis = timestampMillis,
        accountLastFourDigits = accountLastFourDigits,
        reference = reference,
        kind = kind,
        existingTransactionId = existingTransactionId,
        dedupKey = dedupKey,
        reviewReasons = reviewReasons.lineSequence().filter(String::isNotBlank).toList(),
        paymentStatus = paymentStatus?.let { value -> runCatching { UpiPaymentStatus.valueOf(value) }.getOrNull() },
    )

    private companion object {
        const val KEY_PREFIX = "upi_share_"
        val LEGACY_MIGRATED_KEY = booleanPreferencesKey("upi_share_queue_migrated_to_room")
        val IMAGE_REPLACEMENT_MUTEX = Mutex()
    }
}
