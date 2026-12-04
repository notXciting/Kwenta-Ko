package com.kwentako.app.util

import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.os.LocaleList
import com.kwentako.app.MainActivity
import java.util.Locale

/** The languages the app is translated into. [tag] is a BCP-47 language tag. */
enum class AppLanguage(val tag: String) {
    ENGLISH("en"),
    FILIPINO("fil");

    val locale: Locale get() = Locale.forLanguageTag(tag)

    companion object {
        fun of(tag: String?): AppLanguage = entries.firstOrNull { it.tag == tag } ?: ENGLISH
    }
}

/**
 * Applies the language chosen in Settings to the whole app (screens, notifications, receipts, PDF
 * reports), whatever the phone's own language is.
 *
 * The choice is kept in plain SharedPreferences because it must be read synchronously while the app
 * starts, before anything else (Settings' DataStore copy is only for showing it on screen).
 */
object AppLocale {
    private const val PREFS = "kwentako_locale"
    private const val KEY = "language"

    fun current(context: Context): AppLanguage =
        AppLanguage.of(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null))

    fun save(context: Context, language: AppLanguage) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, language.tag).commit()
    }

    /** [base] with the chosen language; used in attachBaseContext of the app and the activity. */
    fun wrap(base: Context): Context {
        val language = current(base)
        Locale.setDefault(language.locale) // dates and month names follow too
        return localized(base, language)
    }

    /** A context whose strings are in [language] (also used to read the other language's names). */
    fun localized(context: Context, language: AppLanguage): Context {
        val config = Configuration(context.resources.configuration)
        config.setLocales(LocaleList(language.locale))
        return context.createConfigurationContext(config)
    }

    /** Starts the app fresh so every part of it (including notifications) uses the new language. */
    fun restart(context: Context) {
        val intent = Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        context.startActivity(intent)
        Runtime.getRuntime().exit(0)
    }
}
