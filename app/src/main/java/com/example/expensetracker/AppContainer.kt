package com.example.expensetracker

import android.content.Context
import com.example.expensetracker.data.db.AppDatabase
import com.example.expensetracker.data.prefs.ThemePreference
import com.example.expensetracker.data.repository.CategoryRepository
import com.example.expensetracker.data.repository.TransactionRepository

class AppContainer(context: Context) {
    private val db = AppDatabase.getInstance(context)
    val categoryRepository = CategoryRepository(db.categoryDao())
    val transactionRepository = TransactionRepository(db.transactionDao())
    val themePreference = ThemePreference(context)
}
