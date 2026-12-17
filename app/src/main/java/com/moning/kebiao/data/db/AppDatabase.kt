package com.moning.kebiao.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import com.moning.kebiao.data.db.entity.CourseEntity
import com.moning.kebiao.data.db.entity.SemesterEntity

@Database(
    entities = [SemesterEntity::class, CourseEntity::class],
    // v2: courses 增加 weeksMask（自定义周次）。用 fallbackToDestructiveMigration，
    // 升级会清库——本应用可从教务/备份重新导入，这个取舍可接受。
    version = 2,
    exportSchema = true,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun semesterDao(): SemesterDao
    abstract fun courseDao(): CourseDao

    companion object {
        @Volatile
        private var instance: AppDatabase? = null

        fun get(context: Context): AppDatabase = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(
                context.applicationContext,
                AppDatabase::class.java,
                "kebiao.db",
            ).fallbackToDestructiveMigration().build().also { instance = it }
        }
    }
}
