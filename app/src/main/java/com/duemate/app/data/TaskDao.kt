package com.duemate.app.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface TaskDao {
    @Query("SELECT * FROM tasks ORDER BY deadlineAt ASC")
    fun observeAll(): Flow<List<TaskEntity>>

    @Query("SELECT * FROM tasks WHERE id = :id")
    fun observe(id: Long): Flow<TaskEntity?>

    @Query("SELECT * FROM tasks WHERE id = :id")
    suspend fun get(id: Long): TaskEntity?

    @Query("SELECT * FROM tasks WHERE status IN ('ACTIVE','OVERDUE')")
    suspend fun open(): List<TaskEntity>

    @Query("SELECT * FROM tasks ORDER BY createdAt ASC")
    suspend fun all(): List<TaskEntity>

    @Insert
    suspend fun insert(task: TaskEntity): Long

    @Update
    suspend fun update(task: TaskEntity)

    @Query("DELETE FROM tasks WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("UPDATE tasks SET status = 'OVERDUE', updatedAt = :now WHERE status = 'ACTIVE' AND deadlineAt < :now")
    suspend fun markOverdue(now: Long): Int

    @Query(
        "SELECT * FROM tasks WHERE (:sourceUrl IS NOT NULL AND sourceUrl = :sourceUrl) " +
            "OR (LOWER(title) = LOWER(:title) AND deadlineAt = :deadlineAt) LIMIT 1"
    )
    suspend fun findDuplicate(title: String, deadlineAt: Long, sourceUrl: String?): TaskEntity?
}
