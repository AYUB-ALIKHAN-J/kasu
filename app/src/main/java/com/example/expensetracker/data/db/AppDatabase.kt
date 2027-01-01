package com.example.expensetracker.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        CategoryEntity::class,
        AccountEntity::class,
        TransactionEntity::class,
        PayeeCategoryEntity::class,
        UpiShareQueueEntity::class,
    ],
    version = 5,
    exportSchema = true,
)
abstract class AppDatabase : RoomDatabase() {

    abstract fun categoryDao(): CategoryDao
    abstract fun accountDao(): AccountDao
    abstract fun transactionDao(): TransactionDao
    abstract fun payeeCategoryDao(): PayeeCategoryDao
    abstract fun upiShareQueueDao(): UpiShareQueueDao

    companion object {
        const val OTHER_CATEGORY_ID = 1L
        const val DEFAULT_CASH_ACCOUNT_ID = 1L

        private val SEED_CATEGORIES = listOf(
            CategoryEntity(id = OTHER_CATEGORY_ID, name = "Other", emoji = "📦", isSeeded = true),
            CategoryEntity(id = 2, name = "Food & Drink", emoji = "🍔", isSeeded = true),
            CategoryEntity(id = 3, name = "Transport", emoji = "🚌", isSeeded = true),
            CategoryEntity(id = 4, name = "Shopping", emoji = "🛍️", isSeeded = true),
            CategoryEntity(id = 5, name = "Health", emoji = "💊", isSeeded = true),
            CategoryEntity(id = 6, name = "Entertainment", emoji = "🎬", isSeeded = true),
            CategoryEntity(id = 7, name = "Bills", emoji = "🧾", isSeeded = true),
        )

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                val createdAtMillis = System.currentTimeMillis()
                db.execSQL(
                    """CREATE TABLE IF NOT EXISTS `accounts` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `name` TEXT NOT NULL,
                        `type` TEXT NOT NULL,
                        `opening_balance_paise` INTEGER NOT NULL,
                        `last_four_digits` TEXT,
                        `allow_negative` INTEGER NOT NULL,
                        `created_at_millis` INTEGER NOT NULL
                    )""".trimIndent()
                )
                db.execSQL(
                    "INSERT INTO `accounts` (`id`, `name`, `type`, `opening_balance_paise`, `last_four_digits`, `allow_negative`, `created_at_millis`) " +
                        "VALUES ($DEFAULT_CASH_ACCOUNT_ID, 'Cash', 'CASH', 0, NULL, 1, $createdAtMillis)"
                )
                db.execSQL("ALTER TABLE `transactions` RENAME TO `transactions_v1`")
                db.execSQL("DROP INDEX IF EXISTS `index_transactions_category_id`")
                db.execSQL(
                    """CREATE TABLE IF NOT EXISTS `transactions` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `amount_cents` INTEGER NOT NULL,
                        `note` TEXT NOT NULL,
                        `category_id` INTEGER NOT NULL DEFAULT 1,
                        `utc_day` INTEGER NOT NULL,
                        `utc_month` INTEGER NOT NULL,
                        `utc_year` INTEGER NOT NULL,
                        `local_timestamp_ms` INTEGER NOT NULL,
                        `account_id` INTEGER NOT NULL,
                        `kind` TEXT NOT NULL DEFAULT 'EXPENSE',
                        `transfer_to_account_id` INTEGER,
                        FOREIGN KEY(`category_id`) REFERENCES `categories`(`id`) ON UPDATE NO ACTION ON DELETE SET DEFAULT,
                        FOREIGN KEY(`account_id`) REFERENCES `accounts`(`id`) ON UPDATE NO ACTION ON DELETE RESTRICT,
                        FOREIGN KEY(`transfer_to_account_id`) REFERENCES `accounts`(`id`) ON UPDATE NO ACTION ON DELETE RESTRICT
                    )""".trimIndent()
                )
                db.execSQL(
                    """INSERT INTO `transactions` (
                        `id`, `amount_cents`, `note`, `category_id`, `utc_day`, `utc_month`, `utc_year`,
                        `local_timestamp_ms`, `account_id`, `kind`, `transfer_to_account_id`
                    ) SELECT `id`, `amount_cents`, `note`, `category_id`, `utc_day`, `utc_month`, `utc_year`,
                        `local_timestamp_ms`, $DEFAULT_CASH_ACCOUNT_ID, 'EXPENSE', NULL FROM `transactions_v1`""".trimIndent()
                )
                db.execSQL("DROP TABLE `transactions_v1`")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_transactions_category_id` ON `transactions` (`category_id`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_transactions_account_id` ON `transactions` (`account_id`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_transactions_transfer_to_account_id` ON `transactions` (`transfer_to_account_id`)")
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `transactions` ADD COLUMN `upi_reference` TEXT DEFAULT NULL")
                db.execSQL("ALTER TABLE `transactions` ADD COLUMN `source` TEXT DEFAULT NULL")
                db.execSQL("ALTER TABLE `transactions` ADD COLUMN `payee` TEXT DEFAULT NULL")
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_transactions_upi_reference` " +
                        "ON `transactions` (`upi_reference`)"
                )
                db.execSQL(
                    """CREATE TABLE IF NOT EXISTS `payee_category` (
                        `normalized_payee_name` TEXT NOT NULL,
                        `category_id` INTEGER NOT NULL,
                        `updated_at_millis` INTEGER NOT NULL,
                        PRIMARY KEY(`normalized_payee_name`),
                        FOREIGN KEY(`category_id`) REFERENCES `categories`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )""".trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_payee_category_category_id` " +
                        "ON `payee_category` (`category_id`)"
                )
            }
        }

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `transactions` ADD COLUMN `dedup_key` TEXT DEFAULT NULL")
                db.execSQL(
                    "UPDATE `transactions` SET `dedup_key` = lower(`source`) || ':utr:' || `upi_reference` " +
                        "WHERE `upi_reference` IS NOT NULL AND length(`upi_reference`) = 12 " +
                        "AND `upi_reference` NOT GLOB '*[^0-9]*' AND `source` IS NOT NULL"
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_transactions_dedup_key` " +
                        "ON `transactions` (`dedup_key`)"
                )
            }
        }

        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """CREATE TABLE IF NOT EXISTS `upi_share_queue` (
                        `id` TEXT NOT NULL,
                        `status` TEXT NOT NULL,
                        `source` TEXT NOT NULL,
                        `image_path` TEXT,
                        `stage` TEXT NOT NULL,
                        `result_code` INTEGER NOT NULL,
                        `amount_paise` INTEGER,
                        `payee` TEXT,
                        `note` TEXT,
                        `timestamp_millis` INTEGER,
                        `account_last_four_digits` TEXT,
                        `reference` TEXT,
                        `kind` TEXT,
                        `existing_transaction_id` INTEGER,
                        `dedup_key` TEXT,
                        `review_reasons` TEXT NOT NULL,
                        `payment_status` TEXT,
                        PRIMARY KEY(`id`)
                    )""".trimIndent()
                )
            }
        }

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
                            db.execSQL(
                                "INSERT OR IGNORE INTO accounts(id, name, type, opening_balance_paise, last_four_digits, allow_negative, created_at_millis) VALUES(?,?,?,?,?,?,?)",
                                arrayOf<Any?>(DEFAULT_CASH_ACCOUNT_ID, "Cash", "CASH", 0L, null, 1, System.currentTimeMillis()),
                            )
                        }
                    })
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5)
                    .build()
                    .also { INSTANCE = it }
            }
    }
}
