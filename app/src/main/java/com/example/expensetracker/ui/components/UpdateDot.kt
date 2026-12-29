package com.example.expensetracker.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.example.expensetracker.ui.theme.AppDimensions

@Composable
fun UpdateDot(
    contentDescription: String? = null,
    modifier: Modifier = Modifier,
) {
    val describedModifier = if (contentDescription == null) {
        modifier
    } else {
        modifier.semantics { this.contentDescription = contentDescription }
    }
    Box(
        modifier = describedModifier
            .size(AppDimensions.updateDotSize)
            .background(MaterialTheme.colorScheme.error, CircleShape),
    )
}