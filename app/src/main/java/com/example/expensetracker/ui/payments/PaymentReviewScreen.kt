package com.example.expensetracker.ui.payments

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.expensetracker.R
import com.example.expensetracker.data.db.AccountEntity
import com.example.expensetracker.data.db.CategoryEntity

@Composable
fun PaymentReviewScreen(
    viewModel: PaymentReviewViewModel,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    LaunchedEffect(state.saved) {
        if (state.saved) onDone()
    }
    if (state.saved) {
        return
    }
    if (state.loading) {
        CircularProgressIndicator(modifier = modifier.padding(24.dp))
        return
    }
    Column(
        modifier = modifier
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(stringResource(R.string.payment_review_title), style = MaterialTheme.typography.titleLarge)
        Text(
            text = stringResource(R.string.payment_review_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        val reviewReasons = state.item?.reviewReasons.orEmpty()
            .lineSequence()
            .map { it.trim() }
            .filter(String::isNotEmpty)
            .toList()
        if (reviewReasons.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    stringResource(R.string.payment_review_reasons_title),
                    style = MaterialTheme.typography.titleSmall,
                )
                reviewReasons.forEach { reason ->
                    Text(
                        text = "• ${reviewReasonLabel(reason)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        OutlinedTextField(
            value = state.amount,
            onValueChange = viewModel::onAmountChanged,
            modifier = Modifier.fillMaxWidth(),
            label = { Text(stringResource(R.string.payment_review_amount)) },
            singleLine = true,
        )
        OutlinedTextField(
            value = state.party,
            onValueChange = viewModel::onPartyChanged,
            modifier = Modifier.fillMaxWidth(),
            label = { Text(stringResource(R.string.payment_review_party)) },
            singleLine = true,
        )
        OutlinedTextField(
            value = state.note,
            onValueChange = viewModel::onNoteChanged,
            modifier = Modifier.fillMaxWidth(),
            label = { Text(stringResource(R.string.payment_review_note)) },
            singleLine = true,
        )
        OutlinedTextField(
            value = state.datetime,
            onValueChange = viewModel::onDatetimeChanged,
            modifier = Modifier.fillMaxWidth(),
            label = { Text(stringResource(R.string.payment_review_datetime)) },
            singleLine = true,
        )
        OutlinedTextField(
            value = state.utr,
            onValueChange = viewModel::onUtrChanged,
            modifier = Modifier.fillMaxWidth(),
            label = { Text(stringResource(R.string.payment_review_reference)) },
            singleLine = true,
        )
        AccountChoice(
            accounts = state.accounts,
            selectedId = state.accountId,
            onSelect = viewModel::onAccountChanged,
        )
        CategoryChoice(
            categories = state.categories,
            selectedId = state.categoryId,
            onSelect = viewModel::onCategoryChanged,
        )
        state.error?.let { errorKey ->
            val errorText = when (errorKey) {
                "payment_review_error_amount" -> stringResource(R.string.payment_review_error_amount)
                "payment_review_error_selection" -> stringResource(R.string.payment_review_error_selection)
                "payment_review_error_datetime" -> stringResource(R.string.payment_review_error_datetime)
                "payment_review_error_balance" -> stringResource(R.string.payment_review_error_balance)
                else -> stringResource(R.string.payment_share_failed)
            }
            Text(errorText, color = MaterialTheme.colorScheme.error)
        }
        Button(
            onClick = viewModel::save,
            enabled = !state.saving,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(if (state.saving) stringResource(R.string.payment_review_saving) else stringResource(R.string.save))
        }
    }
}

@Composable
private fun reviewReasonLabel(reason: String): String = when (reason) {
    "unknown_app" -> stringResource(R.string.payment_review_reason_unknown_app)
    "missing_amount" -> stringResource(R.string.payment_review_reason_missing_amount)
    "missing_utr" -> stringResource(R.string.payment_review_reason_missing_utr)
    "missing_or_invalid_utr" -> stringResource(R.string.payment_review_reason_missing_or_invalid_utr)
    "missing_party" -> stringResource(R.string.payment_review_reason_missing_party)
    "missing_account" -> stringResource(R.string.payment_review_reason_missing_account)
    "missing_datetime" -> stringResource(R.string.payment_review_reason_missing_datetime)
    "invalid_datetime" -> stringResource(R.string.payment_review_reason_invalid_datetime)
    "amount_collides_with_date" -> stringResource(R.string.payment_review_reason_amount_collision)
    "amount_on_masked_phone_line" -> stringResource(R.string.payment_review_reason_masked_phone_amount)
    "account_row_amount_mismatch" -> stringResource(R.string.payment_review_reason_account_amount_mismatch)
    "account_unmatched" -> stringResource(R.string.payment_review_reason_account_unmatched)
    "missing_dedup_key" -> stringResource(R.string.payment_review_reason_missing_dedup_key)
    "gpay_tx_id_ambiguous" -> stringResource(R.string.payment_review_reason_ambiguous_gpay_id)
    "ledger_balance_guard" -> stringResource(R.string.payment_review_reason_balance_guard)
    else -> reason.replace('_', ' ').replaceFirstChar(Char::titlecase)
}

@Composable
private fun AccountChoice(accounts: List<AccountEntity>, selectedId: Long?, onSelect: (Long) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    val label = accounts.firstOrNull { it.id == selectedId }?.name ?: stringResource(R.string.payment_review_choose_account)
    Column {
        Text(stringResource(R.string.transaction_account), style = MaterialTheme.typography.labelMedium)
        Button(onClick = { expanded = true }, modifier = Modifier.fillMaxWidth()) { Text(label) }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            accounts.forEach { account ->
                DropdownMenuItem(
                    text = { Text(account.name) },
                    onClick = { onSelect(account.id); expanded = false },
                )
            }
        }
    }
}

@Composable
private fun CategoryChoice(categories: List<CategoryEntity>, selectedId: Long?, onSelect: (Long) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    val label = categories.firstOrNull { it.id == selectedId }?.let { "${it.emoji} ${it.name}" }
        ?: stringResource(R.string.payment_review_choose_category)
    Column {
        Text(stringResource(R.string.category), style = MaterialTheme.typography.labelMedium)
        Button(onClick = { expanded = true }, modifier = Modifier.fillMaxWidth()) { Text(label) }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            categories.forEach { category ->
                DropdownMenuItem(
                    text = { Text("${category.emoji} ${category.name}") },
                    onClick = { onSelect(category.id); expanded = false },
                )
            }
        }
    }
}
