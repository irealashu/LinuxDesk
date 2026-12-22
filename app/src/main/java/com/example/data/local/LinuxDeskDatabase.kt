package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        LinuxInstanceEntity::class,
        LinuxSnapshotEntity::class,
        DesktopItemEntity::class,
        AppWindowStateEntity::class
    ],
    version = 2,
    exportSchema = false
)
abstract class LinuxDeskDatabase : RoomDatabase() {

    abstract fun linuxInstanceDao(): LinuxInstanceDao
    abstract fun linuxSnapshotDao(): LinuxSnapshotDao
    abstract fun desktopItemDao(): DesktopItemDao
    abstract fun appWindowStateDao(): AppWindowStateDao

    companion object {
        private const val DB_NAME = "linuxcore_os.db"

        /**
         * Preserves all installed Linux instances when upgrading from schema v1 -> v2
         * by adding per-instance PRoot configuration columns with safe SQLite defaults.
         */
        val MIGRATION_1_2: Migration = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                MIGRATION_1_2_STATEMENTS.forEach { sql -> db.execSQL(sql) }
            }
        }

        val MIGRATION_1_2_STATEMENTS: List<String> = listOf(
            "ALTER TABLE linux_instances ADD COLUMN defaultShell TEXT NOT NULL DEFAULT '/bin/bash'",
            "ALTER TABLE linux_instances ADD COLUMN extraBinds TEXT NOT NULL DEFAULT ''",
            "ALTER TABLE linux_instances ADD COLUMN customEnvVars TEXT NOT NULL DEFAULT ''",
            "ALTER TABLE linux_instances ADD COLUMN startupCommand TEXT NOT NULL DEFAULT ''",
            "ALTER TABLE linux_instances ADD COLUMN lowMemoryMode INTEGER NOT NULL DEFAULT 0",
            "ALTER TABLE linux_instances ADD COLUMN noSeccomp INTEGER NOT NULL DEFAULT 1",
            "ALTER TABLE linux_instances ADD COLUMN storageBytes INTEGER NOT NULL DEFAULT 0"
        )

        @Volatile
        private var INSTANCE: LinuxDeskDatabase? = null

        fun getInstance(context: Context): LinuxDeskDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    LinuxDeskDatabase::class.java,
                    DB_NAME
                )
                    .addMigrations(MIGRATION_1_2)
                    .fallbackToDestructiveMigration(dropAllTables = true)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
