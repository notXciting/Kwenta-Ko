package com.kwentako.app.usecase

import com.kwentako.app.data.local.entity.DefaultCategory
import com.kwentako.app.domain.usecase.ChangeLanguageUseCase
import com.kwentako.app.testutil.DbTest
import com.kwentako.app.testutil.FakeStrings
import com.kwentako.app.util.AppLanguage
import org.junit.Assert.assertEquals
import org.junit.Test

class ChangeLanguageTest : DbTest() {
    private suspend fun name(key: DefaultCategory) = db.expenseCategoryDao().getBySystemKey(key.name)!!.name

    @Test fun untouchedDefaultCategoriesAreRenamedButHerOwnNamesStay() = test {
        seedDefaults()
        val water = db.expenseCategoryDao().getBySystemKey(DefaultCategory.WATER.name)!!
        db.expenseCategoryDao().update(water.copy(name = "Tubig sa tindahan")) // renamed by the owner
        val change = ChangeLanguageUseCase(tx, db.expenseCategoryDao(), settings, FakeStrings())

        change(AppLanguage.ENGLISH, AppLanguage.FILIPINO)

        assertEquals("Upa", name(DefaultCategory.RENT))
        assertEquals("Gas", name(DefaultCategory.GAS)) // same word in both
        assertEquals("Tubig sa tindahan", name(DefaultCategory.WATER))
        assertEquals("fil", settings.current().languageTag)

        change(AppLanguage.FILIPINO, AppLanguage.ENGLISH)
        assertEquals("Rent", name(DefaultCategory.RENT))
        assertEquals("Tubig sa tindahan", name(DefaultCategory.WATER))
        assertEquals("en", settings.current().languageTag)
    }
}
