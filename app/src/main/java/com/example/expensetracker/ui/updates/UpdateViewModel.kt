package com.example.expensetracker.ui.updates

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.expensetracker.data.update.StoredUpdateState
import com.example.expensetracker.data.update.UpdateCheckResult
import com.example.expensetracker.data.update.UpdateRepository
import com.example.expensetracker.data.update.isNewerVersion
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import java.io.IOException

enum class CheckNowMessage {
    UP_TO_DATE,
    UPDATE_AVAILABLE,
}

data class UpdateUiState(
    val currentVersion: String,
    val release: StoredUpdateState = StoredUpdateState(),
    val updateAvailable: Boolean = false,
    val showUpdateDot: Boolean = false,
    val isChecking: Boolean = false,
    val checkNowMessage: CheckNowMessage? = null,
    val isDownloading: Boolean = false,
    val downloadedApk: File? = null,
    val downloadFailed: Boolean = false,
    val installPermissionRequired: Boolean = false,
    val installerLaunchFailed: Boolean = false,
)

private data class UpdateInteractionState(
    val isChecking: Boolean = false,
    val checkNowMessage: CheckNowMessage? = null,
    val isDownloading: Boolean = false,
    val downloadedApk: File? = null,
    val downloadFailed: Boolean = false,
    val installPermissionRequired: Boolean = false,
    val installerLaunchFailed: Boolean = false,
)

class UpdateViewModel(private val repository: UpdateRepository) : ViewModel() {
    private val interaction = MutableStateFlow(UpdateInteractionState())
    private val downloadedApksChannel = Channel<File>(Channel.BUFFERED)
    private var launchCheckRequested = false

    val downloadedApks = downloadedApksChannel.receiveAsFlow()

    val uiState: StateFlow<UpdateUiState> = combine(repository.state, interaction) { stored, ui ->
        val updateAvailable = stored.release?.let {
            isNewerVersion(repository.currentVersion, it.version)
        } ?: false
        UpdateUiState(
            currentVersion = repository.currentVersion,
            release = stored,
            updateAvailable = updateAvailable,
            showUpdateDot = updateAvailable && stored.dismissedVersion != stored.release.version,
            isChecking = ui.isChecking,
            checkNowMessage = ui.checkNowMessage,
            isDownloading = ui.isDownloading,
            downloadedApk = ui.downloadedApk,
            downloadFailed = ui.downloadFailed,
            installPermissionRequired = ui.installPermissionRequired,
            installerLaunchFailed = ui.installerLaunchFailed,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = UpdateUiState(currentVersion = repository.currentVersion),
    )

    fun checkOnLaunch() {
        if (launchCheckRequested) return
        launchCheckRequested = true
        checkForUpdate(force = false, showResult = false)
    }

    fun checkNow() {
        checkForUpdate(force = true, showResult = true)
    }

    private fun checkForUpdate(force: Boolean, showResult: Boolean) {
        if (interaction.value.isChecking) return
        viewModelScope.launch {
            interaction.update { it.copy(isChecking = true) }
            try {
                when (val result = repository.checkForUpdate(force)) {
                    is UpdateCheckResult.Checked -> if (showResult) {
                        interaction.update {
                            it.copy(
                                checkNowMessage = if (result.updateAvailable) {
                                    CheckNowMessage.UPDATE_AVAILABLE
                                } else {
                                    CheckNowMessage.UP_TO_DATE
                                },
                            )
                        }
                    }
                    UpdateCheckResult.Failed,
                    UpdateCheckResult.NotDue,
                    -> Unit
                }
            } finally {
                interaction.update { it.copy(isChecking = false) }
            }
        }
    }

    fun markLatestUpdateOpened() {
        viewModelScope.launch { repository.markLatestUpdateOpened() }
    }

    fun downloadLatestApk() {
        if (interaction.value.isDownloading) return
        viewModelScope.launch {
            interaction.update {
                it.copy(
                    isDownloading = true,
                    downloadFailed = false,
                    installerLaunchFailed = false,
                    installPermissionRequired = false,
                )
            }
            try {
                val file = repository.downloadLatestApk()
                interaction.update { it.copy(downloadedApk = file) }
                downloadedApksChannel.send(file)
            } catch (error: CancellationException) {
                throw error
            } catch (error: IOException) {
                interaction.update { it.copy(downloadFailed = true) }
            } finally {
                interaction.update { it.copy(isDownloading = false) }
            }
        }
    }

    fun onInstallPermissionRequired() {
        interaction.update { it.copy(installPermissionRequired = true, installerLaunchFailed = false) }
    }

    fun onInstallPermissionSettingsReturned(granted: Boolean) {
        interaction.update { it.copy(installPermissionRequired = !granted) }
    }

    fun onInstallerLaunchFailed() {
        interaction.update { it.copy(installerLaunchFailed = true) }
    }

    fun onInstallerOpened() {
        interaction.update {
            it.copy(
                installPermissionRequired = false,
                installerLaunchFailed = false,
            )
        }
    }

    override fun onCleared() {
        downloadedApksChannel.close()
        super.onCleared()
    }

    class Factory(private val repository: UpdateRepository) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            UpdateViewModel(repository) as T
    }
}