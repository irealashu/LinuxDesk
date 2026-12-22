package com.example.data.local

import com.example.domain.model.DesktopItemType
import com.example.domain.model.LinuxBackendType
import com.example.domain.model.LinuxDistro
import com.example.domain.model.LinuxInstanceStatus
import com.example.linux.LinuxFilesystem
import kotlinx.coroutines.flow.Flow

class LinuxDeskRepository(
    private val database: LinuxDeskDatabase
) {
    private val instanceDao = database.linuxInstanceDao()
    private val snapshotDao = database.linuxSnapshotDao()
    private val desktopItemDao = database.desktopItemDao()
    private val windowDao = database.appWindowStateDao()

    val instances: Flow<List<LinuxInstanceEntity>> = instanceDao.observeAll()
    val defaultInstance: Flow<LinuxInstanceEntity?> = instanceDao.observeDefault()
    val desktopGridItems: Flow<List<DesktopItemEntity>> = desktopItemDao.observeDesktopGrid()
    val pinnedDockItems: Flow<List<DesktopItemEntity>> = desktopItemDao.observePinnedDock()
    val openWindows: Flow<List<AppWindowStateEntity>> = windowDao.observeOpenWindows()

    fun observeSnapshots(instanceId: String): Flow<List<LinuxSnapshotEntity>> =
        snapshotDao.observeForInstance(instanceId)

    suspend fun ensureDefaultsSeeded(rootfsAbsolutePath: String) {
        // Fix any legacy seeded row that mistakenly claimed distroId = "ubuntu-24.04" while pointing to host sandbox
        instanceDao.fixLegacySeededUbuntuRow()

        if (instanceDao.count() == 0) {
            instanceDao.upsert(
                LinuxInstanceEntity(
                    id = "host-sandbox-default",
                    name = "Host Linux Sandbox",
                    distroId = "host-sandbox",
                    backendType = LinuxBackendType.NATIVE_SH.name,
                    rootfsPath = rootfsAbsolutePath,
                    status = LinuxInstanceStatus.RUNNING.name,
                    username = "ubuntu",
                    hostname = "linuxdesk",
                    allocatedRamMb = 2048,
                    allocatedCpuCores = Runtime.getRuntime().availableProcessors().coerceAtLeast(2),
                    isDefault = true,
                    lastBootedAtEpochMs = System.currentTimeMillis()
                )
            )
        }

        // Keep desktop clean: remove all seeded default icons & app shortcuts
        desktopItemDao.deleteAllDefaultAndAppShortcuts()
    }

    suspend fun upsertInstance(instance: LinuxInstanceEntity) = instanceDao.upsert(instance)

    suspend fun updateInstanceStatus(id: String, status: LinuxInstanceStatus) =
        instanceDao.updateStatus(id, status.name)

    suspend fun updateInstanceBackend(id: String, backend: LinuxBackendType) =
        instanceDao.updateBackend(id, backend.name)

    suspend fun setDefaultInstance(id: String) = instanceDao.setDefault(id)

    suspend fun renameInstance(id: String, newName: String) = instanceDao.rename(id, newName)

    suspend fun updateInstanceConfig(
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
    ) = instanceDao.updateConfig(
        id = id,
        name = name,
        username = username,
        hostname = hostname,
        defaultShell = defaultShell,
        extraBinds = extraBinds,
        customEnvVars = customEnvVars,
        startupCommand = startupCommand,
        lowMemoryMode = lowMemoryMode,
        noSeccomp = noSeccomp
    )

    suspend fun updateInstanceStorageBytes(id: String, storageBytes: Long) =
        instanceDao.updateStorageBytes(id, storageBytes)

    suspend fun deleteInstance(instance: LinuxInstanceEntity) = instanceDao.delete(instance)

    suspend fun addSnapshot(snapshot: LinuxSnapshotEntity) = snapshotDao.upsert(snapshot)

    suspend fun deleteSnapshot(snapshotId: String) = snapshotDao.deleteById(snapshotId)

    suspend fun reorderDesktopItems(orderedIds: List<String>) {
        orderedIds.forEachIndexed { index, id ->
            desktopItemDao.updateGridOrder(id, index)
        }
    }

    suspend fun upsertDesktopItem(item: DesktopItemEntity) = desktopItemDao.upsert(item)

    suspend fun removeDesktopItem(id: String) = desktopItemDao.deleteById(id)

    suspend fun saveWindowState(window: AppWindowStateEntity) = windowDao.upsert(window)

    suspend fun updateWindowGeometry(
        windowId: String,
        xDp: Float,
        yDp: Float,
        widthDp: Float,
        heightDp: Float
    ) = windowDao.updateGeometry(windowId, xDp, yDp, widthDp, heightDp)

    suspend fun closeWindowState(windowId: String) = windowDao.closeWindow(windowId)
}
