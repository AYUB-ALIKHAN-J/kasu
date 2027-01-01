package com.example.expensetracker.ui.settings

import android.os.SystemClock
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.example.expensetracker.BuildConfig
import com.example.expensetracker.R
import com.example.expensetracker.ui.components.GroupedSection
import com.example.expensetracker.ui.components.ListRow
import com.example.expensetracker.ui.components.PrimaryButton
import com.example.expensetracker.ui.components.UpdateDot
import com.example.expensetracker.ui.theme.AppDimensions
import com.example.expensetracker.ui.theme.AppSpacing
import com.example.expensetracker.data.upi.UpiPaymentStatus
import com.example.expensetracker.ui.updates.CheckNowMessage
import com.example.expensetracker.ui.updates.UpdateUiState
import com.example.expensetracker.ui.upi.UpiDiagnosticsStage
import com.example.expensetracker.ui.upi.UpiOcrDiagnostics
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun SettingsScreen(
    isDarkTheme: Boolean,
    onDarkThemeChange: (Boolean) -> Unit,
    onDesignPreviewClick: (() -> Unit)? = null,
    onAccountsClick: () -> Unit,
    onCategoriesClick: () -> Unit,
    updateState: UpdateUiState,
    onCheckNow: () -> Unit,
    onUpdateClick: () -> Unit,
    diagnosticsUnlocked: Boolean = false,
    onDiagnosticsUnlock: () -> Unit = {},
    onDiagnosticsClick: () -> Unit = {},
    diagnosticsEnabled: Boolean = false,
    upiOcrDiagnostics: UpiOcrDiagnostics? = null,
    onDiagnosticsEnabledChange: ((Boolean) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val darkAppearanceLabel = stringResource(R.string.settings_dark_appearance)
    val diagnosticsLabel = stringResource(R.string.settings_upi_ocr_diagnostics)
    val scope = rememberCoroutineScope()
    val versionTapSequence = remember { VersionTapSequence() }
    val currentOnUpdateClick by rememberUpdatedState(onUpdateClick)
    var pendingUpdateNavigation by remember { mutableStateOf<Job?>(null) }

    fun onAppVersionTap() {
        if (versionTapSequence.registerTap(SystemClock.elapsedRealtime())) {
            pendingUpdateNavigation?.cancel()
            pendingUpdateNavigation = null
            onDiagnosticsUnlock()
        } else if (updateState.updateAvailable) {
            pendingUpdateNavigation?.cancel()
            pendingUpdateNavigation = scope.launch {
                delay(VERSION_TAP_DEBOUNCE_MILLIS)
                currentOnUpdateClick()
            }
        }
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            horizontal = AppSpacing.medium,
            vertical = AppSpacing.medium,
        ),
        verticalArrangement = Arrangement.spacedBy(AppSpacing.large),
    ) {
        item(key = "appearance-section") {
            GroupedSection(title = stringResource(R.string.settings_appearance)) {
                ListRow(
                    title = stringResource(R.string.settings_dark_appearance),
                    leadingContent = {
                        Icon(
                            imageVector = Icons.Outlined.DarkMode,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(AppDimensions.iconSize),
                        )
                    },
                    trailingContent = {
                        Switch(
                            checked = isDarkTheme,
                            onCheckedChange = onDarkThemeChange,
                            modifier = Modifier.semantics {
                                contentDescription = darkAppearanceLabel
                            },
                        )
                    },
                )
            }
        }
        item(key = "manage-section") {
            GroupedSection(title = stringResource(R.string.settings_manage)) {
                ListRow(
                    title = stringResource(R.string.accounts_title),
                    onClick = onAccountsClick,
                    trailingContent = {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.ArrowForward,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(start = AppSpacing.small),
                        )
                    },
                )
                ListRow(
                    title = stringResource(R.string.tab_categories),
                    onClick = onCategoriesClick,
                    trailingContent = {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.ArrowForward,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(start = AppSpacing.small),
                        )
                    },
                )
            }
        }
        item(key = "updates-section") {
            GroupedSection(title = stringResource(R.string.settings_updates)) {
                ListRow(
                    title = stringResource(R.string.settings_app_version),
                    subtitle = updateState.currentVersion,
                    onClick = ::onAppVersionTap,
                    trailingContent = {
                        if (updateState.showUpdateDot) {
                            UpdateDot(
                                contentDescription = stringResource(R.string.update_version_badge_description),
                            )
                        }
                    },
                )
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = AppSpacing.medium, vertical = AppSpacing.small),
                    verticalArrangement = Arrangement.spacedBy(AppSpacing.small),
                ) {
                    PrimaryButton(
                        onClick = onCheckNow,
                        enabled = !updateState.isChecking,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        if (updateState.isChecking) {
                            CircularProgressIndicator()
                        } else {
                            Text(stringResource(R.string.update_check_now))
                        }
                    }
                    when (updateState.checkNowMessage) {
                        CheckNowMessage.UP_TO_DATE -> Text(
                            text = stringResource(R.string.update_up_to_date),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        CheckNowMessage.UPDATE_AVAILABLE -> Text(
                            text = stringResource(R.string.update_available),
                            color = MaterialTheme.colorScheme.primary,
                        )
                        null -> Unit
                    }
                }
            }
        }
        if (onDesignPreviewClick != null) {
            item(key = "debug-design-preview") {
                GroupedSection(title = stringResource(R.string.settings_debug)) {
                    ListRow(
                        title = stringResource(R.string.settings_design_preview),
                        subtitle = stringResource(R.string.settings_design_preview_description),
                        onClick = onDesignPreviewClick,
                    )
                }
            }
        }
        val diagnosticsChange = onDiagnosticsEnabledChange
        if (diagnosticsChange != null) {
            item(key = "debug-diagnostics") {
                GroupedSection(title = stringResource(R.string.settings_diagnostics)) {
                    ListRow(
                        title = stringResource(R.string.settings_upi_ocr_diagnostics),
                        subtitle = stringResource(R.string.settings_upi_ocr_diagnostics_description),
                        trailingContent = {
                            Switch(
                                checked = diagnosticsEnabled,
                                onCheckedChange = diagnosticsChange,
                                modifier = Modifier.semantics {
                                    contentDescription = diagnosticsLabel
                                },
                            )
                        },
                    )
                    if (diagnosticsEnabled) {
                        UpiDiagnosticsDetails(upiOcrDiagnostics)
                    }
                }
            }
        }
        if (diagnosticsUnlocked) {
            item(key = "unlocked-ocr-diagnostics") {
                GroupedSection(title = stringResource(R.string.settings_debug)) {
                    ListRow(
                        title = stringResource(R.string.settings_diagnostics),
                        subtitle = stringResource(R.string.settings_diagnostics_description),
                        onClick = onDiagnosticsClick,
                    )
                }
            }
        }
    }
}

@Composable
private fun UpiDiagnosticsDetails(diagnostics: UpiOcrDiagnostics?) {
    if (diagnostics == null) {
        Text(
            text = stringResource(R.string.settings_upi_diagnostics_not_run),
            modifier = Modifier.padding(horizontal = AppSpacing.medium, vertical = AppSpacing.small),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        return
    }

    val stageLabel = stringResource(
        when (diagnostics.stage) {
            UpiDiagnosticsStage.SHARE_RECEIVED -> R.string.settings_upi_diag_stage_share_received
            UpiDiagnosticsStage.IMAGE_COPIED -> R.string.settings_upi_diag_stage_image_copied
            UpiDiagnosticsStage.BITMAP_DECODED -> R.string.settings_upi_diag_stage_bitmap_decoded
            UpiDiagnosticsStage.IMAGE_OPENED -> R.string.settings_upi_diag_stage_image_opened
            UpiDiagnosticsStage.OCR_COMPLETE -> R.string.settings_upi_diag_stage_ocr_complete
            UpiDiagnosticsStage.TEXT_RECEIVED -> R.string.settings_upi_diag_stage_text_received
            UpiDiagnosticsStage.PARSED -> R.string.settings_upi_diag_stage_parsed
        },
    )
    val imageOpened = diagnosticResult(diagnostics.imageOpened)
    val bitmapSize = if (diagnostics.bitmapWidthPx != null && diagnostics.bitmapHeightPx != null) {
        stringResource(
            R.string.settings_upi_diag_bitmap_size,
            diagnostics.bitmapWidthPx,
            diagnostics.bitmapHeightPx,
        )
    } else {
        stringResource(R.string.settings_upi_diag_not_reached)
    }
    val ocrText = diagnostics.ocrReturnedText?.let { returnedText ->
        stringResource(
            R.string.settings_upi_diag_ocr_text,
            diagnosticResult(returnedText),
            diagnostics.ocrLineCount ?: 0,
        )
    } ?: stringResource(R.string.settings_upi_diag_not_reached)
    val ocrEngine = diagnostics.ocrEngine ?: stringResource(R.string.settings_upi_diag_not_reached)
    val foundAmount = diagnosticResult(diagnostics.foundAmount)
    val foundPayee = diagnosticResult(diagnostics.foundPayee)
    val foundDate = diagnosticResult(diagnostics.foundDate)
    val status = diagnostics.paymentStatus?.let { paymentStatus ->
        stringResource(
            when (paymentStatus) {
                UpiPaymentStatus.SUCCESS -> R.string.upi_status_success
                UpiPaymentStatus.FAILED -> R.string.upi_status_failed
                UpiPaymentStatus.PENDING -> R.string.upi_status_pending
                UpiPaymentStatus.UNKNOWN -> R.string.upi_status_unknown
            },
        )
    } ?: stringResource(R.string.settings_upi_diag_not_reached)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = AppSpacing.medium, vertical = AppSpacing.small),
        verticalArrangement = Arrangement.spacedBy(AppSpacing.xSmall),
    ) {
        Text(stringResource(R.string.settings_upi_diag_stage, stageLabel), style = MaterialTheme.typography.bodySmall)
        Text(stringResource(R.string.settings_upi_diag_image_opened, imageOpened), style = MaterialTheme.typography.bodySmall)
        Text(stringResource(R.string.settings_upi_diag_bitmap, bitmapSize), style = MaterialTheme.typography.bodySmall)
        Text(stringResource(R.string.settings_upi_diag_engine, ocrEngine), style = MaterialTheme.typography.bodySmall)
        Text(ocrText, style = MaterialTheme.typography.bodySmall)
        Text(
            stringResource(R.string.settings_upi_diag_parser_fields, foundAmount, foundPayee, foundDate),
            style = MaterialTheme.typography.bodySmall,
        )
        Text(stringResource(R.string.settings_upi_diag_status, status), style = MaterialTheme.typography.bodySmall)
        if (diagnostics.failed) {
            Text(
                stringResource(R.string.settings_upi_diag_failed),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
    }
}

@Composable
private fun diagnosticResult(value: Boolean?): String = when (value) {
    true -> stringResource(R.string.settings_upi_diag_yes)
    false -> stringResource(R.string.settings_upi_diag_no)
    null -> stringResource(R.string.settings_upi_diag_not_reached)
}

private const val VERSION_TAP_DEBOUNCE_MILLIS = 500L