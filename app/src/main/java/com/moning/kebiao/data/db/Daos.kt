package com.moning.kebiao.data.db

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import com.moning.kebiao.data.db.entity.CourseEntity
import com.moning.kebiao.data.db.entity.SemesterEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface SemesterDao {
    @Query("SELECT * FROM semesters WHERE active = 1 LIMIT 1")
    fun observeActive(): Flow<SemesterEntity?>

    @Query("SELECT * FROM semesters WHERE active = 1 LIMIT 1")
    suspend fun active(): SemesterEntity?

    @Query("SELECT * FROM semesters WHERE id = :id LIMIT 1")
    suspend fun byId(id: Long): SemesterEntity?

    @Query("SELECT * FROM semesters ORDER BY archived ASC, startDate DESC")
    fun observeAll(): Flow<List<SemesterEntity>>

    @Query("SELECT * FROM semesters ORDER BY startDate DESC")
    suspend fun all(): List<SemesterEntity>

    @Insert
    suspend fun insert(entity: SemesterEntity): Long

    @Update
    suspend fun update(entity: SemesterEntity)

    @Delete
    suspend fun delete(entity: SemesterEntity)

    @Query("UPDATE semesters SET active = CASE WHEN id = :target THEN 1 ELSE 0 END")
    suspend fun makeActive(target: Long)

    @Query("UPDATE semesters SET archived = :archived WHERE id = :id")
    suspend fun setArchived(id: Long, archived: Boolean)
}

@Dao
interface CourseDao {
    @Query("SELECT * FROM courses WHERE semesterId = :semesterId ORDER BY dayOfWeek, startUnit")
    fun observeFor(semesterId: Long): Flow<List<CourseEntity>>

    @Query("SELECT * FROM courses WHERE semesterId = :semesterId ORDER BY dayOfWeek, startUnit")
    suspend fun forSemester(semesterId: Long): List<CourseEntity>

    @Query("SELECT * FROM courses WHERE semesterId = :semesterId AND dayOfWeek = :day ORDER BY startUnit")
    suspend fun forDay(semesterId: Long, day: Int): List<CourseEntity>

    @Query("SELECT * FROM courses WHERE id = :id LIMIT 1")
    suspend fun byId(id: Long): CourseEntity?

    @Insert
    suspend fun insert(entity: CourseEntity): Long

    @Update
    suspend fun update(entity: CourseEntity)

    @Delete
    suspend fun delete(entity: CourseEntity)

    @Query("DELETE FROM courses WHERE semesterId = :semesterId")
    suspend fun clearSemester(semesterId: Long)

    @Query("SELECT COUNT(*) FROM courses WHERE semesterId = :semesterId")
    suspend fun count(semesterId: Long): Int
}
