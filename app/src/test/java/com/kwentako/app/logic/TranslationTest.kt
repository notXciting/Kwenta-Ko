package com.kwentako.app.logic

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.kwentako.app.R
import com.kwentako.app.data.local.entity.DefaultCategory
import com.kwentako.app.util.AppLanguage
import com.kwentako.app.util.AppLocale
import com.kwentako.app.util.categoryNameRes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/** Filipino must cover every English string, with the same placeholders, so no screen is half-translated. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class TranslationTest {
    private val res = File("src/main/res")

    /** name -> text of every translatable <string> and <plurals> item ("name#quantity"). */
    private fun strings(files: List<File>): Map<String, String> = buildMap {
        files.forEach { file ->
            val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
            val strings = doc.getElementsByTagName("string")
            for (i in 0 until strings.length) {
                val e = strings.item(i) as Element
                if (e.getAttribute("translatable") != "false") put(e.getAttribute("name"), e.textContent)
            }
            val plurals = doc.getElementsByTagName("plurals")
            for (i in 0 until plurals.length) {
                val p = plurals.item(i) as Element
                val items = p.getElementsByTagName("item")
                for (j in 0 until items.length) {
                    val item = items.item(j) as Element
                    put(p.getAttribute("name") + "#" + item.getAttribute("quantity"), item.textContent)
                }
            }
        }
    }

    private fun placeholders(text: String) = Regex("""%\d+\$[sd]|%%""").findAll(text).map { it.value }.sorted().toList()

    @Test fun filipinoCoversEveryEnglishStringWithTheSamePlaceholders() {
        val english = strings(res.resolve("values").listFiles { f -> f.name.startsWith("strings") }!!.toList())
        val filipino = strings(listOf(res.resolve("values-b+fil/strings.xml")))
        assertTrue("English strings not found", english.size > 400)
        assertEquals("Missing in Filipino", emptySet<String>(), english.keys - filipino.keys)
        assertEquals("Only in Filipino (removed from English?)", emptySet<String>(), filipino.keys - english.keys)
        val mismatched = english.keys.filter { placeholders(english.getValue(it)) != placeholders(filipino.getValue(it)) }
        assertEquals("Placeholders differ", emptyList<String>(), mismatched)
    }

    @Test fun androidPicksTheChosenLanguage() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val fil = AppLocale.localized(app, AppLanguage.FILIPINO)
        val en = AppLocale.localized(app, AppLanguage.ENGLISH)
        assertEquals("Bagong Benta", fil.getString(R.string.action_new_sale))
        assertEquals("New Sale", en.getString(R.string.action_new_sale))
        assertEquals("Upa", fil.getString(categoryNameRes(DefaultCategory.RENT)))
        assertEquals("3 araw na mula sa huling backup.", fil.resources.getQuantityString(R.plurals.notice_backup_days, 3, 3))
        // The choice is remembered and read back synchronously at startup.
        AppLocale.save(app, AppLanguage.FILIPINO)
        assertEquals(AppLanguage.FILIPINO, AppLocale.current(app))
        assertEquals("Bagong Benta", AppLocale.wrap(app).getString(R.string.action_new_sale))
        AppLocale.save(app, AppLanguage.ENGLISH)
        java.util.Locale.setDefault(java.util.Locale.US)
    }
}
