package com.example.expensetracker.ui.transactions

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Receipt
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.expensetracker.R
import com.example.expensetracker.data.model.Transaction
import com.example.expensetracker.data.model.TransactionKind
import com.example.expensetracker.ui.components.AmountText
import com.example.expensetracker.ui.components.EmptyState
import com.example.expensetracker.ui.components.GroupedSection
import com.example.expensetracker.ui.components.ListRow
import com.example.expensetracker.ui.theme.AppSpacing
import com.example.expensetracker.util.MoneyFormatter

@Composable
fun TransactionsScreen(
    viewModel: TransactionsViewModel,
    onEditTransaction: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    Box(modifier = modifier.fillMaxSize()) {
        if (state.isLoading) {
            CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
        } else if (state.groups.isEmpty()) {
            EmptyState(
                icon = Icons.Outlined.Receipt,
                title = stringResource(R.string.transactions_empty_title),
                body = stringResource(R.string.transactions_empty_body),
                modifier = Modifier.align(Alignment.Center),
            )
        } else {
            LazyColumn(
                contentPadding = PaddingValues(horizontal = AppSpacing.medium, vertical = AppSpacing.medium),
                verticalArrangement = Arrangement.spacedBy(AppSpacing.small),
            ) {
                state.groups.forEach { group ->
                    item(key = "group-${group.label}") {
                        GroupedSection(title = group.label) {
                            group.items.forEach { tx ->
                                TransactionRow(
                                    transaction = tx,
                                    onDelete = { viewModel.delete(tx.id) },
                                    onClick = { onEditTransaction(tx.id) },
                                )
                            }
                        }
                    }
                }
            }
        }

    }
}

@Composable
private fun TransactionRow(
    transaction: Transaction,
    onDelete: () -> Unit,
    onClick: () -> Unit,
) {
    ListRow(
        title = transaction.categoryName,
        subtitle = listOfNotNull(
            stringResource(transaction.kind.labelResource()),
            transaction.payee?.takeIf(String::isNotBlank),
            transaction.note.takeIf(String::isNotBlank),
            transaction.source?.let { source ->
                when (source) {
                    com.example.expensetracker.data.upi.UpiSource.GPAY -> stringResource(R.string.saved_from_gpay)
                    com.example.expensetracker.data.upi.UpiSource.PHONEPE -> stringResource(R.string.saved_from_phonepe)
                    com.example.expensetracker.data.upi.UpiSource.OTHER_UPI -> null
                }
            },
        ).joinToString(" · "),
        leadingContent = {
            Text(text = transaction.categoryEmoji, style = MaterialTheme.typography.titleLarge)
        },
        onClick = onClick,
        trailingContent = {
            AmountText(value = MoneyFormatter.format(transaction.amountCents))
            IconButton(onClick = onDelete) {
                Icon(
                    imageVector = Icons.Outlined.Delete,
                    contentDescription = stringResource(R.string.delete_transaction),
                    tint = MaterialTheme.colorScheme.error,
                )
            }
        },
    )
}

private fun TransactionKind.labelResource(): Int = when (this) {
    TransactionKind.EXPENSE -> R.string.transaction_kind_expense
    TransactionKind.INCOME -> R.string.transaction_kind_income
    TransactionKind.TRANSFER -> R.string.transaction_kind_transfer
}
