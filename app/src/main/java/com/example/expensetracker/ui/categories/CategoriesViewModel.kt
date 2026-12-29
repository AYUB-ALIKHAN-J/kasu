package com.example.expensetracker.ui.categories

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.expensetracker.data.model.Category
import com.example.expensetracker.data.repository.CategoryRepository
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class CategoriesUiState(
    val categories: List<Category> = emptyList(),
    val isLoading: Boolean = true,
    val deleteError: String? = null,
)

class CategoriesViewModel(private val repo: CategoryRepository) : ViewModel() {

    val uiState: StateFlow<CategoriesUiState> = repo.categories
        .map { CategoriesUiState(categories = it, isLoading = false) }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = CategoriesUiState(),
        )

    fun add(name: String, emoji: String) {
        if (name.isBlank()) return
        viewModelScope.launch { repo.add(name.trim(), emoji.trim().ifBlank { "📁" }) }
    }

    fun delete(category: Category) {
        viewModelScope.launch { repo.delete(category) }
    }

    class Factory(private val repo: CategoryRepository) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            CategoriesViewModel(repo) as T
    }
}
