package com.example.expensetracker.data.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "payment_share_queue",
    indices = [Index("status"), Index("dedup_key")],
)
data class PaymentShareQueueEntity(
    @PrimaryKey val id: String,
    val status: String,
    @ColumnInfo(name = "image_path") val imagePath: String?,
    val app: String? = null,
    val kind: String? = null,
    val direction: String? = null,
    @ColumnInfo(name = "amount_major") val amountMajor: Double? = null,
    val party: String? = null,
    @ColumnInfo(name = "banking_name") val bankingName: String? = null,
    @ColumnInfo(name = "counterparty_bank") val counterpartyBank: String? = null,
    val account: String? = null,
    val note: String? = null,
    val datetime: String? = null,
    @ColumnInfo(name = "phonepe_tx_id") val phonepeTxId: String? = null,
    @ColumnInfo(name = "gpay_tx_id") val gpayTxId: String? = null,
    @ColumnInfo(name = "raw_gpay_tx_id") val rawGpayTxId: String? = null,
    val utr: String? = null,
    @ColumnInfo(name = "dedup_key") val dedupKey: String? = null,
    @ColumnInfo(name = "needs_review") val needsReview: Boolean = false,
    @ColumnInfo(name = "review_reasons") val reviewReasons: String = "",
    @ColumnInfo(name = "selected_account_id") val selectedAccountId: Long? = null,
    @ColumnInfo(name = "selected_category_id") val selectedCategoryId: Long? = null,
    @ColumnInfo(name = "transaction_id") val transactionId: Long? = null,
    @ColumnInfo(name = "failure_code") val failureCode: String? = null,
    @ColumnInfo(name = "created_at_millis") val createdAtMillis: Long,
    @ColumnInfo(name = "updated_at_millis") val updatedAtMillis: Long,
)
