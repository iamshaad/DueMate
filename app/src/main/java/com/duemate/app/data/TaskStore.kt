package com.duemate.app.data

/** The slice of persistence the reminder logic needs (implemented by TaskRepository; faked in tests). */
interface TaskStore {
    suspend fun get(id: Long): TaskEntity?
    suspend fun openTasks(): List<TaskEntity>
    suspend fun update(task: TaskEntity)
    suspend fun markOverdue(nowMillis: Long): Int
}
