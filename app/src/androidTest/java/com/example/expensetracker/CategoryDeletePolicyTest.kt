package com.example.expensetracker

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.expensetracker.data.db.AppDatabase
import com.example.expensetracker.data.db.CategoryEntity
import com.example.expensetracker.data.db.TransactionEntity
import com.example.expensetracker.data.model.Category
import com.example.expensetracker.data.repository.CategoryRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue

@RunWith(AndroidJUnit4::class)
class CategoryDeletePolicyTest {

    private lateinit var db: AppDatabase
    private lateinit var repo: CategoryRepository

    @Before
    fun setup() {
        db = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            AppDatabase::class.java,
        ).allowMainThreadQueries().build()

        // Seed the OTHER category manually (id=1)
        runBlocking {
            db.categoryDao().insert(
                CategoryEntity(id = AppDatabase.OTHER_CATEGORY_ID, name = "Other", emoji = "📦", isSeeded = true)
            )
        }
        repo = CategoryRepository(db.categoryDao())
    }

    @After
    fun teardown() = db.close()

    @Test
    fun seededCategoryCannotBeDeleted() = runBlocking {
        val seeded = Category(
            id = AppDatabase.OTHER_CATEGORY_ID,
            name = "Other",
            emoji = "📦",
            isSeeded = true,
        )
        val result = repo.delete(seeded)
        assertFalse("Seeded category should not be deletable", result)
    }

    @Test
    fun customCategoryCanBeDeleted() = runBlocking {
        val id = db.categoryDao().insert(CategoryEntity(name = "Custom", emoji = "🎯", isSeeded = false))
        val custom = Category(id = id, name = "Custom", emoji = "🎯", isSeeded = false)
        val result = repo.delete(custom)
        assertTrue("Custom category should be deletable", result)
    }

    @Test
    fun deletingCategoryRehomesTransactionsToOther() = runBlocking {
        val catId = db.categoryDao().insert(CategoryEntity(name = "Travel", emoji = "✈️", isSeeded = false))
        val txId = db.transactionDao().insert(
            TransactionEntity(
                amountCents = 5000,
                note = "Flight",
                categoryId = catId,
                utcDay = 1,
                utcMonth = 1,
                utcYear = 2024,
                localTimestampMs = System.currentTimeMillis(),
            )
        )

        // Delete the category — FK SET DEFAULT should rehome the transaction
        val cat = Category(id = catId, name = "Travel", emoji = "✈️", isSeeded = false)
        repo.delete(cat)

        val tx = db.transactionDao().getById(txId)
        assertEquals("Transaction should be rehomed to Other", AppDatabase.OTHER_CATEGORY_ID, tx?.categoryId)
    }
}
