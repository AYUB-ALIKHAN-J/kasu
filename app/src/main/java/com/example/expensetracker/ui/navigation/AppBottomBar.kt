package com.example.expensetracker.ui.navigation

import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsBottomHeight
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ReceiptLong
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.EmojiEvents
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.layout.WindowInsets
import com.example.expensetracker.R
import com.example.expensetracker.ui.components.UpdateDot
import com.example.expensetracker.ui.theme.AppDimensions
import kotlin.math.roundToInt

private data class TabItem(
    val destination: MainTab,
    val label: String,
    val icon: ImageVector,
    val slotIndex: Int,
)

@Composable
fun AppBottomBar(
    selectedTab: MainTab,
    reduceMotion: Boolean,
    updateAvailable: Boolean,
    onTabSelected: (MainTab) -> Unit,
    onAddClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val tabItems = listOf(
        TabItem(MainTab.Home, stringResource(R.string.tab_home), Icons.Outlined.Home, 0),
        TabItem(
            MainTab.Transactions,
            stringResource(R.string.tab_transactions),
            Icons.AutoMirrored.Outlined.ReceiptLong,
            1,
        ),
        TabItem(MainTab.Goals, stringResource(R.string.tab_goals), Icons.Outlined.EmojiEvents, 3),
        TabItem(MainTab.Settings, stringResource(R.string.tab_settings), Icons.Outlined.Settings, 4),
    )
    val selectedSlot = tabItems.first { it.destination == selectedTab }.slotIndex

    Surface(
        modifier = modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.background,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
    ) {
        Column {
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(AppDimensions.bottomBarContentHeight),
            ) {
                val slotWidth = maxWidth / 5
                val targetOffset = slotWidth * selectedSlot
                val pillOffset by animateDpAsState(
                    targetValue = targetOffset,
                    animationSpec = if (reduceMotion) {
                        snap()
                    } else {
                        spring(
                            dampingRatio = Spring.DampingRatioNoBouncy,
                            stiffness = Spring.StiffnessMediumLow,
                        )
                    },
                    label = "selected-tab-pill",
                )

                Box(
                    modifier = Modifier
                        .offset { IntOffset(pillOffset.roundToPx(), 0) }
                        .size(width = slotWidth, height = AppDimensions.navigationPillHeight)
                        .align(Alignment.CenterStart)
                        .background(MaterialTheme.colorScheme.primaryContainer, CircleShape),
                )

                Row(modifier = Modifier.fillMaxSize()) {
                    tabItems.take(2).forEach { item ->
                        NavigationSlot(
                            item = item,
                            selected = item.destination == selectedTab,
                            showUpdateDot = updateAvailable && item.destination == MainTab.Settings,
                            onClick = { onTabSelected(item.destination) },
                            modifier = Modifier.width(slotWidth),
                        )
                    }
                    CenterAddSlot(
                        reduceMotion = reduceMotion,
                        onClick = onAddClick,
                        modifier = Modifier.width(slotWidth),
                    )
                    tabItems.drop(2).forEach { item ->
                        NavigationSlot(
                            item = item,
                            selected = item.destination == selectedTab,
                            showUpdateDot = updateAvailable && item.destination == MainTab.Settings,
                            onClick = { onTabSelected(item.destination) },
                            modifier = Modifier.width(slotWidth),
                        )
                    }
                }
            }
            Spacer(modifier = Modifier.windowInsetsBottomHeight(WindowInsets.navigationBars))
        }
    }
}

@Composable
private fun NavigationSlot(
    item: TabItem,
    selected: Boolean,
    showUpdateDot: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val updateDescription = if (showUpdateDot) {
        stringResource(R.string.update_version_badge_description)
    } else {
        null
    }
    Column(
        modifier = modifier
            .fillMaxHeight()
            .semantics {
                this.selected = selected
                if (updateDescription != null) stateDescription = updateDescription
            }
            .selectable(selected = selected, onClick = onClick, role = Role.Tab),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box {
            Icon(
                imageVector = item.icon,
                contentDescription = null,
                tint = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                modifier = Modifier.size(AppDimensions.iconSize),
            )
            if (showUpdateDot) {
                UpdateDot(modifier = Modifier.align(Alignment.TopEnd))
            }
        }
        Text(
            text = item.label,
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = AppDimensions.navigationLabelTextSize,
            ),
            color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Clip,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun CenterAddSlot(
    reduceMotion: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed && !reduceMotion) 0.94f else 1f,
        animationSpec = if (reduceMotion) {
            snap()
        } else {
            spring(
                dampingRatio = Spring.DampingRatioNoBouncy,
                stiffness = Spring.StiffnessMedium,
            )
        },
        label = "add-button-press",
    )
    val view = LocalView.current

    Box(modifier = modifier.fillMaxHeight(), contentAlignment = Alignment.Center) {
        IconButton(
            onClick = {
                view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                onClick()
            },
            modifier = Modifier
                .offset(y = -AppDimensions.centerActionLift)
                .size(AppDimensions.centerActionSize)
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                },
            interactionSource = interactionSource,
            shape = CircleShape,
            colors = IconButtonDefaults.filledIconButtonColors(
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
            ),
        ) {
            Icon(
                imageVector = Icons.Outlined.Add,
                contentDescription = stringResource(R.string.add_transaction),
                modifier = Modifier.size(AppDimensions.iconSize),
            )
        }
    }
}