package com.kwentako.app.data.local.entity

/** Payment state of a purchase from a supplier. */
enum class PurchaseStatus { PAID, PARTIAL, UNPAID }

/** Payment state of a sale. UTANG = nothing paid yet (customer owes the full amount). */
enum class SaleStatus { PAID, PARTIAL, UTANG }

enum class PaymentType { RECEIVED_FROM_CUSTOMER, PAID_TO_SUPPLIER }

enum class PaymentMethod { CASH, GCASH, OTHER }

enum class RecurringInterval { WEEKLY, MONTHLY }

enum class AdjustmentReason { DAMAGED, SPILLAGE, COUNT_CORRECTION, OTHER }

/** What caused a row in the stock ledger. */
enum class MovementSource { PURCHASE, SALE, ADJUSTMENT, EDIT, DELETE }





/** How pickup costs (expenses linked to a purchase) are spread over purchase lines when added to item cost. */
enum class TransportAllocationMethod { BY_VALUE, BY_QUANTITY }

/**
 * Stable keys for the seeded expense categories. The display name is user-editable,
 * so code must look categories up by key, never by name.
 */
enum class DefaultCategory {
    // Gas and Transport first: they are the costs entered most often (deliveries and pickups).
    GAS, TRANSPORT, RENT, ELECTRICITY, WATER, LABOR, PACKAGING, REPAIRS, SUPPLIES, FEES, FOOD, OTHER
}
