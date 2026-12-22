package com.example.data.local

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "linux_instances")
data class LinuxInstanceEntity(
    @PrimaryKey val id: String,
    val name: String,
    val distroId: String,
    val backendType: String,
    val rootfsPath: String,
    val diskImagePath: String? = null,
    val kernelPath: String? = null,
    val status: String,
    val username: String = "user",
    val hostname: String = "linuxdesk",
    val allocatedRamMb: Int = 2048,
    val allocatedCpuCores: Int = 4,
    val isDefault: Boolean = false,
    val sha256Checksum: String = "",
    val createdAtEpochMs: Long = System.currentTimeMillis(),
    val lastBootedAtEpochMs: Long = 0L,
    val defaultShell: String = "/bin/bash",
    val extraBinds: String = "",
    val customEnvVars: String = "",
    val startupCommand: String = "",
    val lowMemoryMode: Boolean = false,
    val noSeccomp: Boolean = true,
    val storageBytes: Long = 0L
)

@Entity(
    tableName = "linux_snapshots",
    foreignKeys = [
        ForeignKey(
            entity = LinuxInstanceEntity::class,
            parentColumns = ["id"],
            childColumns = ["instanceId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("instanceId")]
)
data class LinuxSnapshotEntity(
    @PrimaryKey val id: String,
    val instanceId: String,
    val label: String,
    val archivePath: String,
    val sizeBytes: Long,
    val createdAtEpochMs: Long = System.currentTimeMillis()
)

@Entity(tableName = "desktop_items")
data class DesktopItemEntity(
    @PrimaryKey val id: String,
    val label: String,
    val itemType: String,
    val targetPayload: String,
    val iconKey: String,
    val badgeColorHex: Long,
    val gridOrder: Int,
    val isPinnedToDock: Boolean = false,
    val dockOrder: Int = -1,
    val isSystemDefault: Boolean = false
)

@Entity(tableName = "app_window_states")
data class AppWindowStateEntity(
    @PrimaryKey val windowId: String,
    val appId: String,
    val title: String,
    val windowMode: String,
    val zIndex: Int,
    val xDp: Float = 24f,
    val yDp: Float = 24f,
    val widthDp: Float = 540f,
    val heightDp: Float = 420f,
    val isOpen: Boolean = false,
    val payload: String = ""
)
