package com.example.expensetracker.data.update

data class UpdateRelease(
    val version: String,
    val releaseNotes: String,
    val apkUrl: String,
)

data class StoredUpdateState(
    val lastCheckMillis: Long = 0L,
    val release: UpdateRelease? = null,
    val dismissedVersion: String? = null,
)

sealed interface UpdateCheckResult {
    data class Checked(val updateAvailable: Boolean) : UpdateCheckResult
    data object NotDue : UpdateCheckResult
    data object Failed : UpdateCheckResult
}