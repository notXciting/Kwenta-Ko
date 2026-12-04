package com.kwentako.app.util

import android.content.Context
import com.kwentako.app.R
import com.kwentako.app.data.local.entity.DefaultCategory
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject

/**
 * Gives business logic access to translatable labels it must store (e.g. the name of an
 * seeded category) without depending on Android in unit tests.
 */
interface StringResolver {
    fun defaultCategoryName(category: DefaultCategory): String
    /** The same name in a given language (to rename untouched default categories when it changes). */
    fun defaultCategoryName(category: DefaultCategory, language: AppLanguage): String
}

class AndroidStringResolver @Inject constructor(
    @ApplicationContext private val context: Context,
) : StringResolver {
    override fun defaultCategoryName(category: DefaultCategory): String = context.getString(categoryNameRes(category))

    override fun defaultCategoryName(category: DefaultCategory, language: AppLanguage): String =
        AppLocale.localized(context, language).getString(categoryNameRes(category))
}

@androidx.annotation.StringRes
fun categoryNameRes(category: DefaultCategory): Int =
        when (category) {
            DefaultCategory.RENT -> R.string.category_rent
            DefaultCategory.ELECTRICITY -> R.string.category_electricity
            DefaultCategory.WATER -> R.string.category_water
            DefaultCategory.LABOR -> R.string.category_labor
            DefaultCategory.PACKAGING -> R.string.category_packaging
            DefaultCategory.GAS -> R.string.category_gas
            DefaultCategory.TRANSPORT -> R.string.category_transport
            DefaultCategory.REPAIRS -> R.string.category_repairs
            DefaultCategory.SUPPLIES -> R.string.category_supplies
            DefaultCategory.FEES -> R.string.category_fees
            DefaultCategory.FOOD -> R.string.category_food
            DefaultCategory.OTHER -> R.string.category_other
        }
