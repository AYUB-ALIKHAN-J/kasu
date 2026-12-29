package com.example.expensetracker

import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.expensetracker.data.db.AppDatabase
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue

@RunWith(AndroidJUnit4::class)
class AccountsMigrationTest {
    @get:Rule
    val helper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        AppDatabase::class.java,
        emptyList(),
        FrameworkSQLiteOpenHelperFactory(),
    )

    @Test
    fun migrationPreservesTransactionsAndAssignsThemToDefaultCash() {
        val databaseName = "account-migration-test"
        helper.createDatabase(databaseName, 1).apply {
            execSQL(
                "INSERT INTO categories(id, name, emoji, is_seeded) VALUES(?, ?, ?, ?)",
                arrayOf<Any>(1, "Other", "📦", 1),
            )
            execSQL(
                """INSERT INTO transactions(
                    id, amount_cents, note, category_id, utc_day, utc_month, utc_year, local_timestamp_ms
                ) VALUES(?, ?, ?, ?, ?, ?, ?, ?)""",
                arrayOf<Any>(42, 12_345, "Preserved transaction", 1, 23, 4, 2025, 1_744_000_000_000L),
            )
            close()
        }

        val migrated = helper.runMigrationsAndValidate(
            databaseName,
            2,
            true,
            AppDatabase.MIGRATION_1_2,
        )
        migrated.query("SELECT id, amount_cents, note, account_id, kind FROM transactions WHERE id = 42").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals(42L, cursor.getLong(0))
            assertEquals(12_345L, cursor.getLong(1))
            assertEquals("Preserved transaction", cursor.getString(2))
            assertEquals(AppDatabase.DEFAULT_CASH_ACCOUNT_ID, cursor.getLong(3))
            assertEquals("EXPENSE", cursor.getString(4))
        }
        migrated.query("SELECT name, type, allow_negative FROM accounts WHERE id = 1").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals("Cash", cursor.getString(0))
            assertEquals("CASH", cursor.getString(1))
            assertEquals(1, cursor.getInt(2))
        }
        migrated.close()
    }
}
