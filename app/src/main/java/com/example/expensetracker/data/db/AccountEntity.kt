package com.example.expensetracker.data.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "accounts")
data class AccountEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val type: String,
    @ColumnInfo(name = "opening_balance_paise") val openingBalancePaise: Long,
    @ColumnInfo(name = "last_four_digits") val lastFourDigits: String? = null,
    @ColumnInfo(name = "allow_negative") val allowNegative: Boolean,
    @ColumnInfo(name = "created_at_millis") val createdAtMillis: Long,
)