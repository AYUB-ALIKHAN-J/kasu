package com.example.expensetracker.ui.transactions

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.expensetracker.R
import com.example.expensetracker.data.model.Account
import com.example.expensetracker.data.model.TransactionKind
import com.example.expensetracker.ui.components.PrimaryButton
import com.example.expensetracker.ui.theme.AppSpacing
import java.util.Calendar
import java.util.TimeZone

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TransactionEditorScreen(
    viewModel: TransactionEditorViewModel,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val categories by viewModel.categories.collectAsStateWithLifecycle()
    val accounts by viewModel.accounts.collectAsStateWithLifecycle()

    LaunchedEffect(state.saved) {
        if (state.saved) onDone()
    }

    var showDatePicker by remember { mutableStateOf(false) }
    var categoryExpanded by remember { mutableStateOf(false) }
    var kindExpanded by remember { mutableStateOf(false) }

    if (showDatePicker) {
        val pickerState = rememberDatePickerState()
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(onClick = {
                    pickerState.selectedDateMillis?.let { ms ->
                        val cal = Calendar.getInstance(TimeZone.getTimeZone("UTC"))
                        cal.timeInMillis = ms
                        viewModel.onDateChange(
                            cal.get(Calendar.DAY_OF_YEAR),
                            cal.get(Calendar.MONTH) + 1,
                            cal.get(Calendar.YEAR),
                        )
                    }
                    showDatePicker = false
                }) { Text(stringResource(R.string.ok)) }
            },
            dismissButton = {
                TextButton(onClick = { showDatePicker = false }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        ) { DatePicker(state = pickerState) }
    }

    Column(
        modifier = modifier.padding(AppSpacing.medium),
        verticalArrangement = Arrangement.spacedBy(AppSpacing.compact),
    ) {
        ExposedDropdownMenuBox(
            expanded = kindExpanded,
            onExpandedChange = { kindExpanded = it },
        ) {
            OutlinedTextField(
                value = stringResource(state.selectedKind.labelResource()),
                onValueChange = {},
                readOnly = true,
                label = { Text(stringResource(R.string.transaction_kind)) },
                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = kindExpanded) },
                modifier = Modifier
                    .fillMaxWidth()
                    .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable),
            )
            ExposedDropdownMenu(expanded = kindExpanded, onDismissRequest = { kindExpanded = false }) {
                TransactionKind.entries.forEach { kind ->
                    DropdownMenuItem(
                        text = { Text(stringResource(kind.labelResource())) },
                        onClick = {
                            viewModel.onKindChange(kind)
                            kindExpanded = false
                        },
                    )
                }
            }
        }

        OutlinedTextField(
            value = state.amountText,
            onValueChange = viewModel::onAmountChange,
            label = { Text(stringResource(R.string.amount)) },
            prefix = { Text(stringResource(R.string.currency_rupee_symbol)) },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            modifier = Modifier.fillMaxWidth(),
        )

        OutlinedTextField(
            value = state.note,
            onValueChange = viewModel::onNoteChange,
            label = { Text(stringResource(R.string.note)) },
            modifier = Modifier.fillMaxWidth(),
        )

        if (state.selectedKind == TransactionKind.TRANSFER) {
            AccountDropdown(
                label = stringResource(R.string.transfer_from),
                accounts = accounts,
                selectedAccountId = state.selectedAccountId,
                onAccountSelected = viewModel::onAccountChange,
            )
            AccountDropdown(
                label = stringResource(R.string.transfer_to),
                accounts = accounts.filterNot { it.id == state.selectedAccountId },
                selectedAccountId = state.transferToAccountId,
                onAccountSelected = viewModel::onTransferTargetChange,
            )
        } else {
            AccountDropdown(
                label = stringResource(R.string.transaction_account),
                accounts = accounts,
                selectedAccountId = state.selectedAccountId,
                onAccountSelected = viewModel::onAccountChange,
            )
            ExposedDropdownMenuBox(
                expanded = categoryExpanded,
                onExpandedChange = { categoryExpanded = it },
            ) {
                val selected = categories.find { it.id == state.selectedCategoryId }
                OutlinedTextField(
                    value = selected?.let { "${it.emoji} ${it.name}" } ?: "",
                    onValueChange = {},
                    readOnly = true,
                    label = { Text(stringResource(R.string.category)) },
                    trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = categoryExpanded) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable),
                )
                ExposedDropdownMenu(
                    expanded = categoryExpanded,
                    onDismissRequest = { categoryExpanded = false },
                ) {
                    categories.forEach { cat ->
                        DropdownMenuItem(
                            text = { Text("${cat.emoji} ${cat.name}") },
                            onClick = {
                                viewModel.onCategoryChange(cat.id)
                                categoryExpanded = false
                            },
                        )
                    }
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            TextButton(onClick = { showDatePicker = true }) {
                Text(
                    text = "%02d/%02d/%d".format(state.utcDay % 31 + 1, state.utcMonth, state.utcYear),
                    style = MaterialTheme.typography.bodyLarge,
                )
            }
        }

        Spacer(modifier = Modifier.height(AppSpacing.xSmall))

        state.saveError?.let { error ->
            Text(
                text = stringResource(error.labelResource()),
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodyMedium,
            )
        }

        PrimaryButton(
            onClick = viewModel::save,
            enabled = !state.isSaving && state.amountText.isNotBlank(),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(stringResource(R.string.save))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AccountDropdown(
    label: String,
    accounts: List<Account>,
    selectedAccountId: Long?,
    onAccountSelected: (Long) -> Unit,
) {
    var expanded by remember(label) { mutableStateOf(false) }
    ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = it }) {
        OutlinedTextField(
            value = accounts.firstOrNull { it.id == selectedAccountId }?.name.orEmpty(),
            onValueChange = {},
            readOnly = true,
            label = { Text(label) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
            modifier = Modifier
                .fillMaxWidth()
                .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable),
        )
        ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            accounts.forEach { account ->
                DropdownMenuItem(
                    text = { Text(account.name) },
                    onClick = {
                        onAccountSelected(account.id)
                        expanded = false
                    },
                )
            }
        }
    }
}

private fun TransactionKind.labelResource(): Int = when (this) {
    TransactionKind.EXPENSE -> R.string.transaction_kind_expense
    TransactionKind.INCOME -> R.string.transaction_kind_income
    TransactionKind.TRANSFER -> R.string.transaction_kind_transfer
}

private fun EditorSaveError.labelResource(): Int = when (this) {
    EditorSaveError.INVALID_AMOUNT -> R.string.transaction_error_amount
    EditorSaveError.ACCOUNT_REQUIRED -> R.string.transaction_error_account
    EditorSaveError.INVALID_TRANSFER -> R.string.transaction_error_transfer
    EditorSaveError.INSUFFICIENT_FUNDS -> R.string.transaction_error_negative_balance
}
