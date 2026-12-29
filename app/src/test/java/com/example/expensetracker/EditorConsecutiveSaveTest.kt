package com.example.expensetracker

import com.example.expensetracker.data.db.AppDatabase
import com.example.expensetracker.data.model.Category
import com.example.expensetracker.data.model.Transaction
import com.example.expensetracker.data.repository.CategoryRepository
import com.example.expensetracker.data.repository.AccountRepository
import com.example.expensetracker.data.repository.TransactionRepository
import com.example.expensetracker.ui.transactions.TransactionEditorViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

private fun nullDao() = null
private fun nullCatDao() = null

@OptIn(ExperimentalCoroutinesApi::class)
class EditorConsecutiveSaveTest {

    private val dispatcher = StandardTestDispatcher()
    private val savedTransactions = mutableListOf<Transaction>()

    private val fakeTransactionRepo = object : TransactionRepository(nullDao()) {
        override val transactions: Flow<List<Transaction>> = MutableStateFlow(emptyList())
        override fun monthTotal(year: Int, month: Int): Flow<Long> = MutableStateFlow(0L)
        override suspend fun save(transaction: Transaction): Long {
            savedTransactions.add(transaction)
            return savedTransactions.size.toLong()
        }
        override suspend fun delete(id: Long) {}
        override suspend fun getById(id: Long): Transaction? = null
    }

    private val fakeCategoryRepo = object : CategoryRepository(nullCatDao()) {
        override val categories: Flow<List<Category>> = MutableStateFlow(
            listOf(Category(AppDatabase.OTHER_CATEGORY_ID, "Other", "📦", true))
        )
        override suspend fun add(name: String, emoji: String): Long = 0L
        override suspend fun delete(category: Category): Boolean = false
    }
    private val fakeAccountRepo = AccountRepository(null, fakeTransactionRepo)

    @BeforeTest
    fun setUp() = Dispatchers.setMain(dispatcher)

    @AfterTest
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `first save sets saved to true`() = runTest {
        val vm = TransactionEditorViewModel(fakeTransactionRepo, fakeCategoryRepo, fakeAccountRepo)
        vm.onAmountChange("10.00")
        vm.save()
        dispatcher.scheduler.advanceUntilIdle()
        assertTrue(vm.state.first().saved)
    }

    @Test
    fun `save converts decimal rupees to exact whole paise`() = runTest {
        val vm = TransactionEditorViewModel(fakeTransactionRepo, fakeCategoryRepo, fakeAccountRepo)
        vm.onAmountChange("0.29")
        vm.save()
        dispatcher.scheduler.advanceUntilIdle()

        assertEquals(29L, savedTransactions.single().amountCents)
    }

    @Test
    fun `fresh ViewModel starts with saved false and empty state`() = runTest {
        val vm1 = TransactionEditorViewModel(fakeTransactionRepo, fakeCategoryRepo, fakeAccountRepo)
        vm1.onAmountChange("5.00")
        vm1.save()
        dispatcher.scheduler.advanceUntilIdle()
        assertTrue(vm1.state.first().saved, "First VM should be saved")

        // New instance simulates the session-key fix creating a fresh ViewModel
        val vm2 = TransactionEditorViewModel(fakeTransactionRepo, fakeCategoryRepo, fakeAccountRepo)
        assertFalse(vm2.state.first().saved, "New VM must start with saved=false")
        assertFalse(vm2.state.first().isSaving, "New VM must start with isSaving=false")
        assertTrue(vm2.state.first().amountText.isEmpty(), "New VM must start with empty amount")
    }

    @Test
    fun `second save on fresh ViewModel completes successfully`() = runTest {
        val vm1 = TransactionEditorViewModel(fakeTransactionRepo, fakeCategoryRepo, fakeAccountRepo)
        vm1.onAmountChange("10.00")
        vm1.save()
        dispatcher.scheduler.advanceUntilIdle()

        val vm2 = TransactionEditorViewModel(fakeTransactionRepo, fakeCategoryRepo, fakeAccountRepo)
        vm2.onAmountChange("20.00")
        vm2.save()
        dispatcher.scheduler.advanceUntilIdle()

        assertTrue(vm2.state.first().saved, "Second save must reach saved=true")
        assertTrue(savedTransactions.size == 2, "Both transactions must be persisted, got ${savedTransactions.size}")
    }
}
