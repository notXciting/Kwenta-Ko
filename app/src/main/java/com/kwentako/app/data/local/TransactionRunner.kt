package com.kwentako.app.data.local

import androidx.room.withTransaction
import com.kwentako.app.data.local.db.KwentaKoDatabase
import javax.inject.Inject

/** Runs a block atomically. Nested calls join the outer transaction. */
interface TransactionRunner {
    suspend fun <T> run(block: suspend () -> T): T
}

class RoomTransactionRunner @Inject constructor(private val db: KwentaKoDatabase) : TransactionRunner {
    override suspend fun <T> run(block: suspend () -> T): T = db.withTransaction { block() }
}
