package com.example.expensetracker.ui

import android.content.ActivityNotFoundException
import android.content.Intent
import android.view.Window
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.ui.NavDisplay
import com.example.expensetracker.AppContainer
import com.example.expensetracker.BuildConfig
import com.example.expensetracker.R
import com.example.expensetracker.ui.categories.CategoriesScreen
import com.example.expensetracker.ui.categories.CategoriesViewModel
import com.example.expensetracker.ui.accounts.AccountsScreen
import com.example.expensetracker.ui.accounts.AccountsViewModel
import com.example.expensetracker.ui.components.ScreenHeader
import com.example.expensetracker.ui.goals.GoalsScreen
import com.example.expensetracker.ui.home.HomeScreen
import com.example.expensetracker.ui.home.HomeViewModel
import com.example.expensetracker.ui.navigation.AppBottomBar
import com.example.expensetracker.ui.navigation.CategoriesDestination
import com.example.expensetracker.ui.navigation.CategoriesOrigin
import com.example.expensetracker.ui.navigation.AccountsDestination
import com.example.expensetracker.ui.navigation.GoalsDestination
import com.example.expensetracker.ui.navigation.HomeDestination
import com.example.expensetracker.ui.navigation.MainTab
import com.example.expensetracker.ui.navigation.SettingsDestination
import com.example.expensetracker.ui.navigation.TransactionsDestination
import com.example.expensetracker.ui.navigation.UpdateDestination
import com.example.expensetracker.ui.navigation.rememberReduceMotionPreference
import com.example.expensetracker.ui.settings.SettingsScreen
import com.example.expensetracker.ui.theme.ExpenseTrackerTheme
import com.example.expensetracker.ui.theme.AppSpacing
import com.example.expensetracker.ui.transactions.TransactionEditorScreen
import com.example.expensetracker.ui.transactions.TransactionEditorViewModel
import com.example.expensetracker.ui.transactions.TransactionsScreen
import com.example.expensetracker.ui.transactions.TransactionsViewModel
import com.example.expensetracker.ui.updates.UpdateDetailsScreen
import com.example.expensetracker.ui.updates.UpdateInstaller
import com.example.expensetracker.ui.updates.UpdateViewModel
import com.example.expensetracker.ui.upi.IncomingUpiShare
import com.example.expensetracker.ui.upi.UpiCaptureViewModel
import com.example.expensetracker.ui.upi.UpiReviewPhase
import com.example.expensetracker.ui.upi.UpiReviewSheet
import com.example.expensetracker.ui.upi.UpiOcrDebugActivity
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.StateFlow
import java.io.File
import java.io.IOException

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExpenseTrackerApp(
    window: Window,
    container: AppContainer,
    incomingShare: StateFlow<IncomingUpiShare?>,
    onShareHandled: (Long) -> Unit,
) {
    val themeFlow = container.themePreference.isDarkTheme
    val isDarkTheme by themeFlow.collectAsStateWithLifecycle(initialValue = true)
    val upiDiagnosticsEnabled by container.themePreference.isUpiOcrDiagnosticsEnabled
        .collectAsStateWithLifecycle(initialValue = false)
    val diagnosticsUnlocked by container.themePreference.isDiagnosticsUnlocked
        .collectAsStateWithLifecycle(initialValue = false)
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val backStack = rememberNavBackStack(HomeDestination)
    val currentDestination = backStack.lastOrNull()
    val reduceMotion = rememberReduceMotionPreference()
    val updateViewModel: UpdateViewModel = viewModel(
        factory = UpdateViewModel.Factory(container.updateRepository),
    )
    val upiCaptureViewModel: UpiCaptureViewModel = viewModel(
        factory = UpiCaptureViewModel.Factory(
            context = context,
            categoryRepository = container.categoryRepository,
            accountRepository = container.accountRepository,
            captureRepository = container.upiCaptureRepository,
            ioDispatcher = container.ioDispatcher,
            queueStore = container.upiShareQueueStore,
        ),
    )
    val sharedIntent by incomingShare.collectAsStateWithLifecycle()
    val updateState by updateViewModel.uiState.collectAsStateWithLifecycle()
    val upiOcrDiagnostics by upiCaptureViewModel.diagnostics.collectAsStateWithLifecycle()
    val updateInstaller = remember(context) { UpdateInstaller(context) }
    val installSettingsLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) {
        updateViewModel.onInstallPermissionSettingsReturned(updateInstaller.canInstallPackages())
    }

    LaunchedEffect(upiCaptureViewModel, upiDiagnosticsEnabled) {
        upiCaptureViewModel.setDiagnosticsEnabled(upiDiagnosticsEnabled)
    }

    LaunchedEffect(updateViewModel, updateInstaller, installSettingsLauncher) {
        updateViewModel.checkOnLaunch()
        updateViewModel.downloadedApks.collect { apk ->
            requestUpdateInstallation(apk, updateInstaller, installSettingsLauncher, updateViewModel)
        }
    }

    // Bottom sheet state for transaction editor
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = false)
    var editorEditId by rememberSaveable { mutableLongStateOf(-1L) }
    var showEditor by rememberSaveable { mutableStateOf(false) }
    var editorSessionKey by rememberSaveable { mutableIntStateOf(0) }
    val upiSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var showUpiReview by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(sharedIntent?.id) {
        sharedIntent?.let { share ->
            showUpiReview = true
            upiCaptureViewModel.onShareReceived(share, upiDiagnosticsEnabled)
            onShareHandled(share.id)
        }
    }

    fun openEditor(transactionId: Long = 0L) {
        editorEditId = transactionId
        editorSessionKey++
        showEditor = true
    }

    fun selectTab(tab: MainTab) {
        val destination: NavKey = when (tab) {
            MainTab.Home -> HomeDestination
            MainTab.Transactions -> TransactionsDestination
            MainTab.Goals -> GoalsDestination
            MainTab.Settings -> SettingsDestination
        }
        backStack.clear()
        backStack.add(destination)
    }

    SideEffect {
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = !isDarkTheme
            isAppearanceLightNavigationBars = !isDarkTheme
        }
    }

    ExpenseTrackerTheme(darkTheme = isDarkTheme, reduceMotion = reduceMotion) {
        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            topBar = {
                ScreenHeader(
                    title = stringResource(
                        when (currentDestination) {
                            is HomeDestination -> R.string.tab_home
                            is TransactionsDestination -> R.string.tab_transactions
                            is GoalsDestination -> R.string.tab_goals
                            is SettingsDestination -> R.string.tab_settings
                            is AccountsDestination -> R.string.accounts_title
                            is UpdateDestination -> R.string.update_title
                            is CategoriesDestination -> R.string.tab_categories
                            else -> R.string.app_name
                        },
                    ),
                    navigationContent = if (
                        currentDestination is CategoriesDestination ||
                        currentDestination is UpdateDestination ||
                        currentDestination is AccountsDestination
                    ) {
                        {
                            IconButton(onClick = { backStack.removeLastOrNull() }) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                                    contentDescription = stringResource(R.string.back),
                                )
                            }
                        }
                    } else {
                        null
                    },
                )
            },
            bottomBar = {
                AppBottomBar(
                    selectedTab = currentDestination.toMainTab(),
                    reduceMotion = reduceMotion,
                    updateAvailable = updateState.showUpdateDot,
                    onTabSelected = ::selectTab,
                    onAddClick = { openEditor() },
                )
            },
        ) { innerPadding ->
            NavDisplay(
                backStack = backStack,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                transitionSpec = {
                    fadeIn(
                        animationSpec = if (reduceMotion) snap() else spring(stiffness = Spring.StiffnessMediumLow),
                    ) togetherWith fadeOut(
                        animationSpec = if (reduceMotion) snap() else spring(stiffness = Spring.StiffnessMediumLow),
                    )
                },
                popTransitionSpec = {
                    fadeIn(
                        animationSpec = if (reduceMotion) snap() else spring(stiffness = Spring.StiffnessMediumLow),
                    ) togetherWith fadeOut(
                        animationSpec = if (reduceMotion) snap() else spring(stiffness = Spring.StiffnessMediumLow),
                    )
                },
                entryProvider = entryProvider {
                    entry<HomeDestination> {
                        HomeScreen(
                            viewModel = viewModel(
                                factory = HomeViewModel.Factory(
                                    container.transactionRepository,
                                    container.accountRepository,
                                    container.upiShareQueueStore,
                                ),
                            ),
                            onOpenQueueItem = { id ->
                                upiCaptureViewModel.onQueueReview(id)
                                showUpiReview = true
                            },
                            onOpenTransaction = ::openEditor,
                            onDismissQueueItem = { id -> scope.launch { container.upiShareQueueStore.dismiss(id) } },
                        )
                    }
                    entry<TransactionsDestination> {
                        TransactionsScreen(
                            viewModel = viewModel(
                                factory = TransactionsViewModel.Factory(
                                    container.transactionRepository,
                                    container.categoryRepository,
                                ),
                            ),
                            onEditTransaction = ::openEditor,
                        )
                    }
                    entry<GoalsDestination> { GoalsScreen() }
                    entry<SettingsDestination> {
                        SettingsScreen(
                            isDarkTheme = isDarkTheme,
                            onDesignPreviewClick = if (BuildConfig.DEBUG) {
                                {
                                    context.startActivity(
                                        Intent().setClassName(
                                            context,
                                            "com.example.expensetracker.ui.preview.DesignPreviewActivity",
                                        ),
                                    )
                                }
                            } else {
                                null
                            },
                            onAccountsClick = { backStack.add(AccountsDestination) },
                            updateState = updateState,
                            onDarkThemeChange = { dark ->
                                scope.launch { container.themePreference.setDarkTheme(dark) }
                            },
                            onCheckNow = updateViewModel::checkNow,
                            onUpdateClick = {
                                updateViewModel.markLatestUpdateOpened()
                                backStack.add(UpdateDestination)
                            },
                            onCategoriesClick = {
                                backStack.add(CategoriesDestination(CategoriesOrigin.Settings))
                            },
                            diagnosticsUnlocked = diagnosticsUnlocked,
                            onDiagnosticsUnlock = {
                                scope.launch { container.themePreference.setDiagnosticsUnlocked(true) }
                            },
                            onDiagnosticsClick = {
                                context.startActivity(Intent(context, UpiOcrDebugActivity::class.java))
                            },
                            diagnosticsEnabled = BuildConfig.DEBUG && upiDiagnosticsEnabled,
                            upiOcrDiagnostics = if (BuildConfig.DEBUG) upiOcrDiagnostics else null,
                            onDiagnosticsEnabledChange = if (BuildConfig.DEBUG) {
                                { enabled ->
                                    scope.launch {
                                        container.themePreference.setUpiOcrDiagnosticsEnabled(enabled)
                                    }
                                }
                            } else {
                                null
                            },
                        )
                    }
                    entry<CategoriesDestination> {
                        CategoriesScreen(
                            viewModel = viewModel(
                                factory = CategoriesViewModel.Factory(container.categoryRepository),
                            ),
                        )
                    }
                    entry<AccountsDestination> {
                        AccountsScreen(
                            viewModel = viewModel(
                                factory = AccountsViewModel.Factory(container.accountRepository),
                            ),
                        )
                    }
                    entry<UpdateDestination> {
                        UpdateDetailsScreen(
                            state = updateState,
                            onDownload = updateViewModel::downloadLatestApk,
                            onOpenInstaller = { apk ->
                                requestUpdateInstallation(
                                    apk,
                                    updateInstaller,
                                    installSettingsLauncher,
                                    updateViewModel,
                                )
                            },
                        )
                    }
                },
            )
        }

        if (showEditor) {
            ModalBottomSheet(
                onDismissRequest = { showEditor = false },
                sheetState = sheetState,
                dragHandle = { BottomSheetDefaults.DragHandle() },
            ) {
                val editorVm: TransactionEditorViewModel = viewModel(
                    key = "editor-$editorSessionKey",
                    factory = TransactionEditorViewModel.Factory(
                        container.transactionRepository,
                        container.categoryRepository,
                        container.accountRepository,
                        editorEditId,
                    ),
                )
                TransactionEditorScreen(
                    viewModel = editorVm,
                    onDone = {
                        scope.launch { sheetState.hide() }.invokeOnCompletion { showEditor = false }
                    },
                )
            }
        }

        if (showUpiReview) {
            ModalBottomSheet(
                onDismissRequest = {
                    upiCaptureViewModel.cancelReview()
                    showUpiReview = false
                },
                sheetState = upiSheetState,
                dragHandle = { BottomSheetDefaults.DragHandle() },
            ) {
                val state by upiCaptureViewModel.uiState.collectAsStateWithLifecycle()
                if (state.phase == UpiReviewPhase.PROCESSING) {
                    androidx.compose.foundation.layout.Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(AppSpacing.large),
                        verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(AppSpacing.medium),
                    ) {
                        androidx.compose.material3.CircularProgressIndicator()
                        androidx.compose.material3.Text(stringResource(R.string.upi_processing))
                    }
                } else {
                    UpiReviewSheet(
                        viewModel = upiCaptureViewModel,
                        onCancel = {
                            upiCaptureViewModel.cancelReview()
                            scope.launch { upiSheetState.hide() }.invokeOnCompletion { showUpiReview = false }
                        },
                        onSaved = {
                            scope.launch { upiSheetState.hide() }.invokeOnCompletion { showUpiReview = false }
                        },
                    )
                }
            }
        }
    }
}

private fun NavKey?.toMainTab(): MainTab = when (this) {
    is TransactionsDestination -> MainTab.Transactions
    is GoalsDestination -> MainTab.Goals
    is SettingsDestination -> MainTab.Settings
    is UpdateDestination -> MainTab.Settings
    is AccountsDestination -> MainTab.Settings
    is CategoriesDestination -> when (origin) {
        CategoriesOrigin.Transactions -> MainTab.Transactions
        CategoriesOrigin.Settings -> MainTab.Settings
    }
    else -> MainTab.Home
}

private fun requestUpdateInstallation(
    apk: File,
    installer: UpdateInstaller,
    installSettingsLauncher: ActivityResultLauncher<Intent>,
    viewModel: UpdateViewModel,
) {
    if (!installer.canInstallPackages()) {
        viewModel.onInstallPermissionRequired()
        try {
            installSettingsLauncher.launch(installer.unknownSourcesSettingsIntent())
        } catch (_: ActivityNotFoundException) {
            viewModel.onInstallerLaunchFailed()
        }
        return
    }

    try {
        installer.openInstaller(apk)
        viewModel.onInstallerOpened()
    } catch (_: ActivityNotFoundException) {
        viewModel.onInstallerLaunchFailed()
    } catch (_: SecurityException) {
        viewModel.onInstallerLaunchFailed()
    } catch (_: IllegalArgumentException) {
        viewModel.onInstallerLaunchFailed()
    } catch (_: IOException) {
        viewModel.onInstallerLaunchFailed()
    }
}
