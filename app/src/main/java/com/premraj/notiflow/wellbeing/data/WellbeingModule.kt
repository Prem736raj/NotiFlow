package com.premraj.notiflow.wellbeing.data

import android.content.Context
import androidx.room.Room
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.EntryPoint
import javax.inject.Singleton

@Module @InstallIn(SingletonComponent::class)
object WellbeingModule {
    @Provides @Singleton fun database(@ApplicationContext context: Context): WellbeingDatabase =
        Room.databaseBuilder(context, WellbeingDatabase::class.java, "wellbeing.db")
            .addMigrations(WellbeingDatabase.MIGRATION_1_2, WellbeingDatabase.MIGRATION_2_3, WellbeingDatabase.MIGRATION_3_4, WellbeingDatabase.MIGRATION_4_5).build()
    @Provides fun dao(db: WellbeingDatabase) = db.dao()
}
@EntryPoint @InstallIn(SingletonComponent::class)
interface WellbeingEntryPoint {
    fun database(): WellbeingDatabase
    fun repository(): WellbeingRepository
    fun settings(): WellbeingSettings
    fun reports(): com.premraj.notiflow.wellbeing.reports.ReportRepository
    fun protectionSettings(): com.premraj.notiflow.wellbeing.protection.ProtectionSettings
    fun domainLists(): com.premraj.notiflow.wellbeing.protection.DomainLists
    fun extras(): com.premraj.notiflow.wellbeing.extras.ExtrasSettings
}
