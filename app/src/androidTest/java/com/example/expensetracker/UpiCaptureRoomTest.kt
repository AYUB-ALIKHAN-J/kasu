package com.example.expensetracker

import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.expensetracker.data.db.AccountEntity
import com.example.expensetracker.data.db.AppDatabase
import com.example.expensetracker.data.db.CategoryEntity
import com.example.expensetracker.data.db.TransactionEntity
import com.example.expensetracker.data.model.Transaction
import com.example.expensetracker.data.model.TransactionKind
import com.example.expensetracker.data.repository.UpiCaptureRepository
import com.example.expensetracker.data.repository.UpiSaveResult
import com.example.expensetracker.data.upi.UpiSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class UpiCaptureRoomTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private lateinit var database: AppDatabase
    private lateinit var captureRepository: UpiCaptureRepository

    @get:Rule
    val migrationHelper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        AppDatabase::class.java,
        emptyList(),
        FrameworkSQLiteOpenHelperFactory(),
    )

    @Before
    fun setUp() = runTest {
        database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        database.categoryDao().insertAll(
            listOf(
                CategoryEntity(id = AppDatabase.OTHER_CATEGORY_ID, name = "Other", emoji = "📦", isSeeded = true),
                CategoryEntity(id = 6L, name = "Entertainment", emoji = "🎬", isSeeded = true),
            ),
        )
        database.accountDao().insert(
            AccountEntity(
                id = AppDatabase.DEFAULT_CASH_ACCOUNT_ID,
                name = "Cash",
                type = "CASH",
                openingBalancePaise = 0L,
                lastFourDigits = null,
                allowNegative = true,
                createdAtMillis = 0L,
            ),
        )
        captureRepository = UpiCaptureRepository(database, Dispatchers.IO)
    }

    @After
    fun tearDown() {
        if (::database.isInitialized) database.close()
    }

    @Test
    fun duplicateReferenceIsRejectedWithoutReplacingTheOriginal() = runTest {
        val first = captureRepository.save(sampleTransaction(note = "original"))
        val duplicate = captureRepository.save(sampleTransaction(note = "replacement"))

        assertTrue(first is UpiSaveResult.Saved)
        assertEquals(UpiSaveResult.AlreadyAdded, duplicate)
        database.openHelper.readableDatabase
            .query("SELECT note FROM transactions WHERE upi_reference = '000000000012'").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals("original", cursor.getString(0))
            assertFalse(cursor.moveToNext())
            }
    }

    @Test
    fun categoryMemoryMatchesTheSameNormalizedPayee() = runTest {
        assertTrue(captureRepository.save(sampleTransaction(categoryId = 6L)) is UpiSaveResult.Saved)

        assertEquals(6L, captureRepository.rememberedCategoryId("  TEST   CINEMA MERCHANT! "))
    }

    @Test
    fun migrationTwoToThreePreservesTransactionsAndAddsNullableMetadata() {
        val databaseName = "upi-migration-test"
        migrationHelper.createDatabase(databaseName, 2).apply {
            execSQL(
                "INSERT INTO categories(id, name, emoji, is_seeded) VALUES(?, ?, ?, ?)",
                arrayOf<Any>(1, "Other", "📦", 1),
            )
            execSQL(
                "INSERT INTO accounts(id, name, type, opening_balance_paise, last_four_digits, allow_negative, created_at_millis) " +
                    "VALUES(?, ?, ?, ?, ?, ?, ?)",
                arrayOf<Any?>(1, "Cash", "CASH", 0L, null, 1, 0L),
            )
            execSQL(
                """INSERT INTO transactions(
                    id, amount_cents, note, category_id, account_id, kind, transfer_to_account_id,
                    utc_day, utc_month, utc_year, local_timestamp_ms
                ) VALUES(?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""",
                arrayOf<Any?>(42, 12_345L, "Keep me", 1, 1, "EXPENSE", null, 23, 4, 2025, 1_744_000_000_000L),
            )
            close()
        }

        val migrated = migrationHelper.runMigrationsAndValidate(
            databaseName,
            3,
            true,
            AppDatabase.MIGRATION_2_3,
        )
        migrated.query(
            "SELECT id, amount_cents, note, upi_reference, source, payee FROM transactions WHERE id = 42",
        ).use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals(42L, cursor.getLong(0))
            assertEquals(12_345L, cursor.getLong(1))
            assertEquals("Keep me", cursor.getString(2))
            assertTrue(cursor.isNull(3))
            assertTrue(cursor.isNull(4))
            assertTrue(cursor.isNull(5))
        }
        migrated.query("SELECT COUNT(*) FROM payee_category").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals(0, cursor.getInt(0))
        }
        migrated.close()
    }

    private fun sampleTransaction(
        note: String = "Payment",
        categoryId: Long = AppDatabase.OTHER_CATEGORY_ID,
    ) = Transaction(
        amountCents = 1_250L,
        note = note,
        categoryId = categoryId,
        accountId = AppDatabase.DEFAULT_CASH_ACCOUNT_ID,
        kind = TransactionKind.EXPENSE,
        upiReference = "000000000012",
        source = UpiSource.PHONEPE,
        payee = "Test Cinema Merchant",
        categoryName = "Other",
        categoryEmoji = "📦",
        utcDay = 1,
        utcMonth = 1,
        utcYear = 2025,
        localTimestampMs = 1_735_689_600_000L,
    )
}