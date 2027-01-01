package com.example.expensetracker.data.repository

import com.example.expensetracker.data.db.TransactionDao
import com.example.expensetracker.data.db.TransactionEntity
import com.example.expensetracker.data.db.TransactionWithCategory
import com.example.expensetracker.data.model.Transaction
import com.example.expensetracker.data.model.TransactionKind
import com.example.expensetracker.data.upi.UpiSource
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

open class TransactionRepository(private val dao: TransactionDao?) {

    open val transactions: Flow<List<Transaction>> = dao?.observeAll()?.map { list ->
        list.map { it.toDomain() }
    } ?: kotlinx.coroutines.flow.flowOf(emptyList())

    open fun monthTotal(year: Int, month: Int): Flow<Long> =
        dao?.observeMonthTotal(year, month)?.map { it ?: 0L } ?: kotlinx.coroutines.flow.flowOf(0L)

    open fun monthIncomeTotal(year: Int, month: Int): Flow<Long> =
        dao?.observeMonthIncomeTotal(year, month)?.map { it ?: 0L } ?: kotlinx.coroutines.flow.flowOf(0L)

    open suspend fun save(transaction: Transaction): Long {
        val dao = dao ?: return 0L
        val entity = TransactionEntity(
            id = transaction.id,
            amountCents = transaction.amountCents,
            note = transaction.note,
            categoryId = transaction.categoryId,
            accountId = transaction.accountId,
            kind = transaction.kind.name,
            transferToAccountId = transaction.transferToAccountId,
            upiReference = transaction.upiReference,
            dedupKey = transaction.dedupKey,
            source = transaction.source?.name,
            payee = transaction.payee,
            utcDay = transaction.utcDay,
            utcMonth = transaction.utcMonth,
            utcYear = transaction.utcYear,
            localTimestampMs = transaction.localTimestampMs,
        )
        return if (transaction.id == 0L) dao.insert(entity) else { dao.update(entity); transaction.id }
    }

    open suspend fun delete(id: Long) = dao?.deleteById(id)

    open suspend fun getById(id: Long): Transaction? = dao?.getById(id)?.toDomain()

    private fun TransactionWithCategory.toDomain() = Transaction(
        id = id,
        amountCents = amountCents,
        note = note,
        categoryId = categoryId,
        accountId = accountId,
        kind = runCatching { TransactionKind.valueOf(kind) }.getOrDefault(TransactionKind.EXPENSE),
        transferToAccountId = transferToAccountId,
        upiReference = upiReference,
        dedupKey = dedupKey,
        source = source?.let { runCatching { UpiSource.valueOf(it) }.getOrNull() },
        payee = payee,
        categoryName = categoryName,
        categoryEmoji = categoryEmoji,
        utcDay = utcDay,
        utcMonth = utcMonth,
        utcYear = utcYear,
        localTimestampMs = localTimestampMs,
    )
}
