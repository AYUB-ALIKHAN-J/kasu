package com.example.expensetracker.data.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "payee_category",
    foreignKeys = [
        ForeignKey(
            entity = CategoryEntity::class,
            parentColumns = ["id"],
            childColumns = ["category_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("category_id")],
)
data class PayeeCategoryEntity(
    @PrimaryKey
    @ColumnInfo(name = "normalized_payee_name")
    val normalizedPayeeName: String,
    @ColumnInfo(name = "category_id") val categoryId: Long,
    @ColumnInfo(name = "updated_at_millis") val updatedAtMillis: Long,
)