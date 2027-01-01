package com.zeitlerit.ncassistant.data.cache

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.RoomDatabase

/**
 * One cached server object, stored as the JSON the server sent: a change in the
 * API then doesn't need a database migration.
 *
 * [parent] groups objects within a [kind]: the conversation of a message, the
 * type of a task.
 */
@Entity(tableName = "cached_item", primaryKeys = ["account", "kind", "parent", "id"])
data class CachedItem(
    val account: String,
    val kind: String,
    val parent: String,
    val id: Long,
    val json: String,
)

@Dao
interface CacheDao {
    @Query("SELECT json FROM cached_item WHERE account = :account AND kind = :kind AND parent = :parent ORDER BY id")
    suspend fun items(
        account: String,
        kind: String,
        parent: String,
    ): List<String>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun put(items: List<CachedItem>)

    @Query("DELETE FROM cached_item WHERE account = :account AND kind = :kind AND parent = :parent")
    suspend fun deleteGroup(
        account: String,
        kind: String,
        parent: String,
    )

    @Query("DELETE FROM cached_item WHERE account = :account AND kind = :kind AND id = :id")
    suspend fun deleteItem(
        account: String,
        kind: String,
        id: Long,
    )

    @Query("SELECT DISTINCT parent FROM cached_item WHERE account = :account AND kind = :kind")
    suspend fun parents(
        account: String,
        kind: String,
    ): List<String>

    @Query("SELECT DISTINCT account FROM cached_item")
    suspend fun accounts(): List<String>

    @Query("DELETE FROM cached_item WHERE account = :account")
    suspend fun deleteAccount(account: String)
}

@Database(entities = [CachedItem::class], version = 1)
abstract class CacheDatabase : RoomDatabase() {
    abstract fun dao(): CacheDao
}
