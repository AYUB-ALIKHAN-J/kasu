package com.example.expensetracker.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface AccountDao {
    @Query("SELECT * FROM accounts ORDER BY created_at_millis, id")
    fun observeAll(): Flow<List<AccountEntity>>

    @Query("SELECT * FROM accounts WHERE id = :id")
    suspend fun getById(id: Long): AccountEntity?

    @Insert
    suspend fun insert(account: AccountEntity): Long

    @Update
    suspend fun update(account: AccountEntity)

    @Query("DELETE FROM accounts WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("SELECT COUNT(*) FROM transactions WHERE account_id = :id OR transfer_to_account_id = :id")
    suspend fun countTransactions(id: Long): Int

    @Query("SELECT COUNT(*) FROM accounts")
    suspend fun countAccounts(): Int

    @Transaction
    suspend fun deleteIfUnused(id: Long): Boolean {
        if (getById(id) == null || countTransactions(id) > 0 || countAccounts() <= 1) return false
        deleteById(id)
        return true
    }
}