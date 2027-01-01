package com.example.expensetracker.ui.navigation

import androidx.navigation3.runtime.NavKey
import kotlinx.serialization.Serializable

@Serializable
data object HomeDestination : NavKey

@Serializable
data object TransactionsDestination : NavKey

@Serializable
data object GoalsDestination : NavKey

@Serializable
data object SettingsDestination : NavKey

@Serializable
data object AccountsDestination : NavKey

@Serializable
data object UpdateDestination : NavKey

@Serializable
data class PaymentReviewDestination(val queueId: String) : NavKey

@Serializable
data class CategoriesDestination(val origin: CategoriesOrigin) : NavKey

@Serializable
enum class CategoriesOrigin {
    Transactions,
    Settings,
}

enum class MainTab {
    Home,
    Transactions,
    Goals,
    Settings,
}