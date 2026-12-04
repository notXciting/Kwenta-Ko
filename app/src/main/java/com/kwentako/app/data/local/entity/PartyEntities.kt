package com.kwentako.app.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/** A customer. Customers with transactions are archived, never hard-deleted. */
@Entity(tableName = "customers", indices = [Index("name")])
data class Customer(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(collate = ColumnInfo.NOCASE) val name: String,
    val phone: String? = null,
    val address: String? = null,
    val notes: String? = null,
    val isArchived: Boolean = false,
    val createdAt: Long,
)

/** A supplier. Suppliers with transactions are archived, never hard-deleted. */
@Entity(tableName = "suppliers", indices = [Index("name")])
data class Supplier(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(collate = ColumnInfo.NOCASE) val name: String,
    val phone: String? = null,
    val address: String? = null,
    val notes: String? = null,
    val isArchived: Boolean = false,
    val createdAt: Long,
)
