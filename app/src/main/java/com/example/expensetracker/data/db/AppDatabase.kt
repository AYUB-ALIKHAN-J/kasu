package com.example.expensetracker.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [CategoryEntity::class, TransactionEntity::class],
    version = 1,
    exportSchema = true,
)
abstract class AppDatabase : RoomDatabase() {

    abstract fun categoryDao(): CategoryDao
    abstract fun transactionDao(): TransactionDao

    companion object {
        const val OTHER_CATEGORY_ID = 1L

        private val SEED_CATEGORIES = listOf(
            CategoryEntity(id = OTHER_CATEGORY_ID, name = "Other", emoji = "📦", isSeeded = true),
            CategoryEntity(id = 2, name = "Food & Drink", emoji = "🍔", isSeeded = true),
            CategoryEntity(id = 3, name = "Transport", emoji = "🚌", isSeeded = true),
            CategoryEntity(id = 4, name = "Shopping", emoji = "🛍️", isSeeded = true),
            CategoryEntity(id = 5, name = "Health", emoji = "💊", isSeeded = true),
            CategoryEntity(id = 6, name = "Entertainment", emoji = "🎬", isSeeded = true),
            CategoryEntity(id = 7, name = "Bills", emoji = "🧾", isSeeded = true),
        )

        @Volatile private var INSTANCE: AppDatabase? = null

        fun getInstance(context: Context): AppDatabase =
            INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "expense_tracker.db",
                )
                    .addCallback(object : Callback() {
                        override fun onCreate(db: SupportSQLiteDatabase) {
                            super.onCreate(db)
                            SEED_CATEGORIES.forEach { cat ->
                                db.execSQL(
                                    "INSERT OR IGNORE INTO categories(id, name, emoji, is_seeded) VALUES(?,?,?,?)",
                                    arrayOf<Any>(cat.id, cat.name, cat.emoji, if (cat.isSeeded) 1 else 0),
                                )
                            }
                        }
                    })
                    .build()
                    .also { INSTANCE = it }
            }
    }
}
