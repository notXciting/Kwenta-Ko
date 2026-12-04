package com.kwentako.app.usecase

import android.graphics.BitmapFactory
import androidx.test.core.app.ApplicationProvider
import com.kwentako.app.data.export.ReceiptRenderer
import com.kwentako.app.data.export.ReportExporter
import com.kwentako.app.data.local.entity.DefaultCategory
import com.kwentako.app.domain.usecase.BuildReportUseCase
import com.kwentako.app.domain.usecase.ExpenseInput
import com.kwentako.app.domain.usecase.Report
import com.kwentako.app.testutil.DbTest
import com.kwentako.app.testutil.RecordingPages
import com.kwentako.app.testutil.TestEnv
import com.kwentako.app.testutil.ok
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReportsAndExportTest : DbTest() {
    private val context get() = ApplicationProvider.getApplicationContext<android.content.Context>()
    private val pages = RecordingPages()
    private val build get() = BuildReportUseCase(db.reportDao(), db.expenseDao())

    /**
     * A month of business: 10 sacks bought at ₱2,500 (pickup gas ₱400 + toll ₱100 recorded as expenses
     * for that purchase), 4 sacks sold at ₱2,750 (one with a ₱100 delivery fee and a ₱150 helper
     * for the delivery), rent ₱5,000 and "Ice, for delivery" ₱150.
     */
    private suspend fun TestEnv.month(): Long {
        seedDefaults()
        val rice = rice()
        val supplier = supplier()
        val purchase = buySacks(rice, supplier, 10.0, 2_500_00)
        val gas = db.expenseCategoryDao().getBySystemKey(DefaultCategory.GAS.name)!!.id
        val transportCat = db.expenseCategoryDao().getBySystemKey(DefaultCategory.TRANSPORT.name)!!.id
        expenses.create(ExpenseInput("Gas", 400_00, today, categoryId = gas, purchaseId = purchase)).ok()
        expenses.create(ExpenseInput("Toll", 100_00, today, categoryId = transportCat, purchaseId = purchase)).ok()
        val maria = customer()
        val sale = sellSacks(rice, maria, 3.0, paid = 5_000_00, fee = 100_00)
        val labor = db.expenseCategoryDao().getBySystemKey(DefaultCategory.LABOR.name)!!.id
        expenses.create(ExpenseInput("Helper", 150_00, today, categoryId = labor, saleId = sale)).ok()
        sellSacks(rice, null, 1.0, paid = 2_750_00)
        val rent = db.expenseCategoryDao().getBySystemKey(DefaultCategory.RENT.name)!!.id
        expenses.create(ExpenseInput("December rent", 5_000_00, today, categoryId = rent)).ok()
        expenses.create(ExpenseInput("Ice, for delivery", 150_00, today, newCategoryName = "Ice")).ok()
        return sale
    }

    private suspend fun TestEnv.report(): Report = build(today.withDayOfMonth(1), today.withDayOfMonth(today.lengthOfMonth()))

    @Test fun profitLinesAndBreakdowns() = test {
        month()
        val r = report()
        assertEquals(4 * 2_750_00L + 100_00, r.salesTotal)
        assertEquals(2, r.saleCount)
        assertEquals(25_000_00L, r.purchasesTotal)
        with(r.profit) {
            assertEquals(11_000_00L, itemRevenue)
            assertEquals(10_000_00L, costOfGoods) // 4 sacks × ₱2,500
            assertEquals(1_000_00L, grossProfit)
            assertEquals(100_00L, deliveryFees)
            assertEquals(5_150_00L, businessExpenses)
            assertEquals(650_00L, transportCosts)
            assertEquals(1_000_00L + 100_00 - 5_150_00 - 650_00, netProfit)
        }
        // Expenses grouped by category, with the names inside
        val ice = r.expenseCategories.single { it.total.categoryName == "Ice" }
        assertEquals("Ice, for delivery", ice.names.single().name)
        assertEquals(400_00L, r.expenseCategories.single { it.total.categoryName == "Gas" }.total.total)
        assertEquals(5_800_00L, r.totalExpenses)
        // Delivery & pickup costs per route
        assertEquals(650_00L, r.transportCostTotal)
        assertEquals(500_00L, r.pickupBySupplier.single().cost)
        assertEquals("Aling Maria", r.deliveryByCustomer.single().name)
        // Best sellers and customers
        assertEquals(200.0, r.bestSellers.single().baseQuantity, 0.0)
        assertEquals(1_000_00L, r.bestSellers.single().profit)
        assertEquals(8_350_00L - 5_000_00, r.topCustomers.single().outstanding)
        // Chart covers the month day by day... in weeks, and the sums match
        assertEquals(r.salesTotal, r.chart.sumOf { it.sales })
        assertEquals(r.totalExpenses, r.chart.sumOf { it.expenses })
    }

    @Test fun transportInItemCostOnDoesNotDoubleCount() = test {
        settings.update { it.copy(includeTransportInItemCost = true) }
        month()
        val r = report()
        assertEquals(500_00L, r.profit.transportInItemCost) // the pickup was added to the rice cost
        assertEquals(150_00L, r.profit.transportCosts) // only the delivery helper remains here
        assertEquals(10_200_00L, r.profit.costOfGoods) // 4 sacks at (₱2,500 + ₱50 pickup each)
        // Net differs from OFF only by the pickup cost of the 6 sacks not yet sold (still in stock value)
        assertEquals(1_000_00L - 200_00 + 100_00 - 5_150_00 - 150_00, r.profit.netProfit)
    }

    @Test fun csvHasHeaderNamesAndEscaping() = test {
        month()
        val csv = ReportExporter(context, pages).csv(report(), "Aling Nena, Rice & Co", today)
        assertTrue(csv.startsWith("﻿KwentaKo Report"))
        assertTrue(csv.contains("Business name,\"Aling Nena, Rice & Co\""))
        assertTrue(csv.contains(",\"Ice, for delivery\",1,150.00"))
        assertTrue(csv.contains(",December rent,1,5000.00"))
        assertTrue(csv.contains("Net profit,-4700.00"))
        assertTrue(csv.contains("Tire") || csv.contains("Toll"))
        assertEquals("\"say \"\"hi\"\"\"", ReportExporter.csvCell("say \"hi\""))
        assertEquals("5500.00", ReportExporter.m(5_500_00))
        assertEquals("-3.05", ReportExporter.m(-305))
    }

    @Test fun pdfIsWritten() = test {
        month()
        val file = ReportExporter(context, pages).writePdf(report(), "Aling Nena Rice Store", today)
        assertEquals("KwentaKo_Report_$today.pdf", file.name)
        assertTrue(file.length() > 0)
        val text = pages.allText
        listOf("KwentaKo Report", "Aling Nena Rice Store", "Net profit", "-₱4,700.00", "Ice, for delivery (1×)", "December rent (1×)",
            "Best-selling items", "Pickup from Mang Jose Rice Trading", "Delivery to Aling Maria", "page 1")
            .forEach { assertTrue("missing '$it' in PDF: $text", text.contains(it)) }
    }

    @Test fun receiptShowsEverythingAndRendersToPdfAndPng() = test {
        val sale = month()
        val renderer = ReceiptRenderer(context, db.listingDao(), pages)
        val data = renderer.load(sale, "Aling Nena Rice Store")!!
        assertEquals(8_350_00L, data.total)
        assertEquals(3_350_00L, data.balance)
        val text = renderer.rows(data).joinToString("\n") { it.left + " | " + it.right }
        listOf("Aling Nena Rice Store", "Receipt #$sale", "Customer: Aling Maria", "Dinorado Rice", "3 × Sack 50kg @ ₱2,750.00 | ₱8,250.00",
            "Delivery fee charged | ₱100.00", "TOTAL | ₱8,350.00", "Paid | ₱5,000.00", "Balance | ₱3,350.00", "Powered by KwentaKo")
            .forEach { assertTrue("missing '$it' in\n$text", text.contains(it)) }

        val pdf = renderer.writePdf(data)
        assertEquals("KwentaKo_Receipt_$sale.pdf", pdf.name)
        assertTrue(pages.allText.contains("Powered by KwentaKo"))
        val png = renderer.writePng(data)
        assertNotNull(BitmapFactory.decodeFile(png.path))
        assertEquals("KwentaKo_Receipt_$sale.png", png.name)
    }

    @Test fun walkInReceiptUsesAppNameWhenNoBusinessName() = test {
        seedDefaults()
        val rice = rice()
        buySacks(rice, supplier(), 1.0, 2_500_00)
        val sale = sellSacks(rice, null, 1.0, paid = 2_750_00)
        val renderer = ReceiptRenderer(context, db.listingDao(), pages)
        val rows = renderer.rows(renderer.load(sale, "")!!)
        assertEquals("KwentaKo", rows.first().left)
        assertTrue(rows.any { it.left == "Customer: Walk-in customer" })
    }
}
