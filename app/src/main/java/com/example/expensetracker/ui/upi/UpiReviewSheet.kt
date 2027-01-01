package com.example.expensetracker.ui.upi

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.expensetracker.R
import com.example.expensetracker.data.model.TransactionKind
import com.example.expensetracker.data.upi.UpiPaymentStatus
import com.example.expensetracker.data.upi.UpiSource
import com.example.expensetracker.ui.components.GroupedSection
import com.example.expensetracker.ui.components.ListRow
import com.example.expensetracker.ui.components.PrimaryButton
import com.example.expensetracker.ui.components.SectionLabel
import com.example.expensetracker.ui.theme.AppSpacing
import com.example.expensetracker.ui.theme.AppDimensions

@Composable
fun UpiReviewSheet(
    viewModel: UpiCaptureViewModel,
    onCancel: () -> Unit,
    onSaved: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    androidx.compose.runtime.LaunchedEffect(state.phase) {
        if (state.phase == UpiReviewPhase.SAVED) onSaved()
    }
    UpiReviewContent(
        state = state,
        onAmountChange = viewModel::onAmountChange,
        onPayeeChange = viewModel::onPayeeChange,
        onNoteChange = viewModel::onNoteChange,
        onDateChange = viewModel::onDateChange,
        onTimeChange = viewModel::onTimeChange,
        onKindChange = viewModel::onKindChange,
        onAccountChange = viewModel::onAccountChange,
        onCategoryChange = viewModel::onCategoryChange,
        onReferenceChange = viewModel::onReferenceChange,
        onSave = viewModel::save,
        onCancel = onCancel,
        modifier = modifier,
    )
}

@Composable
fun UpiReviewContent(
    state: UpiReviewUiState,
    onAmountChange: (String) -> Unit,
    onPayeeChange: (String) -> Unit,
    onNoteChange: (String) -> Unit,
    onDateChange: (String) -> Unit,
    onTimeChange: (String) -> Unit,
    onKindChange: (TransactionKind) -> Unit,
    onAccountChange: (Long) -> Unit,
    onCategoryChange: (Long) -> Unit,
    onReferenceChange: (String) -> Unit,
    onSave: () -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(max = AppDimensions.upiReviewSheetMaxHeight)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = AppSpacing.medium, vertical = AppSpacing.small),
        verticalArrangement = Arrangement.spacedBy(AppSpacing.medium),
    ) {
        SectionLabel(stringResource(R.string.upi_review_title))
        state.notice?.let { notice ->
            Text(
                text = stringResource(notice.labelResource()),
                color = if (notice == UpiReviewNotice.ALREADY_ADDED) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.error
                },
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
        if (state.reviewReasons.isNotEmpty()) {
            GroupedSection(title = "Review reasons") {
                state.reviewReasons.forEach { reason ->
                    ListRow(title = reason.replace('_', ' ').replaceFirstChar(Char::uppercase))
                }
            }
        }
        GroupedSection(title = stringResource(R.string.upi_payment_details)) {
            Column(
                modifier = Modifier.padding(AppSpacing.medium),
                verticalArrangement = Arrangement.spacedBy(AppSpacing.small),
            ) {
                TextField(
                    value = state.amountText,
                    onValueChange = onAmountChange,
                    label = stringResource(R.string.amount),
                    missing = state.amountText.isBlank(),
                    keyboardType = KeyboardType.Decimal,
                    prefix = { Text(stringResource(R.string.currency_rupee_symbol)) },
                )
                TextField(
                    value = state.payee,
                    onValueChange = onPayeeChange,
                    label = stringResource(R.string.upi_payee),
                    missing = state.payee.isBlank(),
                )
                TextField(
                    value = state.note,
                    onValueChange = onNoteChange,
                    label = stringResource(R.string.note),
                    missing = state.note.isBlank(),
                    optional = true,
                )
                TextField(
                    value = state.dateText,
                    onValueChange = onDateChange,
                    label = stringResource(R.string.upi_date),
                    missing = state.dateText.isBlank(),
                )
                TextField(
                    value = state.timeText,
                    onValueChange = onTimeChange,
                    label = stringResource(R.string.upi_time),
                    missing = state.timeText.isBlank(),
                )
                if (state.canEditKind) {
                    KindPicker(state.kind, onKindChange)
                } else {
                    ListRow(
                        title = stringResource(R.string.transaction_kind),
                        subtitle = state.kind?.let { stringResource(it.labelResource()) }.orEmpty(),
                    )
                }
                TextField(
                    value = state.upiReference,
                    onValueChange = onReferenceChange,
                    label = stringResource(R.string.upi_reference),
                    missing = state.upiReference.isBlank(),
                    optional = true,
                    keyboardType = KeyboardType.Number,
                )
            }
            ListRow(
                title = stringResource(R.string.upi_source_label),
                subtitle = stringResource(state.source.labelResource()),
            )
            ListRow(
                title = stringResource(R.string.upi_status_label),
                subtitle = stringResource(state.paymentStatus.labelResource()),
            )
        }

        GroupedSection(title = stringResource(R.string.upi_account_details)) {
            Column(
                modifier = Modifier.padding(AppSpacing.medium),
                verticalArrangement = Arrangement.spacedBy(AppSpacing.small),
            ) {
                AccountPicker(
                    state = state,
                    onSelected = onAccountChange,
                )
                CategoryPicker(
                    state = state,
                    onSelected = onCategoryChange,
                )
            }
        }

        GroupedSection(title = stringResource(R.string.upi_screenshot)) {
            val bitmap = state.screenshotThumbnail
            if (bitmap == null) {
                ListRow(
                    title = stringResource(R.string.upi_no_screenshot),
                    subtitle = stringResource(state.source.labelResource()),
                )
            } else {
                Image(
                    bitmap = bitmap.asImageBitmap(),
                    contentDescription = stringResource(R.string.upi_screenshot),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = AppDimensions.upiScreenshotPreviewMaxHeight)
                        .padding(AppSpacing.small),
                    contentScale = ContentScale.Fit,
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
        ) {
            TextButton(onClick = onCancel, enabled = !state.isSaving) {
                Text(stringResource(R.string.upi_cancel_review))
            }
            PrimaryButton(
                onClick = onSave,
                enabled = state.phase == UpiReviewPhase.REVIEW &&
                    state.paymentStatus == UpiPaymentStatus.SUCCESS && !state.alreadyAdded && !state.isSaving,
            ) {
                Text(stringResource(R.string.save))
            }
        }
    }
}

@Composable
private fun TextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    missing: Boolean,
    modifier: Modifier = Modifier,
    optional: Boolean = false,
    keyboardType: KeyboardType = KeyboardType.Text,
    prefix: (@Composable () -> Unit)? = null,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        prefix = prefix,
        isError = missing,
        supportingText = if (missing) {
            {
                Text(
                    stringResource(
                        if (optional) R.string.upi_optional_missing_field else R.string.upi_missing_field,
                    ),
                )
            }
        } else {
            null
        },
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
        singleLine = true,
        modifier = modifier.fillMaxWidth(),
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun KindPicker(
    selected: TransactionKind?,
    onSelected: (TransactionKind) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = it }) {
        OutlinedTextField(
            value = selected?.let { stringResource(it.labelResource()) }.orEmpty(),
            onValueChange = {},
            readOnly = true,
            isError = selected == null,
            label = { Text(stringResource(R.string.transaction_kind)) },
            supportingText = if (selected == null) ({ Text(stringResource(R.string.upi_type_required)) }) else null,
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
            modifier = Modifier
                .fillMaxWidth()
                .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable),
        )
        ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            listOf(TransactionKind.EXPENSE, TransactionKind.INCOME).forEach { kind ->
                DropdownMenuItem(
                    text = { Text(stringResource(kind.labelResource())) },
                    onClick = {
                        onSelected(kind)
                        expanded = false
                    },
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AccountPicker(
    state: UpiReviewUiState,
    onSelected: (Long) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    val selected = state.accounts.firstOrNull { it.id == state.selectedAccountId }
    ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = it }) {
        OutlinedTextField(
            value = selected?.name.orEmpty(),
            onValueChange = {},
            readOnly = true,
            isError = selected == null,
            label = { Text(stringResource(R.string.transaction_account)) },
            supportingText = if (selected == null) ({ Text(stringResource(R.string.upi_account_required)) }) else null,
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
            modifier = Modifier
                .fillMaxWidth()
                .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable),
        )
        ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            state.accounts.forEach { account ->
                DropdownMenuItem(
                    text = { Text(account.name) },
                    onClick = {
                        onSelected(account.id)
                        expanded = false
                    },
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CategoryPicker(
    state: UpiReviewUiState,
    onSelected: (Long) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    val selected = state.categories.firstOrNull { it.id == state.selectedCategoryId }
    ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = it }) {
        OutlinedTextField(
            value = selected?.let { "${it.emoji} ${it.name}" }.orEmpty(),
            onValueChange = {},
            readOnly = true,
            isError = selected == null,
            label = { Text(stringResource(R.string.category)) },
            supportingText = if (selected == null) ({ Text(stringResource(R.string.upi_category_required)) }) else null,
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
            modifier = Modifier
                .fillMaxWidth()
                .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable),
        )
        ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            state.categories.forEach { category ->
                DropdownMenuItem(
                    text = { Text("${category.emoji} ${category.name}") },
                    onClick = {
                        onSelected(category.id)
                        expanded = false
                    },
                )
            }
        }
    }
}

private fun UpiReviewNotice.labelResource(): Int = when (this) {
    UpiReviewNotice.VERIFY_STATUS -> R.string.upi_status_blocked
    UpiReviewNotice.COMPLETE_FIELDS -> R.string.upi_notice_complete_fields
    UpiReviewNotice.INSUFFICIENT_FUNDS -> R.string.upi_notice_insufficient_funds
    UpiReviewNotice.ALREADY_ADDED -> R.string.upi_notice_already_added
    UpiReviewNotice.IMAGE_READ_FAILED -> R.string.upi_notice_image_read_failed
    UpiReviewNotice.SAVE_FAILED -> R.string.upi_notice_save_failed
}

private fun UpiSource.labelResource(): Int = when (this) {
    UpiSource.GPAY -> R.string.upi_source_gpay
    UpiSource.PHONEPE -> R.string.upi_source_phonepe
    UpiSource.OTHER_UPI -> R.string.upi_source_other
}

private fun UpiPaymentStatus.labelResource(): Int = when (this) {
    UpiPaymentStatus.SUCCESS -> R.string.upi_status_success
    UpiPaymentStatus.FAILED -> R.string.upi_status_failed
    UpiPaymentStatus.PENDING -> R.string.upi_status_pending
    UpiPaymentStatus.UNKNOWN -> R.string.upi_status_unknown
}

private fun TransactionKind.labelResource(): Int = when (this) {
    TransactionKind.EXPENSE -> R.string.transaction_kind_expense
    TransactionKind.INCOME -> R.string.transaction_kind_income
    TransactionKind.TRANSFER -> R.string.transaction_kind_transfer
}