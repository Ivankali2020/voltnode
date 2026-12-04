package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
  entities = [ServerNodeEntity::class, SyncLogEntity::class],
  version = 3,
  exportSchema = false,
)
abstract class VoltDatabase : RoomDatabase() {
  abstract fun serverDao(): ServerDao

  companion object {
    @Volatile private var instance: VoltDatabase? = null

    private val MIGRATION_1_2 =
      object : Migration(1, 2) {
        override fun migrate(db: SupportSQLiteDatabase) {
          db.execSQL("ALTER TABLE server_nodes ADD COLUMN isCustom INTEGER NOT NULL DEFAULT 0")
        }
      }

    private val MIGRATION_2_3 =
      object : Migration(2, 3) {
        override fun migrate(db: SupportSQLiteDatabase) {
          db.execSQL(
            "ALTER TABLE server_nodes ADD COLUMN facebookVerified INTEGER NOT NULL DEFAULT 0"
          )
        }
      }

    fun getInstance(context: Context): VoltDatabase =
      instance
        ?: synchronized(this) {
          instance
            ?: Room.databaseBuilder(
                context.applicationContext,
                VoltDatabase::class.java,
                "voltnode_db",
              )
              .addMigrations(MIGRATION_1_2, MIGRATION_2_3)
              .build()
              .also { instance = it }
        }
  }
}
