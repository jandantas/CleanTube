package com.cleantube.app.core.database

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase
import com.cleantube.app.core.domain.LibraryRepository
import com.cleantube.app.core.domain.PreferencesRepository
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
    fun provideCleanTubeDatabase(
        @ApplicationContext context: Context
    ): CleanTubeDatabase = Room.databaseBuilder(
        context,
        CleanTubeDatabase::class.java,
        CleanTubeDatabase.DATABASE_NAME
    )
        .addCallback(object : RoomDatabase.Callback() {
            override fun onCreate(db: SupportSQLiteDatabase) {
                super.onCreate(db)
                CleanTubeDatabase.seedSystemPlaylistsSql(db)
            }

            override fun onOpen(db: SupportSQLiteDatabase) {
                super.onOpen(db)
                CleanTubeDatabase.seedSystemPlaylistsSql(db)
            }
        })
        .build()

    @Provides
    @Singleton
    fun provideSubscriptionDao(database: CleanTubeDatabase): SubscriptionDao =
        database.subscriptionDao()

    @Provides
    @Singleton
    fun provideWatchHistoryDao(database: CleanTubeDatabase): WatchHistoryDao =
        database.watchHistoryDao()

    @Provides
    @Singleton
    fun providePlaylistDao(database: CleanTubeDatabase): PlaylistDao =
        database.playlistDao()

    @Provides
    @Singleton
    fun provideReactionDao(database: CleanTubeDatabase): ReactionDao =
        database.reactionDao()

    @Provides
    @Singleton
    fun provideSearchHistoryDao(database: CleanTubeDatabase): SearchHistoryDao =
        database.searchHistoryDao()

    @Provides
    @Singleton
    fun provideDataStore(
        @ApplicationContext context: Context
    ): DataStore<Preferences> = context.cleanTubeDataStore

    @Provides
    @Singleton
    fun provideBackupManager(): BackupManager = BackupManager()
}

@Module
@InstallIn(SingletonComponent::class)
abstract class DatabaseBindsModule {

    @Binds
    @Singleton
    abstract fun bindLibraryRepository(
        impl: LibraryRepositoryImpl
    ): LibraryRepository

    @Binds
    @Singleton
    abstract fun bindPreferencesRepository(
        impl: UserPreferencesRepositoryImpl
    ): PreferencesRepository
}
