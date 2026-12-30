package com.duemate.app.data

import kotlinx.coroutines.flow.Flow

class TaskRepository(private val dao: TaskDao) : TaskStore {
    fun observeAll(): Flow<List<TaskEntity>> = dao.observeAll()
    fun observe(id: Long): Flow<TaskEntity?> = dao.observe(id)

    override suspend fun get(id: Long): TaskEntity? = dao.get(id)
    override suspend fun openTasks(): List<TaskEntity> = dao.open()
    override suspend fun update(task: TaskEntity) = dao.update(task)
    override suspend fun markOverdue(nowMillis: Long): Int = dao.markOverdue(nowMillis)

    suspend fun insert(task: TaskEntity): Long = dao.insert(task)
    suspend fun delete(id: Long) = dao.delete(id)
    suspend fun all(): List<TaskEntity> = dao.all()
    suspend fun findDuplicate(title: String, deadlineAt: Long, sourceUrl: String?): TaskEntity? =
        dao.findDuplicate(title, deadlineAt, sourceUrl)
}
