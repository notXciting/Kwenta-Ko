package com.kwentako.app.domain.usecase

import com.kwentako.app.data.local.TransactionRunner
import com.kwentako.app.data.local.dao.ExpenseCategoryDao
import com.kwentako.app.data.local.entity.DefaultCategory
import com.kwentako.app.data.repository.SettingsRepository
import com.kwentako.app.util.AppLanguage
import com.kwentako.app.util.StringResolver
import javax.inject.Inject

/**
 * Switches the app language. The default expense categories were saved with names in the old
 * language, so the ones the owner never renamed are renamed to the new language too ("Rent" becomes
 * "Upa"). A category she renamed herself is left exactly as she wrote it.
 */
class ChangeLanguageUseCase @Inject constructor(
    private val tx: TransactionRunner,
    private val categoryDao: ExpenseCategoryDao,
    private val settings: SettingsRepository,
    private val strings: StringResolver,
) {
    suspend operator fun invoke(from: AppLanguage, to: AppLanguage) {
        if (from == to) return
        tx.run {
            DefaultCategory.entries.forEach { key ->
                val category = categoryDao.getBySystemKey(key.name) ?: return@forEach
                val newName = strings.defaultCategoryName(key, to)
                if (category.name != strings.defaultCategoryName(key, from) || category.name == newName) return@forEach
                val clash = categoryDao.findByName(newName)
                if (clash == null || clash.id == category.id) categoryDao.update(category.copy(name = newName))
            }
        }
        settings.update { it.copy(languageTag = to.tag) }
    }
}
