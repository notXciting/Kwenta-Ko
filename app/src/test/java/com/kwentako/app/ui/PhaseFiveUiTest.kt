package com.kwentako.app.ui

import android.os.Looper
import androidx.compose.runtime.Composable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.performScrollTo
import androidx.lifecycle.SavedStateHandle
import androidx.test.core.app.ApplicationProvider
import com.kwentako.app.data.export.ReceiptRenderer
import com.kwentako.app.data.export.ReportExporter
import com.kwentako.app.domain.usecase.BuildReportUseCase
import com.kwentako.app.domain.usecase.ExpenseInput
import com.kwentako.app.testutil.DbTest
import com.kwentako.app.testutil.RecordingPages
import com.kwentako.app.testutil.ok
import com.kwentako.app.ui.components.UserMessenger
import com.kwentako.app.ui.lock.AppLock
import com.kwentako.app.ui.lock.LockScreen
import com.kwentako.app.ui.lock.UnlockResult
import com.kwentako.app.ui.screens.reports.ReportsScreen
import com.kwentako.app.ui.screens.reports.ReportsViewModel
import com.kwentako.app.ui.screens.transaction.TransactionDetailScreen
import com.kwentako.app.ui.screens.transaction.TransactionDetailViewModel
import com.kwentako.app.ui.theme.KwentaKoTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Reports, receipts and app lock screens (see UiFlowTest for the Robolectric notes). */
class PhaseFiveUiTest : DbTest() {

    @get:Rule val compose = createComposeRule()
    override val keepDbOpenAfterTest = true

    private val messenger = UserMessenger()
    private val context get() = ApplicationProvider.getApplicationContext<android.content.Context>()

    private val expenseRepo get() = com.kwentako.app.data.repository.ExpenseRepository(db.expenseDao(), db.expenseCategoryDao())

    private fun show(content: @Composable () -> Unit) = compose.setContent { KwentaKoTheme { content() } }

    private fun pumpUntil(timeoutMs: Long = 5_000, condition: () -> Boolean) {
        val end = System.currentTimeMillis() + timeoutMs
        while (true) {
            shadowOf(Looper.getMainLooper()).idle()
            compose.waitForIdle()
            if (condition()) return
            if (System.currentTimeMillis() > end) fail("Condition not met within $timeoutMs ms")
            Thread.sleep(20)
        }
    }

    private fun waitForText(text: String) = pumpUntil { compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }

    private fun withSales(): Long = runBlocking {
        env.seedDefaults()
        val rice = env.rice()
        env.buySacks(rice, env.supplier(), 10.0, 2_500_00)
        env.sellSacks(rice, env.customer(), 2.0, paid = 5_500_00)
        env.expenses.create(ExpenseInput("Electric bill", 1_200_00, env.today, newCategoryName = "Electricity")).ok()
        env.sellSacks(rice, null, 1.0, paid = 2_750_00)
    }

    @Config(qualifiers = "w411dp-h891dp")
    @Test fun reportsShowProfitAndExportAPdf() {
        withSales()
        val build = BuildReportUseCase(db.reportDao(), db.expenseDao())
        val vm = ReportsViewModel(build, ReportExporter(context, RecordingPages()), env.settings, messenger, env.clock)
        show { ReportsScreen(onBack = {}, vm = vm) }
        pumpUntil { vm.report != null }
        assertEquals(8_250_00L, vm.report!!.salesTotal)
        waitForText("Net profit")
        waitForText("₱8,250.00")
        // Preview first (nothing saved yet), then share from the preview
        compose.onNodeWithText("Preview report").performClick()
        pumpUntil { vm.previewPages != null }
        assertTrue(vm.previewPages!!.isNotEmpty())
        assertTrue(!java.io.File(context.cacheDir, "exports/KwentaKo_Report_${env.today}.pdf").exists())
        waitForText("Report preview")
        compose.onNodeWithText("Share PDF").performClick()
        pumpUntil { java.io.File(context.cacheDir, "exports/KwentaKo_Report_${env.today}.pdf").exists() }
    }

    @Config(qualifiers = "w411dp-h891dp")
    @Test fun reportsChartHasATableView() {
        withSales()
        val build = BuildReportUseCase(db.reportDao(), db.expenseDao())
        val vm = ReportsViewModel(build, ReportExporter(context, RecordingPages()), env.settings, messenger, env.clock)
        show { ReportsScreen(onBack = {}, vm = vm) }
        pumpUntil { vm.report != null }
        compose.onNodeWithContentDescription("Chart of sales and expenses. Total sales ₱8,250.00, total expenses ₱1,200.00.").performScrollTo()
        compose.onNodeWithText("Show numbers").performScrollTo().performClick()
        waitForText("Hide numbers")
    }

    @Config(qualifiers = "w411dp-h891dp")
    @Test fun saleOffersAReceipt() {
        val sale = withSales()
        val vm = TransactionDetailViewModel(SavedStateHandle(mapOf("mode" to "SALE", "id" to sale)), db.listingDao(), db.paymentDao(),
            env.payments, env.sales, env.purchases, messenger, expenseRepo, ReceiptRenderer(context, db.listingDao(), RecordingPages()), env.settings, env.clock)
        show { TransactionDetailScreen(onBack = {}, onEdit = { _, _ -> }, onOpenParty = { _, _ -> }, onAddTransport = { _, _ -> }, onOpenExpense = {}, vm = vm) }
        waitForText("Share receipt")
        compose.onNodeWithText("Share receipt").performClick()
        pumpUntil { vm.receiptPreview != null } // shown on screen first, nothing saved
        waitForText("Send picture")
        assertTrue(!java.io.File(context.cacheDir, "exports/KwentaKo_Receipt_$sale.png").exists())
        compose.onNodeWithText("Send picture").performClick()
        pumpUntil { java.io.File(context.cacheDir, "exports/KwentaKo_Receipt_$sale.png").exists() }
    }

    @Test fun appLockUnlocksWithTheRightPinAndCountsWrongTries() {
        val lock = AppLock(env.settings, env.clock)
        runBlocking { lock.setPin("2580") }
        pumpUntil { lock.locked.value != null }
        assertTrue(runBlocking { lock.checkPin("2580") })
        assertEquals(UnlockResult.Wrong(4), runBlocking { lock.unlock("1111") })

        var unlocked = false
        val tried = mutableListOf<String>()
        show {
            LockScreen("Aling Nena Rice Store", biometricEnabled = false, onPin = { pin ->
                tried += pin
                lock.unlock(pin).also { if (it is UnlockResult.Unlocked) unlocked = true }
            }, onBiometric = {}, onBack = {})
        }
        waitForText("Enter your PIN")
        "1234".forEach { compose.onNodeWithText(it.toString()).performClick() }
        waitForText("Wrong PIN. 3 tries left.")
        // Default Robolectric screen is small (320×470 dp): every key must still be reachable.
        "2580".forEach { compose.onNodeWithText(it.toString()).assertIsDisplayed().performClick() }
        pumpUntil { tried.size == 2 }
        assertEquals(listOf("1234", "2580"), tried)
        pumpUntil { unlocked }
        assertEquals(false, lock.locked.value)
    }

    @Test fun lockOutAfterFiveWrongTriesAndTurningOffNeedsThePin() = runBlocking {
        val lock = AppLock(env.settings, env.clock)
        lock.setPin("2580")
        repeat(4) { lock.unlock("0000") }
        assertTrue(lock.unlock("0000") is UnlockResult.Wait)
        assertTrue(lock.unlock("2580") is UnlockResult.Wait) // even the right PIN must wait
        assertFalse(lock.disable("1111"))
        assertTrue(env.settings.current().appLockEnabled)
        assertTrue(lock.disable("2580"))
        assertFalse(env.settings.current().appLockEnabled)
        assertEquals(null, env.settings.current().pinHash)
    }
}
