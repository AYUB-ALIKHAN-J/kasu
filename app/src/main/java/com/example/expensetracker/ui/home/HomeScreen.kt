package com.example.expensetracker.ui.home

import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.expensetracker.R
import com.example.expensetracker.data.model.Transaction
import com.example.expensetracker.data.model.TransactionKind
import com.example.expensetracker.data.upi.UpiSource
import com.example.expensetracker.ui.components.AmountText
import com.example.expensetracker.ui.components.GroupedSection
import com.example.expensetracker.ui.components.ListRow
import com.example.expensetracker.ui.components.SectionLabel
import com.example.expensetracker.ui.components.StatCard
import com.example.expensetracker.ui.theme.AppDimensions
import com.example.expensetracker.ui.theme.AppSpacing
import com.example.expensetracker.util.MoneyFormatter
import com.example.expensetracker.util.formatPluralCount

@Composable
fun HomeScreen(
    viewModel: HomeViewModel,
    modifier: Modifier = Modifier,
    onOpenTransaction: (Long) -> Unit = {},
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var showAccountBalances by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(horizontal = AppSpacing.medium, vertical = AppSpacing.medium),
        verticalArrangement = Arrangement.spacedBy(AppSpacing.medium),
    ) {
        item(key = "account-total") {
            StatCard(
                title = stringResource(R.string.accounts_total_balance),
                value = MoneyFormatter.format(state.totalBalancePaise),
                onClick = { showAccountBalances = !showAccountBalances },
                supportingContent = {
                    Text(
                        text = stringResource(R.string.accounts_balance_tap_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (showAccountBalances) {
                        state.accountBalances.forEach { balance ->
                            ListRow(
                                title = balance.account.name,
                                trailingContent = {
                                    AmountText(value = MoneyFormatter.format(balance.balancePaise))
                                },
                            )
                        }
                    }
                }
            )
        }

        item(key = "month-summary") {
            StatCard(
                title = stringResource(R.string.home_month_spending),
                value = MoneyFormatter.format(state.monthTotalCents),
                supportingContent = {
                    ListRow(
                        title = stringResource(R.string.home_month_income_label),
                        trailingContent = {
                            AmountText(value = MoneyFormatter.format(state.monthIncomeCents))
                        },
                    )
                }
            )
        }

        item(key = "insights-title") {
            SectionLabel(text = stringResource(R.string.home_insights))
        }
        item(key = "insight-cards") {
            Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.small)) {
                StatCard(
                    title = stringResource(R.string.home_insight_transactions),
                    value = formatPluralCount(
                        count = state.monthTransactionCount,
                        singular = stringResource(R.string.transaction_count_singular),
                        plural = stringResource(R.string.transaction_count_plural),
                    ),
                )
                StatCard(
                    title = stringResource(R.string.home_insight_largest),
                    value = state.largestTransactionCents?.let(MoneyFormatter::format)
                        ?: MoneyFormatter.format(0L),
                )
            }
        }

        if (state.recentTransactions.isNotEmpty()) {
            item(key = "recent-transactions") {
                GroupedSection(title = stringResource(R.string.home_recent)) {
                    state.recentTransactions.forEach { transaction ->
                        RecentTransactionRow(transaction, onOpenTransaction)
                    }
                }
            }
        }

    }
}

@Composable
private fun RecentTransactionRow(tx: Transaction, onOpenTransaction: (Long) -> Unit) {
    ListRow(
        title = tx.categoryName,
        subtitle = listOfNotNull(
            stringResource(tx.kind.labelResource()),
            tx.note.takeIf(String::isNotBlank),
            tx.source?.let { source ->
                when (source) {
                    com.example.expensetracker.data.upi.UpiSource.GPAY -> stringResource(R.string.saved_from_gpay)
                    com.example.expensetracker.data.upi.UpiSource.PHONEPE -> stringResource(R.string.saved_from_phonepe)
                    com.example.expensetracker.data.upi.UpiSource.OTHER_UPI -> null
                }
            },
        ).joinToString(" · "),
        leadingContent = { Text(text = tx.categoryEmoji, style = MaterialTheme.typography.titleLarge) },
        trailingContent = { AmountText(value = MoneyFormatter.format(tx.amountCents)) },
        modifier = Modifier.clickable { onOpenTransaction(tx.id) }
    )
}


private fun TransactionKind.labelResource(): Int = when (this) {
    TransactionKind.EXPENSE -> R.string.transaction_kind_expense
    TransactionKind.INCOME -> R.string.transaction_kind_income
    TransactionKind.TRANSFER -> R.string.transaction_kind_transfer
}

private fun sourceLabel(source: UpiSource): String = when (source) {
    UpiSource.GPAY -> "GPay"
    UpiSource.PHONEPE -> "PhonePe"
    UpiSource.OTHER_UPI -> "UPI"
}
