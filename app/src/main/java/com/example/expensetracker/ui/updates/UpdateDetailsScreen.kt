package com.example.expensetracker.ui.updates

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.example.expensetracker.R
import com.example.expensetracker.ui.theme.AppSpacing
import java.io.File

@Composable
fun UpdateDetailsScreen(
    state: UpdateUiState,
    onDownload: () -> Unit,
    onOpenInstaller: (File) -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(AppSpacing.medium),
        verticalArrangement = Arrangement.spacedBy(AppSpacing.medium),
    ) {
        item(key = "update-version") {
            Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.xSmall)) {
                Text(
                    text = stringResource(R.string.update_new_version, state.release.release?.version.orEmpty()),
                    style = MaterialTheme.typography.titleLarge,
                )
                Text(
                    text = stringResource(R.string.update_current_version, state.currentVersion),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        item(key = "release-notes-title") {
            Text(
                text = stringResource(R.string.update_release_notes),
                style = MaterialTheme.typography.titleMedium,
            )
        }
        item(key = "release-notes") {
            Text(
                text = state.release.release?.releaseNotes
                    ?.takeIf(String::isNotBlank)
                    ?: stringResource(R.string.update_no_release_notes),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        item(key = "download-update") {
            Button(
                onClick = onDownload,
                enabled = !state.isDownloading && state.updateAvailable,
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (state.isDownloading) {
                    CircularProgressIndicator()
                } else {
                    Text(stringResource(R.string.update_download))
                }
            }
        }
        state.downloadedApk?.let { apkFile ->
            item(key = "open-installer") {
                Button(
                    onClick = { onOpenInstaller(apkFile) },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(stringResource(R.string.update_open_installer))
                }
            }
        }
        if (state.downloadFailed) {
            item(key = "download-error") {
                Text(
                    text = stringResource(R.string.update_download_failed),
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(horizontal = AppSpacing.small),
                )
            }
        }
        if (state.installPermissionRequired) {
            item(key = "install-permission-help") {
                Text(
                    text = stringResource(R.string.update_install_permission_help),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (state.installerLaunchFailed) {
            item(key = "installer-error") {
                Text(
                    text = stringResource(R.string.update_installer_failed),
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
    }
}