package com.kwentako.app.data.local.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import java.time.LocalDate

/*
 * Money is stored as Long centavos everywhere (₱1.00 = 100) to avoid floating-point errors.
 * Transactions are soft-deleted (deletedAt != null) so a delete can be undone.
 */

/**
 * Stock bought from a supplier.
 *
 * @property amountPaid cached sum of non-deleted payments; kept in sync inside the same
 *   transaction as every payment change.
 * @property allocatedTransportCost pickup cost currently folded into item average cost
 *   (only non-zero when "Include transport cost in item cost" is ON).
 */
@Entity(
    tableName = "purchases",
    foreignKeys = [ForeignKey(entity = Supplier::class, parentColumns = ["id"], childColumns = ["supplierId"], onDelete = ForeignKey.RESTRICT)],
    indices = [Index("supplierId"), Index("date")],
)
data class Purchase(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val supplierId: Long,
    val date: LocalDate,
    val totalAmount: Long,
    val amountPaid: Long,
    val status: PurchaseStatus,
    val dueDate: LocalDate? = null,
    val notes: String? = null,
    val allocatedTransportCost: Long = 0,
    val createdAt: Long,
    val deletedAt: Long? = null,
)

/**
 * One line of a purchase. [conversionToBaseUnit] is a snapshot of the unit at save time so
 * reversing the line later is exact even if the unit definition is edited.
 */
@Entity(
    tableName = "purchase_lines",
    foreignKeys = [
        ForeignKey(entity = Purchase::class, parentColumns = ["id"], childColumns = ["purchaseId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(entity = Item::class, parentColumns = ["id"], childColumns = ["itemId"], onDelete = ForeignKey.RESTRICT),
        ForeignKey(entity = ItemUnit::class, parentColumns = ["id"], childColumns = ["unitId"], onDelete = ForeignKey.RESTRICT),
    ],
    indices = [Index("purchaseId"), Index("itemId"), Index("unitId")],
)
data class PurchaseLine(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val purchaseId: Long,
    val itemId: Long,
    val unitId: Long,
    val quantity: Double,
    val unitCost: Long,
    val lineTotal: Long,
    val conversionToBaseUnit: Double,
    val allocatedTransportCost: Long = 0,
)

/**
 * A sale. [totalAmount] = sum of line totals + [deliveryFeeCharged].
 * [amountPaid] is the cached sum of non-deleted payments.
 */
@Entity(
    tableName = "sales",
    foreignKeys = [ForeignKey(entity = Customer::class, parentColumns = ["id"], childColumns = ["customerId"], onDelete = ForeignKey.RESTRICT)],
    indices = [Index("customerId"), Index("date")],
)
data class Sale(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val customerId: Long?,
    val date: LocalDate,
    val totalAmount: Long,
    val amountPaid: Long,
    val status: SaleStatus,
    val dueDate: LocalDate? = null,
    val deliveryFeeCharged: Long = 0,
    val notes: String? = null,
    val createdAt: Long,
    val deletedAt: Long? = null,
)

/**
 * One line of a sale.
 *
 * @property costAtSale total cost of goods for this line (centavos), computed from the item's
 *   weighted average cost at the moment of sale. Profit = lineTotal - costAtSale.
 */
@Entity(
    tableName = "sale_lines",
    foreignKeys = [
        ForeignKey(entity = Sale::class, parentColumns = ["id"], childColumns = ["saleId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(entity = Item::class, parentColumns = ["id"], childColumns = ["itemId"], onDelete = ForeignKey.RESTRICT),
        ForeignKey(entity = ItemUnit::class, parentColumns = ["id"], childColumns = ["unitId"], onDelete = ForeignKey.RESTRICT),
    ],
    indices = [Index("saleId"), Index("itemId"), Index("unitId")],
)
data class SaleLine(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val saleId: Long,
    val itemId: Long,
    val unitId: Long,
    val quantity: Double,
    val unitPrice: Long,
    val lineTotal: Long,
    val costAtSale: Long,
    val conversionToBaseUnit: Double,
)

/**
 * Money received from a customer (for a sale) or paid to a supplier (for a purchase).
 * [referenceId] is the sale id or purchase id depending on [type].
 */
@Entity(
    tableName = "payments",
    indices = [Index(value = ["type", "referenceId"]), Index(value = ["type", "partyId"])],
)
data class Payment(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val type: PaymentType,
    val referenceId: Long,
    val partyId: Long?,
    val amount: Long,
    val date: LocalDate,
    val note: String? = null,
    val createdAt: Long,
    val deletedAt: Long? = null,
)
