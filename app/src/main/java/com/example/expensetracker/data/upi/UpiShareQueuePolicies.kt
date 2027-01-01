package com.example.expensetracker.data.upi

import java.io.File
import java.security.MessageDigest

internal object UpiShareImageHash {
    fun calculate(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString(separator = "") { byte -> "%02x".format(byte.toInt() and 0xff) }
    }
}

internal object UpiShareQueuePolicy {
    const val AUTO_SAVE_UNDO_MILLIS = 5 * 60_000L

    fun selectDuplicateTransactionId(referenceId: Long?, dedupKeyId: Long?): Long? = referenceId ?: dedupKeyId

    fun duplicatePendingImageIds(
        items: List<UpiShareQueueItem>,
        newItemId: String,
        imageHash: String,
    ): List<String> = items.asSequence()
        .filter { it.id != newItemId && it.dedupKey == imageHash }
        .filter { it.status in IMAGE_PENDING_STATUSES }
        .map(UpiShareQueueItem::id)
        .toList()

    fun replacePendingImage(items: List<UpiShareQueueItem>, newItem: UpiShareQueueItem): List<UpiShareQueueItem> {
        val replacedIds = duplicatePendingImageIds(items, newItem.id, newItem.dedupKey.orEmpty())
        return items.filterNot { it.id in replacedIds } + newItem
    }

    fun isUndoAvailable(item: UpiShareQueueItem, nowMillis: Long): Boolean {
        if (item.status != UpiShareQueueStatus.SAVED || item.existingTransactionId == null) return false
        val savedAt = item.timestampMillis ?: return false
        return nowMillis >= savedAt && nowMillis - savedAt < AUTO_SAVE_UNDO_MILLIS
    }

    fun shouldAutoRemoveReview(item: UpiShareQueueItem, savedReferences: Set<String>): Boolean =
        item.status == UpiShareQueueStatus.NEEDS_REVIEW &&
            item.reference?.trim()?.takeIf(String::isNotBlank)?.let(savedReferences::contains) == true

    fun visibleItemsAfterSavingReference(
        items: List<UpiShareQueueItem>,
        savedReferences: Set<String>,
    ): List<UpiShareQueueItem> = items.filterNot { item -> shouldAutoRemoveReview(item, savedReferences) }

    fun shouldExpireAutoSaved(item: UpiShareQueueItem, nowMillis: Long): Boolean =
        item.status == UpiShareQueueStatus.SAVED &&
            item.existingTransactionId != null &&
            item.timestampMillis?.let { savedAt ->
                nowMillis >= savedAt && nowMillis - savedAt >= AUTO_SAVE_UNDO_MILLIS
            } == true

    fun shouldDismissAfterManualSave(item: UpiShareQueueItem): Boolean =
        item.status == UpiShareQueueStatus.NEEDS_REVIEW

    suspend fun dismiss(item: UpiShareQueueItem?, deleteQueueRow: suspend (String) -> Unit) {
        if (item == null) return
        deleteQueueRow(item.id)
        UpiShareQueueFileCleaner.deleteScreenshot(item.imagePath)
    }

    private val IMAGE_PENDING_STATUSES = setOf(
        UpiShareQueueStatus.QUEUED,
        UpiShareQueueStatus.PROCESSING,
        UpiShareQueueStatus.NEEDS_REVIEW,
        UpiShareQueueStatus.FAILED,
    )
}

internal object UpiShareQueueFileCleaner {
    fun deleteScreenshot(path: String?) {
        path?.let(::File)?.delete()
    }
}
