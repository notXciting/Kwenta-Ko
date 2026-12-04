package com.kwentako.app.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import java.time.LocalDate

/**
 * A user-editable expense category. Names are unique ignoring case (enforced both by a
 * NOCASE unique index and by the use case, which gives a friendly error).
 *
 * @property systemKey set only for seeded defaults so code can find e.g. "Transport"
 *   even after the owner renames it.
 */
@Entity(
    tableName = "expense_categories",
    indices = [Index(value = ["name"], unique = true), Index(value = ["systemKey"], unique = true)],
)
data class ExpenseCategory(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(collate = ColumnInfo.NOCASE) val name: String,
    val icon: String? = null,
    val isDefault: Boolean = false,
    val isArchived: Boolean = false,
    val sortOrder: Int = 0,
    val systemKey: String? = null,
)

/**
 * Any business expense: rent, ice, gas… An expense may be linked to the sale it delivered
 * ([saleId], a delivery cost) or the purchase it picked up ([purchaseId], a pickup cost).
 */
@Entity(
    tableName = "expenses",
    foreignKeys = [ForeignKey(entity = ExpenseCategory::class, parentColumns = ["id"], childColumns = ["categoryId"], onDelete = ForeignKey.RESTRICT)],
    indices = [Index("categoryId"), Index("date"), Index("purchaseId"), Index("saleId")],
)
data class Expense(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val categoryId: Long,
    @ColumnInfo(collate = ColumnInfo.NOCASE) val name: String,
    val amount: Long,
    val date: LocalDate,
    val note: String? = null,
    val paymentMethod: PaymentMethod? = null,
    val receiptPhotoUri: String? = null,
    val purchaseId: Long? = null,
    val saleId: Long? = null,
    val isRecurring: Boolean = false,
    val recurringInterval: RecurringInterval? = null,
    val createdAt: Long,
    val deletedAt: Long? = null,
)
