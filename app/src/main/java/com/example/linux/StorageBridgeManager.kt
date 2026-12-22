package com.example.linux

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import androidx.documentfile.provider.DocumentFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream

data class StorageSyncReport(
    val filesCopied: Int,
    val bytesCopied: Long,
    val directionLabel: String
)

/**
 * Storage Bridge connecting Android storage to Linux PRoot `/mnt/android`:
 * 1. Primary (Zero-Permission): Storage Access Framework (`OpenDocumentTree`) persisted folder bridge
 *    syncing files bidirectionally with `getExternalFilesDir(null)/shared` (bound at `/mnt/android`).
 * 2. Optional (Sideload All-Files Access): `MANAGE_EXTERNAL_STORAGE` check & deep-link to system settings
 *    so `/storage/emulated/0` is directly readable/writable inside PRoot.
 */
object StorageBridgeManager {

    fun getLinuxSharedBridgeDir(context: Context): File {
        val base = context.getExternalFilesDir(null) ?: context.filesDir
        return File(base, "shared").apply { mkdirs() }
    }

    fun persistSafTreePermission(context: Context, treeUri: Uri): Boolean {
        return runCatching {
            val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            context.contentResolver.takePersistableUriPermission(treeUri, flags)
            true
        }.getOrDefault(false)
    }

    fun getSafTreeDisplayName(context: Context, treeUriString: String): String {
        if (treeUriString.isBlank()) return "Not linked"
        return runCatching {
            val doc = DocumentFile.fromTreeUri(context, Uri.parse(treeUriString))
            doc?.name?.takeIf { it.isNotBlank() } ?: Uri.parse(treeUriString).lastPathSegment ?: "Android Folder"
        }.getOrDefault("Android Folder")
    }

    fun hasAllFilesAccess(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            runCatching { Environment.isExternalStorageManager() }.getOrDefault(false)
        } else {
            true
        }
    }

    fun openAllFilesAccessSettings(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val specific = Intent(
                Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                Uri.parse("package:${context.packageName}")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            runCatching { context.startActivity(specific) }.onFailure {
                val generic = Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                runCatching { context.startActivity(generic) }
            }
        } else {
            val intent = Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:${context.packageName}")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            runCatching { context.startActivity(intent) }
        }
    }

    /**
     * Imports files from the user-chosen SAF folder into LinuxDesk's `/mnt/android` bridge folder.
     */
    suspend fun syncSafFolderToLinux(
        context: Context,
        treeUriString: String
    ): Result<StorageSyncReport> = withContext(Dispatchers.IO) {
        runCatching {
            require(treeUriString.isNotBlank()) { "Pick an Android SAF folder first" }
            val rootDoc = DocumentFile.fromTreeUri(context, Uri.parse(treeUriString))
                ?: throw IllegalStateException("Cannot access persisted SAF folder")
            val destDir = getLinuxSharedBridgeDir(context)
            var count = 0
            var bytes = 0L

            fun copyDocDir(docDir: DocumentFile, targetDir: File) {
                targetDir.mkdirs()
                for (child in docDir.listFiles()) {
                    val name = child.name ?: continue
                    if (name == ".." || name == "." || name.contains('/') || name.contains('\\')) continue
                    if (child.isDirectory) {
                        copyDocDir(child, File(targetDir, name))
                    } else if (child.isFile) {
                        val destFile = File(targetDir, name)
                        context.contentResolver.openInputStream(child.uri)?.use { input ->
                            FileOutputStream(destFile).use { output ->
                                bytes += input.copyTo(output, bufferSize = 32 * 1024)
                            }
                        }
                        count++
                    }
                }
            }

            copyDocDir(rootDoc, destDir)
            StorageSyncReport(count, bytes, "Android SAF → /mnt/android")
        }
    }

    /**
     * Exports files from LinuxDesk's `/mnt/android` bridge folder back into the chosen SAF folder.
     */
    suspend fun syncLinuxToSafFolder(
        context: Context,
        treeUriString: String
    ): Result<StorageSyncReport> = withContext(Dispatchers.IO) {
        runCatching {
            require(treeUriString.isNotBlank()) { "Pick an Android SAF folder first" }
            val rootDoc = DocumentFile.fromTreeUri(context, Uri.parse(treeUriString))
                ?: throw IllegalStateException("Cannot access persisted SAF folder")
            val srcDir = getLinuxSharedBridgeDir(context)
            var count = 0
            var bytes = 0L

            fun copyLocalDir(localDir: File, targetDocDir: DocumentFile) {
                val children = localDir.listFiles() ?: return
                val existingByName = targetDocDir.listFiles()
                    .mapNotNull { doc -> doc.name?.let { it to doc } }
                    .toMap()
                for (child in children) {
                    val isSym = runCatching { java.nio.file.Files.isSymbolicLink(child.toPath()) }.getOrDefault(false)
                    if (isSym) continue
                    if (child.isDirectory) {
                        val existing = existingByName[child.name]?.takeIf { it.isDirectory }
                            ?: targetDocDir.createDirectory(child.name)
                            ?: continue
                        copyLocalDir(child, existing)
                    } else if (child.isFile) {
                        val existing = existingByName[child.name]
                        val targetDoc = if (existing != null && existing.isFile) {
                            existing
                        } else {
                            targetDocDir.createFile("application/octet-stream", child.name) ?: continue
                        }
                        FileInputStream(child).use { input ->
                            val outStream = runCatching {
                                context.contentResolver.openOutputStream(targetDoc.uri, "wt")
                            }.getOrNull() ?: context.contentResolver.openOutputStream(targetDoc.uri, "w")
                            outStream?.use { output ->
                                bytes += input.copyTo(output, bufferSize = 32 * 1024)
                            }
                        }
                        count++
                    }
                }
            }

            copyLocalDir(srcDir, rootDoc)
            StorageSyncReport(count, bytes, "/mnt/android → Android SAF")
        }
    }
}
