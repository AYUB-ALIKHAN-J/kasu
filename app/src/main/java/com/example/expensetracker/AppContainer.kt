package com.example.expensetracker

import android.content.Context
import com.example.expensetracker.data.db.AppDatabase
import com.example.expensetracker.data.prefs.AccountPreference
import com.example.expensetracker.data.prefs.ThemePreference
import com.example.expensetracker.data.repository.AccountRepository
import com.example.expensetracker.data.repository.CategoryRepository
import com.example.expensetracker.data.repository.TransactionRepository
import com.example.expensetracker.data.upi.OnnxRuntimeOcrEngine
import com.example.expensetracker.data.upi.PaymentShareProcessor
import com.example.expensetracker.data.upi.SharedImageImporter
import com.example.expensetracker.data.update.DataStoreUpdateStateStore
import com.example.expensetracker.data.update.GitHubReleaseDataSource
import com.example.expensetracker.data.update.UpdateRepository
import java.io.File
import kotlinx.coroutines.Dispatchers

class AppContainer(context: Context) {
    val ioDispatcher = Dispatchers.IO
    private val db = AppDatabase.getInstance(context)
    val accountDao = db.accountDao()
    val categoryDao = db.categoryDao()
    val paymentShareQueueDao = db.paymentShareQueueDao()
    val categoryRepository = CategoryRepository(categoryDao)
    val transactionRepository = TransactionRepository(db.transactionDao())
    val accountRepository = AccountRepository(
        dao = accountDao,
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
    val paymentShareProcessor = PaymentShareProcessor(
        importer = SharedImageImporter(context.contentResolver, context.filesDir),
        ocrEngine = OnnxRuntimeOcrEngine(context.assets, context.filesDir, ioDispatcher),
        queueDao = paymentShareQueueDao,
        transactionRepository = transactionRepository,
        accountDao = accountDao,
        categoryDao = categoryDao,
        accountRepository = accountRepository,
    )
}
