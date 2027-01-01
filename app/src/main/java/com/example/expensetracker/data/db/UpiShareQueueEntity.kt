package com.example.expensetracker.data.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "upi_share_queue")
data class UpiShareQueueEntity(
    @PrimaryKey val id: String,
    val status: String,
    val source: String,
    @ColumnInfo(name = "image_path") val imagePath: String?,
    val stage: String,
    @ColumnInfo(name = "result_code") val resultCode: Int,
    @ColumnInfo(name = "amount_paise") val amountPaise: Long?,
    val payee: String?,
    val note: String?,
    @ColumnInfo(name = "timestamp_millis") val timestampMillis: Long?,
    @ColumnInfo(name = "account_last_four_digits") val accountLastFourDigits: String?,
    val reference: String?,
    val kind: String?,
    @ColumnInfo(name = "existing_transaction_id") val existingTransactionId: Long?,
    @ColumnInfo(name = "dedup_key") val dedupKey: String?,
    @ColumnInfo(name = "review_reasons") val reviewReasons: String,
    @ColumnInfo(name = "payment_status") val paymentStatus: String?,
)
