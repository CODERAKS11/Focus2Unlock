package com.example.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface FocusSessionDao {
    @Query("SELECT * FROM focus_sessions ORDER BY endedAtMillis DESC")
    fun observeAll(): Flow<List<FocusSessionEntity>>

    @Query("SELECT * FROM focus_sessions ORDER BY endedAtMillis DESC")
    suspend fun getAllOnce(): List<FocusSessionEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(session: FocusSessionEntity): Long

    @Query("DELETE FROM focus_sessions WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM focus_sessions")
    suspend fun clearAll()
}

@Dao
interface BlockCycleDao {
    @Query("SELECT * FROM block_cycles ORDER BY windowStartMillis DESC, id DESC LIMIT 1")
    fun observeLatestCycle(): Flow<BlockCycleEntity?>

    @Query("SELECT * FROM block_cycles ORDER BY windowStartMillis DESC, id DESC LIMIT 1")
    suspend fun getLatestCycleOnce(): BlockCycleEntity?

    @Query("SELECT * FROM block_cycles ORDER BY windowStartMillis DESC, id DESC")
    fun observeAllCycles(): Flow<List<BlockCycleEntity>>

    @Query("SELECT * FROM block_cycles WHERE windowStartMillis >= :dayStartMillis")
    suspend fun getCyclesSince(dayStartMillis: Long): List<BlockCycleEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(cycle: BlockCycleEntity): Long

    @Update
    suspend fun update(cycle: BlockCycleEntity)

    @Query("DELETE FROM block_cycles")
    suspend fun clearAll()
}

@Dao
interface BlockedAppDao {
    @Query("SELECT * FROM blocked_apps ORDER BY displayLabel ASC")
    fun observeAll(): Flow<List<BlockedAppEntity>>

    @Query("SELECT * FROM blocked_apps WHERE isBlocked = 1")
    suspend fun getActiveBlockedOnce(): List<BlockedAppEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(app: BlockedAppEntity)

    @Query("DELETE FROM blocked_apps WHERE packageName = :packageName")
    suspend fun deleteByPackage(packageName: String)
}
