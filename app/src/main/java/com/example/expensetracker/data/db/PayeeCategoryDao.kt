package com.example.expensetracker.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query

@Dao
interface PayeeCategoryDao {
    @Query("SELECT category_id FROM payee_category WHERE normalized_payee_name = :normalizedPayeeName")
    suspend fun getCategoryId(normalizedPayeeName: String): Long?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun remember(entity: PayeeCategoryEntity)
}