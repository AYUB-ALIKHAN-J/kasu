package com.example.expensetracker.data.update

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

class UpdateRepository(
    val currentVersion: String,
    private val stateStore: UpdateStateStore,
    private val releaseDataSource: UpdateReleaseDataSource,
    private val apkDirectory: File,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val currentTimeMillis: () -> Long = System::currentTimeMillis,
) {
    val state: Flow<StoredUpdateState> = stateStore.state

    private val checkMutex = Mutex()

    suspend fun checkForUpdate(force: Boolean): UpdateCheckResult = withContext(ioDispatcher) {
        checkMutex.withLock {
            try {
                val now = currentTimeMillis()
                val previous = stateStore.state.first()
                if (!force && !isDailyUpdateCheckDue(now, previous.lastCheckMillis)) {
                    return@withLock UpdateCheckResult.NotDue
                }

                stateStore.recordCheckAttempt(now)
                val release = releaseDataSource.fetchLatestRelease()
                    ?: return@withLock UpdateCheckResult.Failed
                if (compareVersions(release.version, currentVersion) == null) {
                    return@withLock UpdateCheckResult.Failed
                }

                val dismissedVersion = previous.dismissedVersion
                    ?.takeIf { it == release.version && previous.release?.version == release.version }
                stateStore.saveRelease(release, dismissedVersion)
                UpdateCheckResult.Checked(
                    updateAvailable = isNewerVersion(currentVersion, release.version),
                )
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                UpdateCheckResult.Failed
            }
        }
    }

    suspend fun markLatestUpdateOpened() = withContext(ioDispatcher) {
        val latest = stateStore.state.first().release ?: return@withContext
        if (isNewerVersion(currentVersion, latest.version)) {
            stateStore.dismissVersion(latest.version)
        }
    }

    suspend fun downloadLatestApk(): File = withContext(ioDispatcher) {
        val latest = stateStore.state.first().release
            ?: throw IOException("No release is available to download")
        if (!isNewerVersion(currentVersion, latest.version)) {
            throw IOException("No newer release is available")
        }
        val safeVersion = latest.version.replace(Regex("[^A-Za-z0-9._-]"), "_")
        val destination = File(apkDirectory, "expense-tracker-$safeVersion.apk")
        releaseDataSource.downloadApk(latest.apkUrl, destination)
        destination
    }
}

const val UPDATE_CHECK_INTERVAL_MILLIS = 24 * 60 * 60 * 1000L

fun isDailyUpdateCheckDue(nowMillis: Long, lastCheckMillis: Long): Boolean =
    lastCheckMillis <= 0L ||
        (nowMillis >= lastCheckMillis && nowMillis - lastCheckMillis > UPDATE_CHECK_INTERVAL_MILLIS)

fun compareVersions(left: String, right: String): Int? {
    val leftParts = parseVersion(left) ?: return null
    val rightParts = parseVersion(right) ?: return null
    for (index in 0..2) {
        val comparison = leftParts[index].compareTo(rightParts[index])
        if (comparison != 0) return comparison
    }
    return 0
}

fun isNewerVersion(currentVersion: String, candidateVersion: String): Boolean =
    compareVersions(candidateVersion, currentVersion)?.let { it > 0 } ?: false

private fun parseVersion(version: String): List<Long>? {
    val match = VERSION_PATTERN.matchEntire(version.trim()) ?: return null
    return (1..3).map { index -> match.groups[index]?.value?.toLongOrNull() ?: 0L }
}

private val VERSION_PATTERN = Regex("^v?(\\d+)\\.(\\d+)(?:\\.(\\d+))?(?:[-+][0-9A-Za-z.-]+)?$")