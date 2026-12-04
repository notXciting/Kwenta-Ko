package com.kwentako.app.di

import android.content.Context
import androidx.room.Room
import com.kwentako.app.data.local.RoomTransactionRunner
import com.kwentako.app.data.local.TransactionRunner
import com.kwentako.app.data.local.db.KwentaKoDatabase
import com.kwentako.app.data.local.db.Migrations
import com.kwentako.app.data.repository.DataStoreSettingsRepository
import com.kwentako.app.data.repository.SettingsRepository
import com.kwentako.app.util.AndroidStringResolver
import com.kwentako.app.util.AppClock
import com.kwentako.app.util.StringResolver
import com.kwentako.app.util.SystemAppClock
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {
    @Provides
    @Singleton
    fun database(@ApplicationContext context: Context): KwentaKoDatabase =
        Room.databaseBuilder(context, KwentaKoDatabase::class.java, KwentaKoDatabase.NAME)
            .addMigrations(*Migrations.ALL)
            .build()

    @Provides fun itemDao(db: KwentaKoDatabase) = db.itemDao()
    @Provides fun stockDao(db: KwentaKoDatabase) = db.stockDao()
    @Provides fun customerDao(db: KwentaKoDatabase) = db.customerDao()
    @Provides fun supplierDao(db: KwentaKoDatabase) = db.supplierDao()
    @Provides fun saleDao(db: KwentaKoDatabase) = db.saleDao()
    @Provides fun purchaseDao(db: KwentaKoDatabase) = db.purchaseDao()
    @Provides fun paymentDao(db: KwentaKoDatabase) = db.paymentDao()
    @Provides fun expenseCategoryDao(db: KwentaKoDatabase) = db.expenseCategoryDao()
    @Provides fun expenseDao(db: KwentaKoDatabase) = db.expenseDao()
    @Provides fun listingDao(db: KwentaKoDatabase) = db.listingDao()
    @Provides fun reportDao(db: KwentaKoDatabase) = db.reportDao()
}

@Module
@InstallIn(SingletonComponent::class)
abstract class AppBindings {
    @Binds @Singleton abstract fun transactionRunner(impl: RoomTransactionRunner): TransactionRunner
    @Binds @Singleton abstract fun settingsRepository(impl: DataStoreSettingsRepository): SettingsRepository
    @Binds @Singleton abstract fun stringResolver(impl: AndroidStringResolver): StringResolver
    @Binds @Singleton abstract fun appClock(impl: SystemAppClock): AppClock
    @Binds abstract fun backupFolderOpener(impl: com.kwentako.app.data.backup.SafBackupFolderOpener): com.kwentako.app.data.backup.BackupFolderOpener
}
