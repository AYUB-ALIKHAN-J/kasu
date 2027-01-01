package com.example.expensetracker.data.db

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface UpiShareQueueDao {
    @Query("SELECT * FROM upi_share_queue ORDER BY id DESC")
    fun observeAll(): Flow<List<UpiShareQueueEntity>>

    @Query("SELECT * FROM upi_share_queue WHERE id = :id")
    suspend fun get(id: String): UpiShareQueueEntity?

    @Upsert
    suspend fun upsert(item: UpiShareQueueEntity)

    @Upsert
    suspend fun upsertAll(items: List<UpiShareQueueEntity>)

    @Query("DELETE FROM upi_share_queue WHERE id = :id")
    suspend fun delete(id: String)

    @Transaction
    suspend fun updateIfActive(
        id: String,
        transform: (UpiShareQueueEntity) -> UpiShareQueueEntity,
    ): Boolean {
        val item = get(id) ?: return false
        if (item.status != "QUEUED" && item.status != "PROCESSING") return false
        upsert(transform(item))
        return true
    }

    @Transaction
    suspend fun updateIfStatus(
        id: String,
        expectedStatus: String,
        transform: (UpiShareQueueEntity) -> UpiShareQueueEntity,
    ): Boolean {
        val item = get(id) ?: return false
        if (item.status != expectedStatus) return false
        upsert(transform(item))
        return true
    }

    @Transaction
    suspend fun attachImagePath(id: String, imagePath: String) {
        val item = get(id) ?: return
        if (item.imagePath == null) upsert(item.copy(imagePath = imagePath))
    }
}
