package com.example.expensetracker.ui

import android.view.Window
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ReceiptLong
import androidx.compose.material.icons.outlined.Category
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.LightMode
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.expensetracker.AppContainer
import com.example.expensetracker.R
import com.example.expensetracker.ui.categories.CategoriesScreen
import com.example.expensetracker.ui.categories.CategoriesViewModel
import com.example.expensetracker.ui.home.HomeScreen
import com.example.expensetracker.ui.home.HomeViewModel
import com.example.expensetracker.ui.theme.ExpenseTrackerTheme
import com.example.expensetracker.ui.transactions.TransactionEditorScreen
import com.example.expensetracker.ui.transactions.TransactionEditorViewModel
import com.example.expensetracker.ui.transactions.TransactionsScreen
import com.example.expensetracker.ui.transactions.TransactionsViewModel
import kotlinx.coroutines.launch

private data class AppTab(val labelRes: Int, val icon: ImageVector)

private val TABS = listOf(
    AppTab(R.string.tab_home, Icons.Outlined.Home),
    AppTab(R.string.tab_transactions, Icons.AutoMirrored.Outlined.ReceiptLong),
    AppTab(R.string.tab_categories, Icons.Outlined.Category),
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExpenseTrackerApp(window: Window, container: AppContainer) {
    val themeFlow = container.themePreference.isDarkTheme
    val isDarkTheme by themeFlow.collectAsStateWithLifecycle(initialValue = true)
    val scope = rememberCoroutineScope()

    var selectedTabIndex by rememberSaveable { mutableIntStateOf(0) }

    // Bottom sheet state for transaction editor
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var editorEditId by rememberSaveable { mutableLongStateOf(-1L) }
    var showEditor by rememberSaveable { mutableStateOf(false) }
    var editorSessionKey by rememberSaveable { mutableIntStateOf(0) }

    SideEffect {
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = !isDarkTheme
            isAppearanceLightNavigationBars = !isDarkTheme
        }
    }

    ExpenseTrackerTheme(darkTheme = isDarkTheme) {
        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            topBar = {
                CenterAlignedTopAppBar(
                    title = {
                        Text(
                            text = stringResource(R.string.app_name),
                            style = MaterialTheme.typography.titleMedium,
                        )
                    },
                    actions = {
                        IconButton(onClick = {
                            scope.launch { container.themePreference.setDarkTheme(!isDarkTheme) }
                        }) {
                            Icon(
                                imageVector = if (isDarkTheme) Icons.Outlined.LightMode else Icons.Outlined.DarkMode,
                                contentDescription = stringResource(
                                    if (isDarkTheme) R.string.switch_to_light_theme else R.string.switch_to_dark_theme,
                                ),
                            )
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background,
                    ),
                )
            },
            bottomBar = {
                NavigationBar(containerColor = MaterialTheme.colorScheme.surface, tonalElevation = 0.dp) {
                    TABS.forEachIndexed { index, tab ->
                        NavigationBarItem(
                            selected = selectedTabIndex == index,
                            onClick = { selectedTabIndex = index },
                            icon = { Icon(imageVector = tab.icon, contentDescription = null) },
                            label = { Text(text = stringResource(tab.labelRes)) },
                        )
                    }
                }
            },
        ) { innerPadding ->
            AnimatedContent(
                targetState = selectedTabIndex,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                transitionSpec = {
                    fadeIn(animationSpec = spring(stiffness = Spring.StiffnessMediumLow)) togetherWith
                        fadeOut(animationSpec = spring(stiffness = Spring.StiffnessMediumLow))
                },
                label = "tab-content",
            ) { tabIndex ->
                when (tabIndex) {
                    0 -> HomeScreen(
                        viewModel = viewModel(factory = HomeViewModel.Factory(container.transactionRepository)),
                    )
                    1 -> TransactionsScreen(
                        viewModel = viewModel(
                            factory = TransactionsViewModel.Factory(
                                container.transactionRepository,
                                container.categoryRepository,
                            ),
                        ),
                        onAddTransaction = {
                            editorEditId = 0L
                            editorSessionKey++
                            showEditor = true
                        },
                        onEditTransaction = { id ->
                            editorEditId = id
                            editorSessionKey++
                            showEditor = true
                        },
                    )
                    2 -> CategoriesScreen(
                        viewModel = viewModel(factory = CategoriesViewModel.Factory(container.categoryRepository)),
                    )
                }
            }
        }

        if (showEditor) {
            ModalBottomSheet(
                onDismissRequest = { showEditor = false },
                sheetState = sheetState,
            ) {
                val editorVm: TransactionEditorViewModel = viewModel(
                    key = "editor-$editorSessionKey",
                    factory = TransactionEditorViewModel.Factory(
                        container.transactionRepository,
                        container.categoryRepository,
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
    }
}
