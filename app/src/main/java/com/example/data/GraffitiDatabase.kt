package com.example.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [SavedGraffiti::class, GraffitiFontEntity::class],
    version = 3,
    exportSchema = false
)
abstract class GraffitiDatabase : RoomDatabase() {
    abstract fun graffitiDao(): GraffitiDao
    abstract fun graffitiFontDao(): GraffitiFontDao

    companion object {
        @Volatile
        private var INSTANCE: GraffitiDatabase? = null

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE saved_graffiti ADD COLUMN extraConfigJson TEXT NOT NULL DEFAULT ''")
            }
        }

        fun getDatabase(context: Context): GraffitiDatabase {
            return INSTANCE ?: synchronized(this) {
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    GraffitiDatabase::class.java,
                    "graffiti_database"
                )
                    .addMigrations(MIGRATION_2_3)
                    .fallbackToDestructiveMigration()
                    .build()
                INSTANCE = instance
                instance
            }
        }

        fun getInstance(context: Context): GraffitiDatabase = getDatabase(context)
    }
}
