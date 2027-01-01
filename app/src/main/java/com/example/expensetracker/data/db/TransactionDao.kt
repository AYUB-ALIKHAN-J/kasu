package com.example.expensetracker.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

data class TransactionWithCategory(
    val id: Long,
    val amountCents: Long,
    val note: String,
    val categoryId: Long,
    val accountId: Long,
    val kind: String,
    val transferToAccountId: Long?,
    val upiReference: String?,
    val dedupKey: String?,
    val source: String?,
    val payee: String?,
    val categoryName: String,
    val categoryEmoji: String,
    val utcDay: Int,
    val utcMonth: Int,
    val utcYear: Int,
    val localTimestampMs: Long,
)

@Dao
interface TransactionDao {
    @Query(
        """
        SELECT t.id, t.amount_cents AS amountCents, t.note,
               t.category_id AS categoryId,
             t.account_id AS accountId, t.kind AS kind,
             t.transfer_to_account_id AS transferToAccountId,
               t.upi_reference AS upiReference, t.dedup_key AS dedupKey,
               t.source AS source, t.payee AS payee,
               c.name AS categoryName, c.emoji AS categoryEmoji,
               t.utc_day AS utcDay, t.utc_month AS utcMonth, t.utc_year AS utcYear,
               t.local_timestamp_ms AS localTimestampMs
        FROM transactions t
        INNER JOIN categories c ON c.id = t.category_id
        ORDER BY t.local_timestamp_ms DESC
        """
    )
    fun observeAll(): Flow<List<TransactionWithCategory>>

    @Query(
        """
        SELECT t.id, t.amount_cents AS amountCents, t.note,
               t.category_id AS categoryId,
             t.account_id AS accountId, t.kind AS kind,
             t.transfer_to_account_id AS transferToAccountId,
               t.upi_reference AS upiReference, t.dedup_key AS dedupKey,
               t.source AS source, t.payee AS payee,
               c.name AS categoryName, c.emoji AS categoryEmoji,
               t.utc_day AS utcDay, t.utc_month AS utcMonth, t.utc_year AS utcYear,
               t.local_timestamp_ms AS localTimestampMs
        FROM transactions t
        INNER JOIN categories c ON c.id = t.category_id
        WHERE t.id = :id
        """
    )
    suspend fun getById(id: Long): TransactionWithCategory?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(transaction: TransactionEntity): Long

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertFromUpi(transaction: TransactionEntity): Long

    @Query("SELECT EXISTS(SELECT 1 FROM transactions WHERE upi_reference = :reference)")
    suspend fun hasUpiReference(reference: String): Boolean

    @Query("SELECT id FROM transactions WHERE upi_reference = :reference LIMIT 1")
    suspend fun getIdByUpiReference(reference: String): Long?

    @Query("SELECT EXISTS(SELECT 1 FROM transactions WHERE dedup_key = :dedupKey)")
    suspend fun hasDedupKey(dedupKey: String): Boolean

    @Query("SELECT id FROM transactions WHERE dedup_key = :dedupKey LIMIT 1")
    suspend fun getIdByDedupKey(dedupKey: String): Long?

    @Update
    suspend fun update(transaction: TransactionEntity)

    @Query("DELETE FROM transactions WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("SELECT SUM(ABS(amount_cents)) FROM transactions WHERE kind = 'EXPENSE' AND utc_year = :year AND utc_month = :month")
    fun observeMonthTotal(year: Int, month: Int): Flow<Long?>

    @Query("SELECT SUM(ABS(amount_cents)) FROM transactions WHERE kind = 'INCOME' AND utc_year = :year AND utc_month = :month")
    fun observeMonthIncomeTotal(year: Int, month: Int): Flow<Long?>
}
