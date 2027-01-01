package com.zeitlerit.ncassistant.di

import android.content.Context
import androidx.room.Room
import com.zeitlerit.ncassistant.data.cache.CacheDatabase
import com.zeitlerit.ncassistant.data.cache.OfflineCache
import com.zeitlerit.ncassistant.data.cache.RoomOfflineCache
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class CacheModule {
    @Binds
    abstract fun bindOfflineCache(impl: RoomOfflineCache): OfflineCache

    companion object {
        @Provides
        @Singleton
        fun provideCacheDatabase(
            @ApplicationContext context: Context,
        ): CacheDatabase =
            Room
                .databaseBuilder(context, CacheDatabase::class.java, "offline_cache.db")
                // Only a copy of server data: start empty instead of migrating.
                .fallbackToDestructiveMigration(dropAllTables = true)
                .build()
    }
}
