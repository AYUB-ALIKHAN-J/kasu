package com.example.expensetracker.ui.preview

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.AccountBalance
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.core.view.WindowCompat
import com.example.expensetracker.R
import com.example.expensetracker.ui.components.AmountText
import com.example.expensetracker.ui.components.EmptyState
import com.example.expensetracker.ui.components.GroupedSection
import com.example.expensetracker.ui.components.ListRow
import com.example.expensetracker.ui.components.PrimaryButton
import com.example.expensetracker.ui.components.ScreenHeader
import com.example.expensetracker.ui.components.SectionLabel
import com.example.expensetracker.ui.components.StatCard
import com.example.expensetracker.ui.theme.AppDimensions
import com.example.expensetracker.ui.theme.AppSpacing
import com.example.expensetracker.ui.theme.ExpenseTrackerTheme

class DesignPreviewActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            DesignPreviewScreen(
                onBack = ::finish,
                onThemeChange = { darkTheme ->
                    WindowCompat.getInsetsController(window, window.decorView).apply {
                        isAppearanceLightStatusBars = !darkTheme
                        isAppearanceLightNavigationBars = !darkTheme
                    }
                },
            )
        }
    }
}

@Composable
private fun DesignPreviewScreen(
    onBack: () -> Unit,
    onThemeChange: (Boolean) -> Unit,
) {
    var darkTheme by rememberSaveable { mutableStateOf(false) }
    val themeSwitchLabel = stringResource(R.string.design_preview_theme_switch)

    androidx.compose.runtime.SideEffect { onThemeChange(darkTheme) }

    ExpenseTrackerTheme(darkTheme = darkTheme, reduceMotion = true) {
        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            topBar = {
                ScreenHeader(
                    title = stringResource(R.string.design_preview_title),
                    navigationContent = {
                        IconButton(onClick = onBack) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                                contentDescription = stringResource(R.string.back),
                            )
                        }
                    },
                )
            },
        ) { innerPadding ->
            Column(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = AppDimensions.minimumTouchTarget)
                        .padding(horizontal = AppSpacing.medium),
                    horizontalArrangement = Arrangement.spacedBy(AppSpacing.small),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.design_preview_light),
                        style = MaterialTheme.typography.bodyLarge,
                    )
                    Switch(
                        checked = darkTheme,
                        onCheckedChange = { darkTheme = it },
                        modifier = Modifier.semantics { contentDescription = themeSwitchLabel },
                    )
                    Text(
                        text = stringResource(R.string.design_preview_dark),
                        style = MaterialTheme.typography.bodyLarge,
                    )
                }
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(
                        horizontal = AppSpacing.medium,
                        vertical = AppSpacing.medium,
                    ),
                    verticalArrangement = Arrangement.spacedBy(AppSpacing.medium),
                ) {
                    item(key = "section-label") {
                        SectionLabel(text = stringResource(R.string.design_preview_section_label))
                    }
                    item(key = "grouped-section") {
                        GroupedSection(title = stringResource(R.string.design_preview_group_title)) {
                            ListRow(
                                title = stringResource(R.string.design_preview_row_title),
                                subtitle = stringResource(R.string.design_preview_row_subtitle),
                                leadingContent = {
                                    Icon(
                                        imageVector = Icons.Outlined.AccountBalance,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(AppDimensions.iconSize),
                                    )
                                },
                                trailingContent = {
                                    AmountText(value = stringResource(R.string.design_preview_amount))
                                },
                            )
                        }
                    }
                    item(key = "stat-card") {
                        StatCard(
                            title = stringResource(R.string.design_preview_stat_title),
                            value = stringResource(R.string.design_preview_amount),
                        )
                    }
                    item(key = "empty-state") {
                        EmptyState(
                            icon = Icons.Outlined.CheckCircle,
                            title = stringResource(R.string.design_preview_empty_title),
                            body = stringResource(R.string.design_preview_empty_body),
                        )
                    }
                    item(key = "primary-button") {
                        PrimaryButton(
                            onClick = {},
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(stringResource(R.string.design_preview_primary_action))
                        }
                    }
                }
            }
        }
    }
}
