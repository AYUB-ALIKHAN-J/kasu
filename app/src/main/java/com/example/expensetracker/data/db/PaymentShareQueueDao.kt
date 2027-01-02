package com.example.expensetracker.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface PaymentShareQueueDao {
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(item: PaymentShareQueueEntity)

    @Update
    suspend fun update(item: PaymentShareQueueEntity)

    @Query("SELECT * FROM payment_share_queue WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): PaymentShareQueueEntity?

    @Query("SELECT * FROM payment_share_queue WHERE status = 'REVIEW' ORDER BY created_at_millis DESC")
    fun observeReviewItems(): Flow<List<PaymentShareQueueEntity>>

    @Query("SELECT image_path FROM payment_share_queue WHERE status IN ('PROCESSING', 'REVIEW', 'FAILED') AND image_path IS NOT NULL")
    suspend fun getRetainedImagePaths(): List<String>

    @Query("SELECT * FROM payment_share_queue WHERE status = 'PROCESSING' AND updated_at_millis <= :cutoffMillis")
    suspend fun getStaleProcessing(cutoffMillis: Long): List<PaymentShareQueueEntity>

    @Query("DELETE FROM payment_share_queue WHERE id = :id")
    suspend fun deleteById(id: String)
}
