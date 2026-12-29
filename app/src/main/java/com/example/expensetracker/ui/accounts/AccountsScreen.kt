package com.example.expensetracker.ui.accounts

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccountBalance
import androidx.compose.material.icons.outlined.AccountBalanceWallet
import androidx.compose.material.icons.outlined.CreditCard
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Payments
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.expensetracker.R
import com.example.expensetracker.data.model.Account
import com.example.expensetracker.data.model.AccountBalance
import com.example.expensetracker.data.model.AccountType
import com.example.expensetracker.ui.components.AmountText
import com.example.expensetracker.ui.components.GroupedSection
import com.example.expensetracker.ui.components.ListRow
import com.example.expensetracker.ui.components.PrimaryButton
import com.example.expensetracker.ui.theme.AppDimensions
import com.example.expensetracker.ui.theme.AppSpacing
import com.example.expensetracker.util.MoneyFormatter
import java.math.BigDecimal
import java.math.RoundingMode

@Composable
@OptIn(ExperimentalMaterial3Api::class)
fun AccountsScreen(
    viewModel: AccountsViewModel,
    modifier: Modifier = Modifier,
) {
    val accounts by viewModel.accounts.collectAsStateWithLifecycle()
    val deletionBlocked by viewModel.deletionBlocked.collectAsStateWithLifecycle()
    var editingAccount by remember { mutableStateOf<Account?>(null) }
    var showForm by remember { mutableStateOf(false) }
    var pendingDeleteId by remember { mutableStateOf<Long?>(null) }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = AppSpacing.medium, vertical = AppSpacing.medium),
        verticalArrangement = Arrangement.spacedBy(AppSpacing.small),
    ) {
        item(key = "add-account") {
            PrimaryButton(
                onClick = {
                    editingAccount = null
                    showForm = true
                },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(R.string.accounts_add))
            }
        }
        item(key = "accounts-group") {
            GroupedSection(title = stringResource(R.string.accounts_title)) {
                accounts.forEach { balance ->
                    AccountRow(
                        balance = balance,
                        onClick = {
                            editingAccount = balance.account
                            showForm = true
                        },
                        onDelete = { pendingDeleteId = balance.account.id },
                    )
                }
            }
        }
    }

    if (showForm) {
        ModalBottomSheet(onDismissRequest = { showForm = false }) {
            AccountForm(
                account = editingAccount,
                onDismiss = { showForm = false },
                onSave = { account ->
                    viewModel.save(account)
                    showForm = false
                },
            )
        }
    }

    pendingDeleteId?.let { accountId ->
        AlertDialog(
            onDismissRequest = { pendingDeleteId = null },
            title = { Text(stringResource(R.string.accounts_delete_title)) },
            text = { Text(stringResource(R.string.accounts_delete_confirmation)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.delete(accountId)
                        pendingDeleteId = null
                    },
                ) { Text(stringResource(R.string.accounts_delete_action)) }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteId = null }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }

    if (deletionBlocked) {
        AlertDialog(
            onDismissRequest = viewModel::clearDeletionWarning,
            title = { Text(stringResource(R.string.accounts_delete_blocked_title)) },
            text = { Text(stringResource(R.string.accounts_delete_blocked_message)) },
            confirmButton = {
                TextButton(onClick = viewModel::clearDeletionWarning) { Text(stringResource(R.string.ok)) }
            },
        )
    }
}

@Composable
private fun AccountRow(
    balance: AccountBalance,
    onClick: () -> Unit,
    onDelete: () -> Unit,
) {
    ListRow(
        title = balance.account.name,
        subtitle = listOfNotNull(
            stringResource(balance.account.type.labelResource()),
            balance.account.lastFourDigits?.let { stringResource(R.string.accounts_last_four_display, it) },
        ).joinToString(" · "),
        leadingContent = {
            Icon(
                imageVector = balance.account.type.icon(),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(AppDimensions.iconSize),
            )
        },
        onClick = onClick,
        trailingContent = {
            AmountText(value = MoneyFormatter.format(balance.balancePaise))
            IconButton(onClick = onDelete) {
                Icon(
                    imageVector = Icons.Outlined.Delete,
                    contentDescription = stringResource(R.string.accounts_delete_named, balance.account.name),
                    tint = MaterialTheme.colorScheme.error,
                )
            }
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AccountForm(
    account: Account?,
    onDismiss: () -> Unit,
    onSave: (Account) -> Unit,
) {
    var name by remember(account) { mutableStateOf(account?.name.orEmpty()) }
    var type by remember(account) { mutableStateOf(account?.type ?: AccountType.CASH) }
    var openingBalance by remember(account) {
        mutableStateOf(account?.openingBalancePaise?.let { BigDecimal.valueOf(it, 2).toPlainString() } ?: "0.00")
    }
    var lastFourDigits by remember(account) { mutableStateOf(account?.lastFourDigits.orEmpty()) }
    var allowNegative by remember(account) { mutableStateOf(account?.allowNegative ?: AccountType.CASH.defaultAllowNegative) }
    var typeExpanded by remember { mutableStateOf(false) }
    val parsedBalance = openingBalance.toPaise()
    val invalidNegativeOpening = parsedBalance != null && parsedBalance < 0L && !allowNegative
    val allowNegativeLabel = stringResource(R.string.accounts_allow_negative)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = AppSpacing.medium)
            .padding(top = AppSpacing.medium, bottom = AppSpacing.large),
        verticalArrangement = Arrangement.spacedBy(AppSpacing.small),
    ) {
        Text(
            text = stringResource(if (account == null) R.string.accounts_add else R.string.accounts_edit),
            style = MaterialTheme.typography.titleLarge,
        )
        OutlinedTextField(
            value = name,
            onValueChange = { name = it },
            label = { Text(stringResource(R.string.accounts_name)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        ExposedDropdownMenuBox(
            expanded = typeExpanded,
            onExpandedChange = { typeExpanded = it },
        ) {
            OutlinedTextField(
                value = stringResource(type.labelResource()),
                onValueChange = {},
                readOnly = true,
                label = { Text(stringResource(R.string.accounts_type)) },
                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = typeExpanded) },
                modifier = Modifier
                    .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable)
                    .fillMaxWidth(),
            )
            ExposedDropdownMenu(
                expanded = typeExpanded,
                onDismissRequest = { typeExpanded = false },
            ) {
                AccountType.entries.forEach { option ->
                    DropdownMenuItem(
                        text = { Text(stringResource(option.labelResource())) },
                        onClick = {
                            type = option
                            if (account == null) allowNegative = option.defaultAllowNegative
                            typeExpanded = false
                        },
                    )
                }
            }
        }
        OutlinedTextField(
            value = openingBalance,
            onValueChange = { openingBalance = it },
            label = { Text(stringResource(R.string.accounts_opening_balance)) },
            prefix = { Text(stringResource(R.string.currency_rupee_symbol)) },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        if (invalidNegativeOpening) {
            Text(
                text = stringResource(R.string.accounts_negative_opening_error),
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
            )
        }
        OutlinedTextField(
            value = lastFourDigits,
            onValueChange = { lastFourDigits = it.filter(Char::isDigit).takeLast(4) },
            label = { Text(stringResource(R.string.accounts_last_four)) },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(stringResource(R.string.accounts_allow_negative), style = MaterialTheme.typography.bodyLarge)
                Text(
                    stringResource(R.string.accounts_allow_negative_help),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(
                checked = allowNegative,
                onCheckedChange = { allowNegative = it },
                modifier = Modifier.semantics {
                    contentDescription = allowNegativeLabel
                },
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(AppSpacing.small)) {
            TextButton(onClick = onDismiss, modifier = Modifier.weight(1f)) {
                Text(stringResource(R.string.cancel))
            }
            PrimaryButton(
                onClick = {
                    onSave(
                        Account(
                            id = account?.id ?: 0L,
                            name = name.trim(),
                            type = type,
                            openingBalancePaise = parsedBalance ?: 0L,
                            lastFourDigits = lastFourDigits.ifBlank { null },
                            allowNegative = allowNegative,
                            createdAtMillis = account?.createdAtMillis ?: System.currentTimeMillis(),
                        ),
                    )
                },
                enabled = name.isNotBlank() && parsedBalance != null && !invalidNegativeOpening && lastFourDigits.length <= 4,
                modifier = Modifier.weight(1f),
            ) {
                Text(stringResource(R.string.save))
            }
        }
    }
}

private fun AccountType.labelResource(): Int = when (this) {
    AccountType.BANK -> R.string.account_type_bank
    AccountType.UPI_WALLET -> R.string.account_type_wallet
    AccountType.CASH -> R.string.account_type_cash
    AccountType.CREDIT_CARD -> R.string.account_type_credit_card
}

private fun AccountType.icon() = when (this) {
    AccountType.BANK -> Icons.Outlined.AccountBalance
    AccountType.UPI_WALLET -> Icons.Outlined.AccountBalanceWallet
    AccountType.CASH -> Icons.Outlined.Payments
    AccountType.CREDIT_CARD -> Icons.Outlined.CreditCard
}

private fun String.toPaise(): Long? = try {
    BigDecimal(this)
        .movePointRight(2)
        .setScale(0, RoundingMode.DOWN)
        .longValueExact()
} catch (_: NumberFormatException) {
    null
} catch (_: ArithmeticException) {
    null
}
