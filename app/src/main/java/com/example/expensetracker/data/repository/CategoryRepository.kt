package com.example.expensetracker.data.repository

import com.example.expensetracker.data.db.CategoryDao
import com.example.expensetracker.data.db.CategoryEntity
import com.example.expensetracker.data.model.Category
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

open class CategoryRepository(private val dao: CategoryDao?) {

    open val categories: Flow<List<Category>> = dao?.observeAll()?.map { list ->
        list.map { it.toDomain() }
    } ?: kotlinx.coroutines.flow.flowOf(emptyList())

    open suspend fun add(name: String, emoji: String): Long =
        dao?.insert(CategoryEntity(name = name, emoji = emoji, isSeeded = false)) ?: 0L

    /** Returns false if the category is seeded (protected). */
    open suspend fun delete(category: Category): Boolean {
        if (category.isSeeded) return false
        val entity = dao?.getById(category.id) ?: return false
        dao.delete(entity)
        return true
    }

    private fun CategoryEntity.toDomain() = Category(
        id = id,
        name = name,
        emoji = emoji,
        isSeeded = isSeeded,
    )
}
