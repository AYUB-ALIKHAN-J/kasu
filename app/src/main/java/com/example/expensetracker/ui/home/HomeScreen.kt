package com.example.expensetracker.ui.home

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.expensetracker.R
import com.example.expensetracker.data.model.Transaction
import com.example.expensetracker.data.model.TransactionKind
import com.example.expensetracker.data.upi.UpiShareQueueItem
import com.example.expensetracker.data.upi.UpiShareQueueStatus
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
    onOpenQueueItem: (String) -> Unit = {},
    onOpenTransaction: (Long) -> Unit = {},
    onDismissQueueItem: (String) -> Unit = {},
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

        state.upiQueueItems.filter {
            it.status == UpiShareQueueStatus.QUEUED || it.status == UpiShareQueueStatus.PROCESSING
        }.forEach { item ->
            item(key = "upi-processing-${item.id}") {
                GroupedSection(title = "Processing screenshot") {
                    ListRow(
                        title = sourceLabel(item.source),
                        subtitle = "This share will finish or be marked failed automatically",
                    )
                }
            }
        }

        val reviewItems = state.upiQueueItems.filter { it.status == UpiShareQueueStatus.NEEDS_REVIEW }
        if (reviewItems.isNotEmpty()) {
            item(key = "upi-needs-review") {
                GroupedSection(title = "Needs review · ${reviewItems.size}") {
                    reviewItems.forEach { reviewItem ->
                        Column(modifier = Modifier.fillMaxWidth()) {
                            reviewItem.imagePath?.let { path ->
                                val bitmap = remember(path) { BitmapFactory.decodeFile(path) }
                                if (bitmap != null) {
                                    Image(
                                        bitmap = bitmap.asImageBitmap(),
                                        contentDescription = "${sourceLabel(reviewItem.source)} screenshot to review",
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(max = AppDimensions.upiScreenshotPreviewMaxHeight)
                                            .padding(AppSpacing.small)
                                            .clickable { onOpenQueueItem(reviewItem.id) },
                                        contentScale = androidx.compose.ui.layout.ContentScale.Fit,
                                    )
                                }
                            }
                            ListRow(
                                title = sourceLabel(reviewItem.source),
                                subtitle = reviewItem.reviewReasons.joinToString(" · ") { reason ->
                                    reason.replace('_', ' ').replaceFirstChar(Char::uppercase)
                                }.ifBlank { "Screenshot ready to review" },
                                onClick = { onOpenQueueItem(reviewItem.id) },
                            )
                            ReviewFieldRow(
                                label = "Amount",
                                value = reviewItem.amountPaise?.let(MoneyFormatter::format) ?: "Missing",
                                needsReview = reviewItem.amountPaise == null || reviewItem.reviewReasons.any {
                                    it.contains("amount") || it.contains("masked")
                                },
                            )
                            ReviewFieldRow(
                                label = "Payee",
                                value = reviewItem.payee?.takeIf(String::isNotBlank) ?: "Missing",
                                needsReview = reviewItem.payee.isNullOrBlank() || reviewItem.reviewReasons.any {
                                    it.contains("payee") || it.contains("party")
                                },
                            )
                            ReviewFieldRow(
                                label = "Reference",
                                value = reviewItem.reference?.takeIf(String::isNotBlank) ?: "Missing",
                                needsReview = reviewItem.reference.isNullOrBlank() || reviewItem.reviewReasons.any {
                                    it.contains("reference")
                                },
                            )
                            ReviewFieldRow(
                                label = "Date and time",
                                value = reviewItem.timestampMillis?.let { "Detected" } ?: "Missing",
                                needsReview = reviewItem.timestampMillis == null || reviewItem.reviewReasons.any {
                                    it.contains("date") || it.contains("time")
                                },
                            )
                            ReviewFieldRow(
                                label = "Direction",
                                value = reviewItem.kind?.replace('_', ' ') ?: "Missing",
                                needsReview = reviewItem.kind.isNullOrBlank() || reviewItem.reviewReasons.any {
                                    it.contains("direction") || it.contains("kind")
                                },
                            )
                        }
                    }
                }
            }
        }

        val duplicateItems = state.upiQueueItems.filter { it.status == UpiShareQueueStatus.DUPLICATE }
        if (duplicateItems.isNotEmpty()) {
            item(key = "upi-duplicates") {
                GroupedSection(title = "Already added") {
                    duplicateItems.forEach { duplicateItem ->
                    ListRow(
                        title = sourceLabel(duplicateItem.source),
                        subtitle = "View the existing entry",
                        onClick = {
                            duplicateItem.existingTransactionId?.let(onOpenTransaction)
                                ?: onDismissQueueItem(duplicateItem.id)
                        },
                    )
                    }
                }
            }
        }

        val failedItems = state.upiQueueItems.filter { it.status == UpiShareQueueStatus.FAILED }
        if (failedItems.isNotEmpty()) {
            item(key = "upi-failed-items") {
                GroupedSection(title = "Couldn't read these screenshots") {
                    failedItems.forEach { failedItem ->
                        failedItem.imagePath?.let { path ->
                            val bitmap = remember(path) { BitmapFactory.decodeFile(path) }
                            if (bitmap != null) {
                                Image(
                                    bitmap = bitmap.asImageBitmap(),
                                    contentDescription = "Shared screenshot that could not be read",
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(max = AppDimensions.upiScreenshotPreviewMaxHeight)
                                        .padding(AppSpacing.small),
                                    contentScale = androidx.compose.ui.layout.ContentScale.Fit,
                                )
                            }
                        }
                        ListRow(
                            title = sourceLabel(failedItem.source),
                            subtitle = "Retry processing this screenshot",
                            onClick = { viewModel.retryQueueItem(failedItem.id) },
                        )
                        ListRow(
                            title = "Dismiss",
                            subtitle = "Remove this failed share",
                            onClick = { onDismissQueueItem(failedItem.id) },
                        )
                    }
                }
            }
        }

        val undoItems = state.upiQueueItems.filter { it.status == UpiShareQueueStatus.SAVED }
        if (undoItems.isNotEmpty()) {
            item(key = "upi-autosaved-undo") {
                GroupedSection(title = "Auto-saved") {
                    undoItems.forEach { savedItem ->
                        ListRow(
                            title = sourceLabel(savedItem.source),
                            subtitle = "Saved automatically · Undo available for 5 minutes",
                            onClick = { viewModel.undoAutoSaved(savedItem) },
                            trailingContent = {
                                Text(
                                    text = "Undo",
                                    color = MaterialTheme.colorScheme.primary,
                                    style = MaterialTheme.typography.labelLarge,
                                )
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ReviewFieldRow(label: String, value: String, needsReview: Boolean) {
    androidx.compose.foundation.layout.Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = AppSpacing.medium, vertical = AppSpacing.xSmall),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        val color = if (needsReview) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
        Text(text = label, style = MaterialTheme.typography.bodySmall, color = color)
        Text(text = value, style = MaterialTheme.typography.bodySmall, color = color)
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

@Composable
private fun UpiShareQueueItemRow(
    queueItem: UpiShareQueueItem,
    onOpen: (String) -> Unit,
    onDismiss: (String) -> Unit,
) {
    val title = when (queueItem.status) {
        UpiShareQueueStatus.NEEDS_REVIEW -> "Needs review"
        UpiShareQueueStatus.DUPLICATE -> "Already added"
        UpiShareQueueStatus.FAILED -> "Couldn't read this screenshot"
        UpiShareQueueStatus.SAVED -> "Saved"
        UpiShareQueueStatus.QUEUED, UpiShareQueueStatus.PROCESSING -> "Processing screenshot"
    }
    ListRow(
        title = title,
        subtitle = sourceLabel(queueItem.source),
        onClick = if (queueItem.status == UpiShareQueueStatus.NEEDS_REVIEW) {
            { onOpen(queueItem.id) }
        } else if (queueItem.status == UpiShareQueueStatus.FAILED || queueItem.status == UpiShareQueueStatus.DUPLICATE) {
            { onDismiss(queueItem.id) }
        } else {
            null
        },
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
