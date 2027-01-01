package com.example.expensetracker

import android.content.Context
import com.example.expensetracker.data.db.AppDatabase
import com.example.expensetracker.data.prefs.AccountPreference
import com.example.expensetracker.data.prefs.ThemePreference
import com.example.expensetracker.data.repository.AccountRepository
import com.example.expensetracker.data.repository.CategoryRepository
import com.example.expensetracker.data.repository.TransactionRepository
import com.example.expensetracker.data.repository.UpiCaptureRepository
import com.example.expensetracker.data.update.DataStoreUpdateStateStore
import com.example.expensetracker.data.update.GitHubReleaseDataSource
import com.example.expensetracker.data.update.UpdateRepository
import com.example.expensetracker.data.upi.UpiShareQueueStore
import java.io.File
import kotlinx.coroutines.Dispatchers

class AppContainer(context: Context) {
    val ioDispatcher = Dispatchers.IO
    private val db = AppDatabase.getInstance(context)
    val categoryRepository = CategoryRepository(db.categoryDao())
    val transactionRepository = TransactionRepository(db.transactionDao())
    val upiCaptureRepository = UpiCaptureRepository(db, ioDispatcher)
    val accountRepository = AccountRepository(
        dao = db.accountDao(),
        transactionRepository = transactionRepository,
        preference = AccountPreference(context),
    )
    val themePreference = ThemePreference(context)
    val updateRepository = UpdateRepository(
        currentVersion = BuildConfig.VERSION_NAME,
        stateStore = DataStoreUpdateStateStore(context),
        releaseDataSource = GitHubReleaseDataSource(),
        apkDirectory = File(context.filesDir, "updates"),
    )
    val upiShareQueueStore = UpiShareQueueStore(context)
}
