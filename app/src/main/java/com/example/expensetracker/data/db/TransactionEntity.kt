package com.example.expensetracker.data.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.example.expensetracker.data.db.AppDatabase.Companion.OTHER_CATEGORY_ID

@Entity(
    tableName = "transactions",
    foreignKeys = [
        ForeignKey(
            entity = CategoryEntity::class,
            parentColumns = ["id"],
            childColumns = ["category_id"],
            onDelete = ForeignKey.SET_DEFAULT,
        ),
    ],
    indices = [Index("category_id")],
)
data class TransactionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "amount_cents") val amountCents: Long,
    val note: String,
    @ColumnInfo(name = "category_id", defaultValue = OTHER_CATEGORY_ID.toString())
    val categoryId: Long = OTHER_CATEGORY_ID,
    @ColumnInfo(name = "utc_day") val utcDay: Int,
    @ColumnInfo(name = "utc_month") val utcMonth: Int,
    @ColumnInfo(name = "utc_year") val utcYear: Int,
    @ColumnInfo(name = "local_timestamp_ms") val localTimestampMs: Long,
)
