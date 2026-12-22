package com.example.data.local

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface LinuxInstanceDao {
    @Query("SELECT * FROM linux_instances ORDER BY isDefault DESC, createdAtEpochMs ASC")
    fun observeAll(): Flow<List<LinuxInstanceEntity>>

    @Query("SELECT * FROM linux_instances WHERE isDefault = 1 LIMIT 1")
    fun observeDefault(): Flow<LinuxInstanceEntity?>

    @Query("SELECT * FROM linux_instances WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): LinuxInstanceEntity?

    @Query("SELECT COUNT(*) FROM linux_instances")
    suspend fun count(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(instance: LinuxInstanceEntity)

    @Query("UPDATE linux_instances SET status = :status, lastBootedAtEpochMs = :bootTime WHERE id = :id")
    suspend fun updateStatus(id: String, status: String, bootTime: Long = System.currentTimeMillis())

    @Query("UPDATE linux_instances SET backendType = :backendType WHERE id = :id")
    suspend fun updateBackend(id: String, backendType: String)

    @Query("UPDATE linux_instances SET isDefault = CASE WHEN id = :id THEN 1 ELSE 0 END")
    suspend fun setDefault(id: String)

    @Query("UPDATE linux_instances SET name = :newName WHERE id = :id")
    suspend fun rename(id: String, newName: String)

    @Query(
        "UPDATE linux_instances SET name = :name, username = :username, hostname = :hostname, " +
            "defaultShell = :defaultShell, extraBinds = :extraBinds, customEnvVars = :customEnvVars, " +
            "startupCommand = :startupCommand, lowMemoryMode = :lowMemoryMode, noSeccomp = :noSeccomp " +
            "WHERE id = :id"
    )
    suspend fun updateConfig(
        id: String,
        name: String,
        username: String,
        hostname: String,
        defaultShell: String,
        extraBinds: String,
        customEnvVars: String,
        startupCommand: String,
        lowMemoryMode: Boolean,
        noSeccomp: Boolean
    )

    @Query("UPDATE linux_instances SET storageBytes = :storageBytes WHERE id = :id")
    suspend fun updateStorageBytes(id: String, storageBytes: Long)

    @Query("UPDATE linux_instances SET distroId = 'host-sandbox', name = 'Host Linux Sandbox' WHERE id = 'ubuntu-24-04-default' AND rootfsPath NOT LIKE '%/distros/%'")
    suspend fun fixLegacySeededUbuntuRow()

    @Delete
    suspend fun delete(instance: LinuxInstanceEntity)
}

@Dao
interface LinuxSnapshotDao {
    @Query("SELECT * FROM linux_snapshots WHERE instanceId = :instanceId ORDER BY createdAtEpochMs DESC")
    fun observeForInstance(instanceId: String): Flow<List<LinuxSnapshotEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(snapshot: LinuxSnapshotEntity)

    @Query("DELETE FROM linux_snapshots WHERE id = :snapshotId")
    suspend fun deleteById(snapshotId: String)
}

@Dao
interface DesktopItemDao {
    @Query("SELECT * FROM desktop_items ORDER BY gridOrder ASC")
    fun observeDesktopGrid(): Flow<List<DesktopItemEntity>>

    @Query("SELECT * FROM desktop_items WHERE isPinnedToDock = 1 ORDER BY dockOrder ASC")
    fun observePinnedDock(): Flow<List<DesktopItemEntity>>

    @Query("SELECT COUNT(*) FROM desktop_items")
    suspend fun count(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: DesktopItemEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<DesktopItemEntity>)

    @Update
    suspend fun updateAll(items: List<DesktopItemEntity>)

    @Query("UPDATE desktop_items SET gridOrder = :newOrder WHERE id = :id")
    suspend fun updateGridOrder(id: String, newOrder: Int)

    @Query("DELETE FROM desktop_items WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM desktop_items WHERE isSystemDefault = 1 OR itemType = 'APP_SHORTCUT'")
    suspend fun deleteAllDefaultAndAppShortcuts()
}

@Dao
interface AppWindowStateDao {
    @Query("SELECT * FROM app_window_states WHERE isOpen = 1 ORDER BY zIndex ASC")
    fun observeOpenWindows(): Flow<List<AppWindowStateEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(window: AppWindowStateEntity)

    @Query("UPDATE app_window_states SET windowMode = :mode, zIndex = :zIndex WHERE windowId = :windowId")
    suspend fun updateModeAndZ(windowId: String, mode: String, zIndex: Int)

    @Query("UPDATE app_window_states SET xDp = :xDp, yDp = :yDp, widthDp = :widthDp, heightDp = :heightDp WHERE windowId = :windowId")
    suspend fun updateGeometry(windowId: String, xDp: Float, yDp: Float, widthDp: Float, heightDp: Float)

    @Query("UPDATE app_window_states SET isOpen = 0 WHERE windowId = :windowId")
    suspend fun closeWindow(windowId: String)

    @Query("DELETE FROM app_window_states")
    suspend fun clearAll()
}
