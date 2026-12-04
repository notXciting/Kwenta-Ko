package com.kwentako.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.lifecycle.SavedStateHandle
import androidx.test.core.app.ApplicationProvider
import com.kwentako.app.data.local.entity.SaleStatus
import com.kwentako.app.data.repository.ExpenseRepository
import com.kwentako.app.data.repository.InventoryRepository
import com.kwentako.app.data.repository.PartyRepository
import com.kwentako.app.util.ReceiptStorage
import com.kwentako.app.domain.usecase.ExpenseInput
import com.kwentako.app.testutil.DbTest
import com.kwentako.app.testutil.RecordingPages
import com.kwentako.app.testutil.ok
import com.kwentako.app.ui.components.UserMessenger
import com.kwentako.app.ui.screens.balances.BalancesScreen
import com.kwentako.app.ui.screens.balances.BalancesViewModel
import com.kwentako.app.ui.screens.expense.CategoriesScreen
import com.kwentako.app.ui.screens.expense.CategoriesViewModel
import com.kwentako.app.ui.screens.expense.ExpenseEditorScreen
import com.kwentako.app.ui.screens.expense.ExpenseEditorViewModel
import com.kwentako.app.ui.screens.expense.ExpenseListScreen
import com.kwentako.app.ui.screens.expense.ExpenseListViewModel
import com.kwentako.app.ui.screens.home.HomeScreen
import com.kwentako.app.ui.screens.home.HomeViewModel
import com.kwentako.app.ui.screens.inventory.ItemDetailScreen
import com.kwentako.app.ui.screens.inventory.ItemDetailViewModel
import com.kwentako.app.ui.screens.inventory.ItemEditScreen
import com.kwentako.app.ui.screens.inventory.ItemEditViewModel
import com.kwentako.app.ui.screens.inventory.ItemListScreen
import com.kwentako.app.ui.screens.inventory.ItemListViewModel
import com.kwentako.app.ui.screens.onboarding.OnboardingScreen
import com.kwentako.app.ui.screens.onboarding.OnboardingViewModel
import com.kwentako.app.ui.screens.party.PartyDetailScreen
import com.kwentako.app.ui.screens.party.PartyDetailViewModel
import com.kwentako.app.ui.screens.party.PartyListScreen
import com.kwentako.app.ui.screens.party.PartyListViewModel
import com.kwentako.app.ui.screens.settings.SettingsScreen
import com.kwentako.app.ui.screens.settings.SettingsViewModel
import com.kwentako.app.ui.screens.transaction.TransactionDetailScreen
import com.kwentako.app.ui.screens.transaction.TransactionDetailViewModel
import com.kwentako.app.ui.screens.transaction.TransactionEditorScreen
import com.kwentako.app.ui.screens.transaction.TransactionEditorViewModel
import com.kwentako.app.ui.screens.transaction.TransactionsScreen
import com.kwentako.app.ui.screens.transaction.TransactionsViewModel
import com.kwentako.app.ui.theme.KwentaKoTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import android.os.Looper
import org.robolectric.Shadows.shadowOf
import org.junit.Rule
import org.junit.Test
import org.robolectric.annotation.Config
import androidx.navigation.compose.rememberNavController

/**
 * Drives real screens (Robolectric + Compose) against the in-memory database:
 * full flows for the most important tasks, and a render check of every Phase 2 screen.
 *
 * Tests that open dialogs run at Robolectric's default screen size: at larger qualifiers even a
 * stock Material3 OutlinedTextField inside a stock AlertDialog never goes idle under Robolectric.
 * Long lists use a phone-sized screen so their rows are composed.
 */
class UiFlowTest : DbTest() {

    @get:Rule val compose = createComposeRule()
    override val keepDbOpenAfterTest = true

    private val messenger = UserMessenger()
    private val context get() = ApplicationProvider.getApplicationContext<android.content.Context>()
    private val inventory get() = InventoryRepository(db.itemDao(), db.stockDao(), db.purchaseDao())
    private val parties get() = PartyRepository(db.customerDao(), db.supplierDao(), db.paymentDao())
    private val expenseRepo get() = ExpenseRepository(db.expenseDao(), db.expenseCategoryDao())
    private val receipts get() = ReceiptStorage(context)

    private fun show(content: @Composable () -> Unit) = compose.setContent { KwentaKoTheme { content() } }
    /**
     * Waits for [condition] while pumping the Robolectric main looper. Room hands coroutines back to
     * the main thread through it, and Compose's own waitUntil does not always drain it.
     */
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

    @Test fun recordSaleThroughTheEditor() {
        val (rice, customer) = runBlocking {
            val r = env.rice()
            env.buySacks(r, env.supplier(), 10.0, 2_500_00)
            r to env.customer()
        }
        val vm = TransactionEditorViewModel(
            SavedStateHandle(mapOf("mode" to "SALE", "id" to -1L, "partyId" to customer)),
            inventory, parties, env.parties, env.sales, env.purchases, db.saleDao(), db.purchaseDao(), messenger, env.clock,
        )
        var saved: Long? = null
        show { TransactionEditorScreen(onBack = {}, onSaved = { _, id, _ -> saved = id }, onAddItem = {}, vm = vm) }

        waitForText("Aling Maria")
        pumpUntil { vm.items.value.isNotEmpty() }
        compose.onNodeWithText("Choose item").performClick()
        compose.onNodeWithText("Dinorado Rice").performClick()
        waitForText("₱2,750.00")
        compose.onNodeWithText("Cost ₱2,500.00 · Profit ₱250.00 (9%)").assertExists() // margin hint
        compose.onNodeWithText("Fully paid").performScrollTo().performClick()
        compose.onNodeWithText("Save").performScrollTo().performClick()
        pumpUntil { saved != null || vm.error != null }
        assertEquals(null, vm.error?.resolve(context))

        runBlocking {
            val sale = env.sale(saved!!)
            assertEquals(SaleStatus.PAID, sale.status)
            assertEquals(customer, sale.customerId)
            assertEquals(450.0, env.item(rice.itemId).currentStock, 0.0)
        }
    }

    @Test fun walkInUtangIsRefusedWithAFriendlyMessage() {
        runBlocking { env.buySacks(env.rice(), env.supplier(), 10.0, 2_500_00) }
        val vm = TransactionEditorViewModel(
            SavedStateHandle(mapOf("mode" to "SALE", "id" to -1L, "partyId" to -1L)),
            inventory, parties, env.parties, env.sales, env.purchases, db.saleDao(), db.purchaseDao(), messenger, env.clock,
        )
        show { TransactionEditorScreen(onBack = {}, onSaved = { _, _, _ -> }, onAddItem = {}, vm = vm) }
        pumpUntil { vm.items.value.isNotEmpty() }
        compose.onNodeWithText("Choose item").performClick()
        compose.onNodeWithText("Dinorado Rice").performClick()
        compose.onNodeWithText("Save").performScrollTo().performClick()
        waitForText("Choose a customer to record utang")
    }

    @Test fun addExpenseWithNewCategory() {
        runBlocking { env.seedDefaults() }
        val vm = ExpenseEditorViewModel(SavedStateHandle(mapOf("id" to -1L)), expenseRepo, db.expenseDao(), env.expenses, messenger, receipts, db.listingDao(), db.expenseCategoryDao(), env.clock)
        var done = false
        show { ExpenseEditorScreen(onBack = {}, onSaved = { done = true }, onManageCategories = {}, vm = vm) }
        waitForText("Rent")
        compose.onNode(hasSetTextAction() and hasText("What was it for? (e.g. Ice for delivery)")).performTextInput("Ice for delivery")
        compose.onNode(hasSetTextAction() and hasText("Amount")).performTextInput("150")
        compose.onNodeWithText("New category").performScrollTo().performClick()
        compose.onNode(hasSetTextAction() and hasText("Category name")).performTextInput("Ice")
        compose.onNodeWithText("Save").performScrollTo().performClick()
        pumpUntil { done || vm.error != null }
        assertEquals(null, vm.error?.resolve(context))
        runBlocking {
            val totals = db.expenseDao().categoryTotals(env.today, env.today)
            assertEquals(150_00L, totals.single { it.categoryName == "Ice" }.total)
        }
    }

    @Config(qualifiers = "w411dp-h891dp")
    @Test fun homeShowsTodayNumbers() {
        runBlocking {
            val rice = env.rice()
            env.buySacks(rice, env.supplier(), 10.0, 2_500_00)
            env.sellSacks(rice, env.customer(), 2.0, paid = 1_000_00)
            env.settings.update { it.copy(notificationPromptShown = true) } // the permission screen would cover Home
        }
        val vm = HomeViewModel(db.listingDao(), db.itemDao(), db.expenseDao(), parties, env.settings, env.clock)
        show { HomeScreen(rememberNavController(), vm) }
        waitForText("₱5,500.00") // today's sales
        compose.onNodeWithText("Profit today: ₱500.00").assertExists() // 2 × (2,750 − 2,500)
        compose.onAllNodesWithText("₱4,500.00").fetchSemanticsNodes().let { assertTrue(it.isNotEmpty()) } // to receive
        compose.onNodeWithText("₱25,000.00").assertExists() // to pay
    }

    @Test fun homeAsksForNotificationsOnceAfterSetup() {
        val vm = HomeViewModel(db.listingDao(), db.itemDao(), db.expenseDao(), parties, env.settings, env.clock)
        show { HomeScreen(rememberNavController(), vm) }
        // The permission request is made once and remembered, so she is not asked on every visit.
        pumpUntil { runBlocking { env.settings.current().notificationPromptShown } }
    }

    // ---- render checks: every screen opens with data without crashing --------------------

    private fun withData(): Triple<com.kwentako.app.testutil.Rice, Long, Long> = runBlocking {
        env.seedDefaults()
        val rice = env.rice()
        val supplier = env.supplier()
        env.buySacks(rice, supplier, 10.0, 2_500_00)
        val customer = env.customer()
        val sale = env.sellSacks(rice, customer, 2.0, paid = 1_000_00)
        env.expenses.create(ExpenseInput(name = "Electric bill", amount = 2_000_00, date = env.today, newCategoryName = "Electricity")).ok()
        Triple(rice, customer, sale)
    }

    @Test fun rendersSaleDetail() {
        val (_, _, sale) = withData()
        val vm = TransactionDetailViewModel(SavedStateHandle(mapOf("mode" to "SALE", "id" to sale)), db.listingDao(), db.paymentDao(),
            env.payments, env.sales, env.purchases, messenger, expenseRepo,
            com.kwentako.app.data.export.ReceiptRenderer(context, db.listingDao(), RecordingPages()), env.settings, env.clock)
        show { TransactionDetailScreen(onBack = {}, onEdit = { _, _ -> }, onOpenParty = { _, _ -> }, onAddTransport = { _, _ -> }, onOpenExpense = {}, vm = vm) }
        waitForText("Aling Maria")
        compose.onNodeWithText("Partial").assertExists()
        compose.onNodeWithText("2 × Sack 50kg @ ₱2,750.00").assertExists()
    }

    @Test fun rendersCustomerDetailAndBalances() {
        val (_, customer, _) = withData()
        val vm = PartyDetailViewModel(SavedStateHandle(mapOf("kind" to "CUSTOMER", "id" to customer)), parties, db.listingDao(),
            db.customerDao(), db.supplierDao(), env.parties, env.payments, messenger, env.settings, env.clock)
        show { PartyDetailScreen(onBack = {}, onOpenTxn = { _, _ -> }, onNewTxn = { _, _ -> }, vm = vm) }
        waitForText("Owes you")
        compose.onNodeWithText("Send reminder").assertExists()
        compose.onAllNodesWithText("₱4,500.00").fetchSemanticsNodes().let { assertTrue(it.isNotEmpty()) }
        compose.onNodeWithText("Receive Payment").performClick()
        waitForText("Pay full balance")
    }

    @Test fun rendersBalances() {
        withData()
        show { BalancesScreen(onBack = {}, onOpen = { _, _ -> }, vm = BalancesViewModel(SavedStateHandle(mapOf("tab" to "SUPPLIER")), parties, env.clock)) }
        waitForText("Mang Jose Rice Trading")
    }

    @Config(qualifiers = "w411dp-h891dp")
    @Test fun rendersInventoryScreens() {
        val (rice, _, _) = withData()
        show {
            ItemDetailScreen(onBack = {}, onEdit = {}, vm = ItemDetailViewModel(SavedStateHandle(mapOf("id" to rice.itemId)), inventory, env.adjustStock, env.items, messenger, env.clock))
        }
        waitForText("8 × Sack 50kg") // 500 − 100 kg
        compose.onNodeWithText("Average cost per kg").assertExists()
    }

    @Test fun rendersItemListAndEditor() {
        withData()
        show { ItemListScreen(onBack = {}, onOpen = {}, onAdd = {}, vm = ItemListViewModel(inventory)) }
        waitForText("8 × Sack 50kg")
    }

    @Test fun rendersItemEditor() {
        val (rice, _, _) = withData()
        show { ItemEditScreen(onBack = {}, onSaved = {}, vm = ItemEditViewModel(SavedStateHandle(mapOf("id" to rice.itemId)), db.itemDao(), env.items, env.settings, messenger)) }
        waitForText("Sack 50kg")
    }

    @Test fun rendersTransactionsHistory() {
        withData()
        val vm = TransactionsViewModel(db.listingDao(), inventory, env.clock)
        show { TransactionsScreen(onOpen = { _, _ -> }, vm = vm) }
        pumpUntil { vm.rows.value?.isNotEmpty() == true }
        // Robolectric's synthetic tap misses Material3 SegmentedButton; use its accessibility click.
        compose.onNodeWithText("Purchases").performSemanticsAction(SemanticsActions.OnClick)
        pumpUntil { vm.filter.value.mode == com.kwentako.app.ui.navigation.TxnMode.PURCHASE }
        pumpUntil { vm.rows.value?.firstOrNull()?.name == "Mang Jose Rice Trading" }
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Mang Jose Rice Trading"))
    }

    @Config(qualifiers = "w411dp-h891dp")
    @Test fun rendersExpenseListAndDrillDown() {
        withData()
        show { ExpenseListScreen(onOpen = {}, onAdd = {}, vm = ExpenseListViewModel(expenseRepo, env.expenses, messenger, env.clock)) }
        waitForText("Electric bill")
        compose.onAllNodesWithText("Electricity")[0].performClick()
    }

    @Test fun rendersCategories() {
        withData()
        show { CategoriesScreen(onBack = {}, vm = CategoriesViewModel(expenseRepo, env.categories, messenger)) }
        waitForText("Gas") // Gas and Transport are first in the list
        compose.onNodeWithText("Transport").assertExists()
    }

    private fun settingsVm() = SettingsViewModel(
        env.settings, env.transport, com.kwentako.app.ui.lock.AppLock(env.settings, env.clock),
        com.kwentako.app.domain.usecase.ChangeLanguageUseCase(env.tx, env.db.expenseCategoryDao(), env.settings, com.kwentako.app.testutil.FakeStrings()),
        androidx.test.core.app.ApplicationProvider.getApplicationContext(),
    )

    @Test fun languageChoicesAreShownInTheirOwnWords() {
        show { SettingsScreen(onBack = {}, onManageCategories = {}, vm = settingsVm()) }
        waitForText("Daily reminders")
        compose.onNodeWithText("Filipino (Tagalog)").performScrollTo().assertExists()
        compose.onNodeWithText("English").assertExists()
    }

    @Test fun rendersSettings() {
        show { SettingsScreen(onBack = {}, onManageCategories = {}, vm = settingsVm()) }
        waitForText("Daily reminders")
        compose.onNodeWithText("8:00 AM").assertExists()
        compose.onNodeWithText("Evening reminder to log the day").performScrollTo()
        compose.onNodeWithText("Include transport cost in item cost").performScrollTo().assertExists()
    }

    @Test fun choosingAColorThemeIsSavedAndAboutShowsTheDeveloper() {
        show { SettingsScreen(onBack = {}, onManageCategories = {}, vm = settingsVm()) }
        waitForText("Palay Green")
        listOf("Bigas Gold", "Dagat Blue", "High Contrast (easiest to read)").forEach { compose.onNodeWithText(it).performScrollTo().assertExists() }
        compose.onNodeWithText("Ube Purple").performScrollTo().performClick()
        pumpUntil { runBlocking { env.settings.current().colorTheme } == com.kwentako.app.data.repository.ColorTheme.UBE }
        compose.onNodeWithText("Developer").performScrollTo().assertExists()
        compose.onNodeWithText("Jee").assertExists()
        compose.onNodeWithText("About").assertExists()
        compose.onNodeWithText("About KwentaKo").assertDoesNotExist()
    }

    @Test fun recurringReminderOpensAPrefilledCopy() {
        val id = runBlocking {
            env.seedDefaults()
            val rent = db.expenseCategoryDao().findByName("Rent")!!.id
            env.expenses.create(ExpenseInput(name = "Rent", amount = 5_000_00, date = env.today.minusMonths(1), categoryId = rent,
                isRecurring = true, recurringInterval = com.kwentako.app.data.local.entity.RecurringInterval.MONTHLY)).ok()
        }
        val vm = ExpenseEditorViewModel(SavedStateHandle(mapOf("id" to -1L, "copyFrom" to id)), expenseRepo, db.expenseDao(), env.expenses, messenger, receipts, db.listingDao(), db.expenseCategoryDao(), env.clock)
        var done = false
        show { ExpenseEditorScreen(onBack = {}, onSaved = { done = true }, onManageCategories = {}, vm = vm) }
        pumpUntil { vm.amount == "5000.00" && vm.name == "Rent" }
        assertEquals(env.today, vm.date) // dated today, not last month
        compose.onNodeWithText("Save").performScrollTo().performClick()
        pumpUntil { done }
        runBlocking { assertEquals(10_000_00L, db.expenseDao().totals(env.today.minusMonths(1), env.today).total) }
    }

    @Test fun rendersPartyList() {
        withData()
        show { PartyListScreen(onBack = {}, onOpen = { _, _ -> }, vm = PartyListViewModel(SavedStateHandle(mapOf("kind" to "SUPPLIER")), parties, env.parties, messenger)) }
        waitForText("Mang Jose Rice Trading")
    }

    @Test fun onboardingCreatesFirstItem() {
        val vm = OnboardingViewModel(context, env.settings, env.items)
        var finished: Boolean? = null
        show { OnboardingScreen(onFinished = { finished = it }, vm = vm) }
        waitForText("Welcome to KwentaKo")
        compose.onNode(hasSetTextAction() and hasText("Business name")).performTextInput("Aling Nena Rice Store")
        compose.onNodeWithText("Next").performClick()
        compose.onNode(hasSetTextAction() and hasText("Item name (e.g. Dinorado Rice)")).performTextInput("Dinorado")
        compose.onNode(hasSetTextAction() and hasText("Buying price per Sack")).performTextInput("2500")
        compose.onNode(hasSetTextAction() and hasText("Sack in stock now")).performScrollTo().performTextInput("4")
        compose.onNodeWithText("Save and continue").performScrollTo().performClick()
        waitForText("All set!")
        compose.onNodeWithText("Start using KwentaKo").performClick()
        pumpUntil { finished == false }
        runBlocking {
            assertEquals("Aling Nena Rice Store", env.settings.current().businessName)
            assertTrue(env.settings.current().onboardingDone)
            val item = db.itemDao().observeActiveWithUnits("").first().single()
            assertEquals(200.0, item.item.currentStock, 0.0)
            assertEquals(5000.0, item.item.averageCost, 0.0001)
            assertEquals(setOf("Sack 50kg", "kg"), item.units.map { it.unitName }.toSet())
        }
    }
}
