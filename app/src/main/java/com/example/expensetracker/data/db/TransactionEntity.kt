package com.example.expensetracker.data.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.example.expensetracker.data.db.AppDatabase.Companion.OTHER_CATEGORY_ID
import com.example.expensetracker.data.db.AppDatabase.Companion.DEFAULT_CASH_ACCOUNT_ID

@Entity(
    tableName = "transactions",
    foreignKeys = [
        ForeignKey(
            entity = CategoryEntity::class,
            parentColumns = ["id"],
            childColumns = ["category_id"],
            onDelete = ForeignKey.SET_DEFAULT,
        ),
        ForeignKey(
            entity = AccountEntity::class,
            parentColumns = ["id"],
            childColumns = ["account_id"],
            onDelete = ForeignKey.RESTRICT,
        ),
        ForeignKey(
            entity = AccountEntity::class,
            parentColumns = ["id"],
            childColumns = ["transfer_to_account_id"],
            onDelete = ForeignKey.RESTRICT,
        ),
    ],
    indices = [
        Index("category_id"),
        Index("account_id"),
        Index("transfer_to_account_id"),
        Index(value = ["upi_reference"], unique = true),
        Index(value = ["dedup_key"], unique = true),
    ],
)
data class TransactionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "amount_cents") val amountCents: Long,
    val note: String,
    @ColumnInfo(name = "category_id", defaultValue = OTHER_CATEGORY_ID.toString())
    val categoryId: Long = OTHER_CATEGORY_ID,
    @ColumnInfo(name = "account_id") val accountId: Long = DEFAULT_CASH_ACCOUNT_ID,
    @ColumnInfo(name = "kind", defaultValue = "EXPENSE") val kind: String = "EXPENSE",
    @ColumnInfo(name = "transfer_to_account_id") val transferToAccountId: Long? = null,
    @ColumnInfo(name = "upi_reference", defaultValue = "NULL") val upiReference: String? = null,
    @ColumnInfo(name = "dedup_key", defaultValue = "NULL") val dedupKey: String? = null,
    @ColumnInfo(name = "source", defaultValue = "NULL") val source: String? = null,
    @ColumnInfo(name = "payee", defaultValue = "NULL") val payee: String? = null,
    @ColumnInfo(name = "utc_day") val utcDay: Int,
    @ColumnInfo(name = "utc_month") val utcMonth: Int,
    @ColumnInfo(name = "utc_year") val utcYear: Int,
    @ColumnInfo(name = "local_timestamp_ms") val localTimestampMs: Long,
)
