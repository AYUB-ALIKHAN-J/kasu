package com.example.expensetracker.ui.settings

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
import com.example.expensetracker.R
import com.example.expensetracker.ui.components.GroupedSection
import com.example.expensetracker.ui.components.ListRow
import com.example.expensetracker.ui.components.PrimaryButton
import com.example.expensetracker.ui.components.UpdateDot
import com.example.expensetracker.ui.theme.AppDimensions
import com.example.expensetracker.ui.theme.AppSpacing
import com.example.expensetracker.ui.updates.CheckNowMessage
import com.example.expensetracker.ui.updates.UpdateUiState
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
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
    modifier: Modifier = Modifier,
) {
    val darkAppearanceLabel = stringResource(R.string.settings_dark_appearance)
    val scope = rememberCoroutineScope()
    val currentOnUpdateClick by rememberUpdatedState(onUpdateClick)
    var pendingUpdateNavigation by remember { mutableStateOf<Job?>(null) }

    fun onAppVersionTap() {
        if (updateState.updateAvailable) {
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
    }
}

private const val VERSION_TAP_DEBOUNCE_MILLIS = 500L