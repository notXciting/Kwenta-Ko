package com.kwentako.app.testutil

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.kwentako.app.data.local.RoomTransactionRunner
import com.kwentako.app.data.local.db.KwentaKoDatabase
import com.kwentako.app.data.local.entity.DefaultCategory
import com.kwentako.app.data.repository.AppSettings
import com.kwentako.app.data.repository.SettingsRepository
import com.kwentako.app.domain.model.SaveResult
import com.kwentako.app.domain.usecase.AddExpenseUseCase
import com.kwentako.app.domain.usecase.AddPaymentUseCase
import com.kwentako.app.domain.usecase.AdjustStockUseCase
import com.kwentako.app.domain.usecase.ApplyTransportCostUseCase
import com.kwentako.app.domain.usecase.ItemInput
import com.kwentako.app.domain.usecase.LineInput
import com.kwentako.app.domain.usecase.ManageExpenseCategoryUseCase
import com.kwentako.app.domain.usecase.ManagePartyUseCase
import com.kwentako.app.domain.usecase.PartyInput
import com.kwentako.app.domain.usecase.PurchaseInput
import com.kwentako.app.domain.usecase.RecordPurchaseUseCase
import com.kwentako.app.domain.usecase.RecordSaleUseCase
import com.kwentako.app.domain.usecase.SaleInput
import com.kwentako.app.domain.usecase.SaveItemUseCase
import com.kwentako.app.domain.usecase.SeedDefaultsUseCase
import com.kwentako.app.domain.usecase.StockLedger
import com.kwentako.app.domain.usecase.UnitInput
import com.kwentako.app.util.AppClock
import com.kwentako.app.util.StringResolver
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Before
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.util.concurrent.Executors

class FixedClock(var today: LocalDate = LocalDate.of(2026, 12, 1)) : AppClock {
    private var millis = 1_000_000L
    override fun today(): LocalDate = today
    override fun nowMillis(): Long = ++millis // strictly increasing so delete timestamps differ
}

class FakeSettingsRepository : SettingsRepository {
    private val state = MutableStateFlow(AppSettings())
    override val settings: StateFlow<AppSettings> = state
    override suspend fun update(transform: (AppSettings) -> AppSettings) { state.value = transform(state.value) }
}

class FakeStrings : StringResolver {
    override fun defaultCategoryName(category: DefaultCategory) = when (category) {
        DefaultCategory.LABOR -> "Labor/Salary"
        DefaultCategory.PACKAGING -> "Packaging/Sacks"
        DefaultCategory.FEES -> "Fees/Permits"
        DefaultCategory.FOOD -> "Food/Snacks"
        else -> category.name.lowercase().replaceFirstChar { it.uppercase() }
    }

    override fun defaultCategoryName(category: DefaultCategory, language: com.kwentako.app.util.AppLanguage) =
        if (language == com.kwentako.app.util.AppLanguage.ENGLISH) defaultCategoryName(category)
        else when (category) {
            DefaultCategory.GAS -> "Gas" // the same word in both languages
            DefaultCategory.RENT -> "Upa"
            else -> "Fil " + defaultCategoryName(category)
        }
}

/** Rice sold by the 50 kg sack or by the kilo; stock is kept in kg. */
data class Rice(val itemId: Long, val sackId: Long, val kiloId: Long)

/** All use cases wired to a fresh in-memory database, like Hilt does in the app. */
class TestEnv(val db: KwentaKoDatabase) {
    val clock = FixedClock()
    val settings = FakeSettingsRepository()
    val strings = FakeStrings()
    val tx = RoomTransactionRunner(db)
    private val stock = StockLedger(db.itemDao(), db.stockDao(), clock)
    val transport = ApplyTransportCostUseCase(tx, db.purchaseDao(), db.expenseDao(), stock, settings)
    val sales = RecordSaleUseCase(tx, db.saleDao(), db.customerDao(), db.paymentDao(), stock, clock)
    val purchases = RecordPurchaseUseCase(tx, db.purchaseDao(), db.supplierDao(), db.paymentDao(), stock, transport, clock)
    val payments = AddPaymentUseCase(tx, db.paymentDao(), db.saleDao(), db.purchaseDao(), clock)
    val items = SaveItemUseCase(tx, db.itemDao(), db.stockDao(), stock, clock)
    val adjustStock = AdjustStockUseCase(tx, db.itemDao(), db.stockDao(), stock, clock)
    val parties = ManagePartyUseCase(tx, db.customerDao(), db.supplierDao(), clock)
    val categories = ManageExpenseCategoryUseCase(tx, db.expenseCategoryDao())
    val seedDefaults = SeedDefaultsUseCase(tx, db.expenseCategoryDao(), strings)
    val expenses = AddExpenseUseCase(
        tx, db.expenseDao(), db.expenseCategoryDao(), db.saleDao(), db.purchaseDao(), categories, transport, clock,
    )

    val today: LocalDate get() = clock.today

    // ---- fixtures -------------------------------------------------------------------------

    suspend fun rice(): Rice {
        val id = items.create(
            ItemInput(
                name = "Dinorado Rice", baseUnit = "kg", lowStockThreshold = 100.0,
                units = listOf(
                    UnitInput(unitName = "Sack 50kg", conversionToBaseUnit = 50.0, defaultBuyPrice = 2_500_00, defaultSellPrice = 2_750_00),
                    UnitInput(unitName = "Kilo", conversionToBaseUnit = 1.0, defaultBuyPrice = 50_00, defaultSellPrice = 56_00),
                ),
            )
        ).ok()
        val units = db.itemDao().getUnits(id)
        return Rice(id, units.first { it.conversionToBaseUnit == 50.0 }.id, units.first { it.conversionToBaseUnit == 1.0 }.id)
    }

    suspend fun supplier(name: String = "Mang Jose Rice Trading") = parties.saveSupplier(null, PartyInput(name)).ok()
    suspend fun customer(name: String = "Aling Maria") = parties.saveCustomer(null, PartyInput(name)).ok()

    suspend fun buySacks(rice: Rice, supplierId: Long, sacks: Double, costPerSack: Long, paid: Long = 0, date: LocalDate = today) =
        purchases.create(PurchaseInput(supplierId, date, listOf(LineInput(rice.itemId, rice.sackId, sacks, costPerSack))), paid).ok()

    suspend fun sellSacks(rice: Rice, customerId: Long?, sacks: Double, pricePerSack: Long = 2_750_00, paid: Long = 0, date: LocalDate = today, fee: Long = 0) =
        sales.create(SaleInput(customerId, date, listOf(LineInput(rice.itemId, rice.sackId, sacks, pricePerSack)), deliveryFeeCharged = fee), paid).ok()

    suspend fun item(id: Long) = requireNotNull(db.itemDao().getById(id))
    suspend fun sale(id: Long) = requireNotNull(db.saleDao().getById(id))
    suspend fun purchase(id: Long) = requireNotNull(db.purchaseDao().getById(id))

    /** The stock ledger must always add up to the item's current stock. */
    suspend fun assertLedgerMatches(itemId: Long) =
        assertEquals("ledger sum vs stock", item(itemId).currentStock, db.stockDao().sumMovements(itemId), 0.0001)
}

fun <T> SaveResult<T>.ok(): T = when (this) {
    is SaveResult.Success -> value
    is SaveResult.Invalid -> { fail("Expected success but got $errors"); throw IllegalStateException() }
}

fun SaveResult<*>.errors() = (this as? SaveResult.Invalid)?.errors ?: run { fail("Expected Invalid but was $this"); emptyList() }

/** Base class for tests that need a real (in-memory) Room database. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
abstract class DbTest {
    protected lateinit var db: KwentaKoDatabase
    protected lateinit var env: TestEnv

    /**
     * Screen tests keep their database open: their hand-made ViewModels are never cleared, so a
     * screen may still query for a few seconds after the test. Closing the database under it makes
     * that query fail and the error is blamed on the next test. Each test gets a fresh in-memory
     * database anyway, so leaving the old one open is harmless.
     */
    protected open val keepDbOpenAfterTest = false

    @Before
    fun openDb() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), KwentaKoDatabase::class.java)
            .setTransactionExecutor(Executors.newSingleThreadExecutor { r -> Thread(r, "room-tx").apply { isDaemon = true } })
            .allowMainThreadQueries()
            .build()
        // Open now, on this thread. If a screen's background query opened it lazily while closeDb()
        // runs, Room's open and close locks can deadlock and the test run hangs forever.
        db.openHelper.writableDatabase
        env = TestEnv(db)
    }

    @After
    fun closeDb() {
        if (!keepDbOpenAfterTest) db.close()
    }

    protected fun test(block: suspend TestEnv.() -> Unit) = runBlocking { env.block() }
}
