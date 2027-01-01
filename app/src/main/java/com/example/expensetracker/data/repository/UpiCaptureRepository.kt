package com.example.expensetracker.data.repository

import androidx.room.withTransaction
import com.example.expensetracker.data.db.AppDatabase
import com.example.expensetracker.data.db.PayeeCategoryEntity
import com.example.expensetracker.data.db.TransactionEntity
import com.example.expensetracker.data.model.Transaction
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext

sealed interface UpiSaveResult {
    data class Saved(val transactionId: Long) : UpiSaveResult
    data object AlreadyAdded : UpiSaveResult
}

class UpiCaptureRepository(
    private val database: AppDatabase,
    private val ioDispatcher: CoroutineDispatcher,
    private val nowMillis: () -> Long = System::currentTimeMillis,
) {
    suspend fun rememberedCategoryId(payee: String): Long? = withContext(ioDispatcher) {
        normalizePayeeName(payee).takeIf(String::isNotBlank)?.let { normalized ->
            database.payeeCategoryDao().getCategoryId(normalized)
        }
    }

    suspend fun isAlreadyAdded(reference: String?): Boolean = withContext(ioDispatcher) {
        val normalizedReference = reference?.trim()?.takeIf(String::isNotEmpty) ?: return@withContext false
        database.transactionDao().hasUpiReference(normalizedReference)
    }

    suspend fun existingId(reference: String?): Long? = withContext(ioDispatcher) {
        val normalizedReference = reference?.trim()?.takeIf(String::isNotEmpty) ?: return@withContext null
        database.transactionDao().getIdByUpiReference(normalizedReference)
    }

    suspend fun isDedupKeyAlreadyAdded(dedupKey: String?): Boolean = withContext(ioDispatcher) {
        val normalizedKey = dedupKey?.trim()?.takeIf(String::isNotEmpty) ?: return@withContext false
        database.transactionDao().hasDedupKey(normalizedKey)
    }

    suspend fun existingIdByDedupKey(dedupKey: String?): Long? = withContext(ioDispatcher) {
        val normalizedKey = dedupKey?.trim()?.takeIf(String::isNotEmpty) ?: return@withContext null
        database.transactionDao().getIdByDedupKey(normalizedKey)
    }

    suspend fun save(transaction: Transaction): UpiSaveResult = withContext(ioDispatcher) {
        database.withTransaction {
            val entity = TransactionEntity(
                id = 0L,
                amountCents = transaction.amountCents,
                note = transaction.note,
                categoryId = transaction.categoryId,
                accountId = transaction.accountId,
                kind = transaction.kind.name,
                transferToAccountId = null,
                upiReference = transaction.upiReference?.trim()?.takeIf(String::isNotEmpty),
                dedupKey = transaction.dedupKey?.trim()?.takeIf(String::isNotEmpty),
                source = transaction.source?.name,
                payee = transaction.payee?.trim()?.takeIf(String::isNotEmpty),
                utcDay = transaction.utcDay,
                utcMonth = transaction.utcMonth,
                utcYear = transaction.utcYear,
                localTimestampMs = transaction.localTimestampMs,
            )
            val id = database.transactionDao().insertFromUpi(entity)
            if (id == -1L) {
                UpiSaveResult.AlreadyAdded
            } else {
                val normalizedPayee = transaction.payee?.let(::normalizePayeeName)
                    ?.takeIf(String::isNotBlank)
                if (normalizedPayee != null) {
                    database.payeeCategoryDao().remember(
                        PayeeCategoryEntity(
                            normalizedPayeeName = normalizedPayee,
                            categoryId = transaction.categoryId,
                            updatedAtMillis = nowMillis(),
                        ),
                    )
                }
                UpiSaveResult.Saved(id)
            }
        }
    }
}