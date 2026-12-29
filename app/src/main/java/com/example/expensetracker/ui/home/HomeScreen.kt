package com.example.expensetracker.ui.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.expensetracker.R
import com.example.expensetracker.data.model.Transaction
import com.example.expensetracker.data.model.TransactionKind
import com.example.expensetracker.ui.components.InsightCard
import com.example.expensetracker.ui.theme.AppDimensions
import com.example.expensetracker.ui.theme.AppSpacing
import com.example.expensetracker.util.formatPluralCount
import com.example.expensetracker.util.MoneyFormatter

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    viewModel: HomeViewModel,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var showAccountBalances by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(horizontal = AppSpacing.medium, vertical = AppSpacing.large),
        verticalArrangement = Arrangement.spacedBy(AppSpacing.medium),
    ) {
        item(key = "account-total") {
            Card(
                onClick = { showAccountBalances = !showAccountBalances },
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.large,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
            ) {
                Column(modifier = Modifier.padding(AppDimensions.cardPadding)) {
                    Text(
                        text = stringResource(R.string.accounts_total_balance),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                    Text(
                        text = MoneyFormatter.format(state.totalBalancePaise),
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                    Text(
                        text = stringResource(R.string.accounts_balance_tap_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                    if (showAccountBalances) {
                        state.accountBalances.forEach { balance ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = AppSpacing.small),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(balance.account.name, color = MaterialTheme.colorScheme.onSecondaryContainer)
                                Text(
                                    MoneyFormatter.format(balance.balancePaise),
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                )
                            }
                        }
                    }
                }
            }
        }

        item(key = "month-summary") {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.large,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
            ) {
                Column(modifier = Modifier.padding(AppDimensions.cardPadding)) {
                    Text(
                        text = stringResource(R.string.home_month_spending),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                    Spacer(modifier = Modifier.height(AppSpacing.xSmall))
                    Text(
                        text = MoneyFormatter.format(state.monthTotalCents),
                        style = MaterialTheme.typography.displaySmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                    Text(
                        text = stringResource(
                            R.string.home_month_income,
                            MoneyFormatter.format(state.monthIncomeCents),
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                }
            }
        }

        item(key = "insights-title") {
            Text(
                text = stringResource(R.string.home_insights),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onBackground,
            )
        }
        item(key = "insight-cards") {
            Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.small)) {
                InsightCard(
                    title = stringResource(R.string.home_insight_transactions),
                    value = formatPluralCount(
                        count = state.monthTransactionCount,
                        singular = stringResource(R.string.transaction_count_singular),
                        plural = stringResource(R.string.transaction_count_plural),
                    ),
                )
                InsightCard(
                    title = stringResource(R.string.home_insight_largest),
                    value = state.largestTransactionCents?.let(MoneyFormatter::format)
                        ?: MoneyFormatter.format(0L),
                )
            }
        }

        if (state.recentTransactions.isNotEmpty()) {
            item(key = "recent-title") {
                Text(
                    text = stringResource(R.string.home_recent),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.padding(top = AppSpacing.small),
                )
            }
            items(state.recentTransactions, key = { it.id }) { transaction ->
                RecentTransactionRow(transaction)
            }
        }
    }
}

@Composable
private fun RecentTransactionRow(tx: Transaction) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = AppSpacing.medium, vertical = AppSpacing.medium),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(text = tx.categoryEmoji, style = MaterialTheme.typography.titleMedium)
            Spacer(modifier = Modifier.width(AppSpacing.small))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(tx.kind.labelResource()),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
                Text(
                    text = tx.categoryName,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                if (tx.note.isNotBlank()) {
                    Text(
                        text = tx.note,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Text(
                text = MoneyFormatter.format(tx.amountCents),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}

private fun TransactionKind.labelResource(): Int = when (this) {
    TransactionKind.EXPENSE -> R.string.transaction_kind_expense
    TransactionKind.INCOME -> R.string.transaction_kind_income
    TransactionKind.TRANSFER -> R.string.transaction_kind_transfer
}
