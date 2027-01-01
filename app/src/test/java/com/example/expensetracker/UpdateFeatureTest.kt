package com.example.expensetracker

import com.example.expensetracker.data.update.StoredUpdateState
import com.example.expensetracker.data.update.UpdateRelease
import com.example.expensetracker.data.update.UpdateReleaseDataSource
import com.example.expensetracker.data.update.UpdateRepository
import com.example.expensetracker.data.update.UpdateStateStore
import com.example.expensetracker.data.update.compareVersions
import com.example.expensetracker.data.update.isDailyUpdateCheckDue
import com.example.expensetracker.data.update.isNewerVersion
import com.example.expensetracker.data.update.parseLatestReleaseResponse
import com.example.expensetracker.ui.updates.UpdateViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import java.io.File
import java.io.IOException
import java.net.UnknownHostException
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class UpdateFeatureTest {
    private val dispatcher = StandardTestDispatcher()

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `compares numeric version components rather than lexicographic text`() {
        assertTrue(isNewerVersion("v1.9.0", "v1.10.0"))
        assertEquals(1, compareVersions("v1.10.0", "v1.9.0"))
        assertFalse(isNewerVersion("v1.10.0", "v1.9.0"))
    }

    @Test
    fun `daily check is due only after more than 24 hours`() {
        val now = 3 * DAY_MILLIS
        assertFalse(isDailyUpdateCheckDue(now, now - DAY_MILLIS))
        assertTrue(isDailyUpdateCheckDue(now, now - DAY_MILLIS - 1L))
        assertTrue(isDailyUpdateCheckDue(now, 0L))
        assertFalse(isDailyUpdateCheckDue(now, now + 1L))
    }

    @Test
    fun `null release ends in a safe silent check state`() = assertFailedCheckIsSafe {
        parseLatestReleaseResponse("null")
    }

    @Test
    fun `missing release tag ends in a safe silent check state`() = assertFailedCheckIsSafe {
        parseLatestReleaseResponse(
            """{"assets":[{"name":"sample.apk","browser_download_url":"https://example.invalid/sample.apk"}]}""",
        )
    }

    @Test
    fun `missing apk asset ends in a safe silent check state`() = assertFailedCheckIsSafe {
        parseLatestReleaseResponse("""{"tag_name":"v9.9.9","assets":[]}""")
    }

    @Test
    fun `malformed release version ends in a safe silent check state`() = assertFailedCheckIsSafe {
        UpdateRelease(
            version = "not-a-version",
            releaseNotes = "synthetic fixture",
            apkUrl = "https://example.invalid/sample.apk",
        )
    }

    @Test
    fun `network failure ends in a safe silent check state`() = assertFailedCheckIsSafe {
        throw UnknownHostException("synthetic network failure")
    }

    @Test
    fun `missing internet permission ends in a safe silent check state`() = assertFailedCheckIsSafe {
        throw SecurityException("synthetic missing internet permission")
    }

    private fun assertFailedCheckIsSafe(
        release: suspend () -> UpdateRelease?,
    ) = runTest(dispatcher) {
        val now = DAY_MILLIS + 10L
        val store = MemoryUpdateStateStore(StoredUpdateState(lastCheckMillis = 1L))
        val repository = UpdateRepository(
            currentVersion = "1.0.0",
            stateStore = store,
            releaseDataSource = FakeReleaseDataSource(release),
            apkDirectory = Files.createTempDirectory("update-apks").toFile(),
            ioDispatcher = dispatcher,
            currentTimeMillis = { now },
        )
        val viewModel = UpdateViewModel(repository)

        viewModel.checkNow()
        advanceUntilIdle()

        assertEquals(now, store.state.value.lastCheckMillis)
        assertFalse(viewModel.uiState.value.isChecking)
        assertFalse(viewModel.uiState.value.updateAvailable)
        assertNull(viewModel.uiState.value.checkNowMessage)
        assertFalse(viewModel.uiState.value.downloadFailed)
    }

    private class FakeReleaseDataSource(
        private val release: suspend () -> UpdateRelease?,
    ) : UpdateReleaseDataSource {
        override suspend fun fetchLatestRelease(): UpdateRelease? = release()

        override suspend fun downloadApk(url: String, destination: File) {
            throw IOException("Not used by update check tests")
        }
    }

    private class MemoryUpdateStateStore(initialState: StoredUpdateState) : UpdateStateStore {
        private val mutableState = MutableStateFlow(initialState)
        override val state = mutableState.asStateFlow()

        override suspend fun recordCheckAttempt(timestampMillis: Long) {
            mutableState.value = mutableState.value.copy(lastCheckMillis = timestampMillis)
        }

        override suspend fun saveRelease(release: UpdateRelease, dismissedVersion: String?) {
            mutableState.value = mutableState.value.copy(
                release = release,
                dismissedVersion = dismissedVersion,
            )
        }

        override suspend fun dismissVersion(version: String) {
            mutableState.value = mutableState.value.copy(dismissedVersion = version)
        }
    }

    private companion object {
        const val DAY_MILLIS = 24 * 60 * 60 * 1000L
    }
}
