package com.example.expensetracker.ui.upi

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.expensetracker.R
import com.example.expensetracker.ui.components.GroupedSection
import com.example.expensetracker.ui.components.ListRow
import com.example.expensetracker.ui.components.PrimaryButton
import com.example.expensetracker.ui.components.ScreenHeader
import com.example.expensetracker.ui.theme.AppSpacing
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.remember

@Composable
internal fun UpiOcrDebugScreen(
    onBack: () -> Unit,
    onHideDiagnostics: () -> Unit,
) {
    val context = LocalContext.current
    val factory = remember(context) { UpiOcrDebugViewModel.Factory(context) }
    val ocrViewModel: UpiOcrDebugViewModel = viewModel(factory = factory)
    val state by ocrViewModel.uiState.collectAsStateWithLifecycle()
    var hideDiagnostics by rememberSaveable { mutableStateOf(false) }
    val imageWidth = state.widthPx
    val imageHeight = state.heightPx
    val errorClassName = state.errorClassName
    val hideDiagnosticsLabel = stringResource(R.string.settings_hide_diagnostics)
    val imagePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
        onResult = { uri -> uri?.let(ocrViewModel::readImage) },
    )

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            ScreenHeader(
                title = stringResource(R.string.upi_ocr_debug_title),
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
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(AppSpacing.medium),
            verticalArrangement = Arrangement.spacedBy(AppSpacing.medium),
        ) {
            item(key = "picker-action") {
                Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.small)) {
                    Text(
                        text = stringResource(R.string.upi_ocr_debug_description),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    PrimaryButton(
                        onClick = {
                            imagePicker.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                            )
                        },
                        enabled = !state.isReading,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(stringResource(R.string.upi_ocr_debug_pick_image))
                    }
                    ListRow(
                        title = hideDiagnosticsLabel,
                        subtitle = stringResource(R.string.settings_hide_diagnostics_description),
                        trailingContent = {
                            Switch(
                                checked = hideDiagnostics,
                                onCheckedChange = { hide ->
                                    hideDiagnostics = hide
                                    if (hide) onHideDiagnostics()
                                },
                                modifier = Modifier.semantics {
                                    contentDescription = hideDiagnosticsLabel
                                },
                            )
                        },
                    )
                    if (state.isReading) {
                        CircularProgressIndicator()
                    }
                }
            }

            if (state.inputPath != null || state.widthPx != null || state.foundText != null) {
                item(key = "ocr-result") {
                    GroupedSection(title = stringResource(R.string.upi_ocr_debug_result_title)) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(AppSpacing.medium),
                            verticalArrangement = Arrangement.spacedBy(AppSpacing.small),
                        ) {
                            state.inputPath?.let { path ->
                                Text(
                                    stringResource(
                                        R.string.upi_ocr_debug_input_path,
                                        stringResource(
                                            when (path) {
                                                OcrInputPath.FILE -> R.string.upi_ocr_debug_file_path
                                                OcrInputPath.BITMAP -> R.string.upi_ocr_debug_bitmap_path
                                                OcrInputPath.NONE -> R.string.upi_ocr_debug_no_path
                                            },
                                        ),
                                    ),
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                            }
                            if (imageWidth != null && imageHeight != null) {
                                Text(
                                    stringResource(
                                        R.string.upi_ocr_debug_dimensions,
                                        imageWidth,
                                        imageHeight,
                                    ),
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                            }
                            state.foundText?.let { found ->
                                Text(
                                    stringResource(
                                        R.string.upi_ocr_debug_text_result,
                                        stringResource(
                                            if (found) R.string.upi_ocr_debug_yes else R.string.upi_ocr_debug_no,
                                        ),
                                        state.lineCount ?: 0,
                                    ),
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                            }
                            if (errorClassName != null) {
                                Text(
                                    stringResource(R.string.upi_ocr_debug_error_class, errorClassName),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.error,
                                )
                                Text(
                                    stringResource(
                                        R.string.upi_ocr_debug_error_message,
                                        state.errorMessage.orEmpty(),
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error,
                                )
                            }
                        }
                    }
                }
            }

            state.recognizedText?.let { rawText ->
                item(key = "ocr-raw-text") {
                    GroupedSection(title = stringResource(R.string.upi_ocr_debug_raw_text_title)) {
                        Text(
                            text = rawText.ifEmpty { stringResource(R.string.upi_ocr_debug_empty_text) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(AppSpacing.medium),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
            }
        }
    }
}
