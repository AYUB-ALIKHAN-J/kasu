package com.example.expensetracker.data.model

data class Category(
    val id: Long,
    val name: String,
    val emoji: String,
    val isSeeded: Boolean,
)
