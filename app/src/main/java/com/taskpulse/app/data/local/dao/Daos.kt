package com.taskpulse.app.data.local.dao

import com.taskpulse.app.domain.model.TaskStatus
import androidx.room.Transaction

import androidx.room.*
import com.taskpulse.app.data.local.entity.CategoryEntity
import com.taskpulse.app.data.local.entity.TaskEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface TaskDao {
    @Query("SELECT * FROM tasks ORDER BY COALESCE(completedAt, snoozedUntil, scheduledDateTime) ASC, id")
    fun getAllTasks(): Flow<List<TaskEntity>>

    @Query(
        "SELECT * FROM tasks " +
            "WHERE COALESCE(completedAt, snoozedUntil, scheduledDateTime) >= :start " +
            "AND COALESCE(completedAt, snoozedUntil, scheduledDateTime) < :end " +
            "ORDER BY COALESCE(completedAt, snoozedUntil, scheduledDateTime) ASC, id"
    )
    fun getTasksForDate(start: String, end: String): Flow<List<TaskEntity>>

    @Query(
        "SELECT * FROM tasks " +
            "WHERE COALESCE(completedAt, snoozedUntil, scheduledDateTime) >= :now " +
            "AND status IN ('PENDING', 'SNOOZED') " +
            "ORDER BY COALESCE(completedAt, snoozedUntil, scheduledDateTime) ASC"
    )
    fun getUpcomingTasks(now: String): Flow<List<TaskEntity>>

    @Query("SELECT * FROM tasks WHERE status = :status")
    fun getTasksByStatus(status: String): Flow<List<TaskEntity>>

    @Query("SELECT * FROM tasks WHERE id = :id")
    suspend fun getTaskById(id: Long): TaskEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTask(task: TaskEntity): Long

    @Query("UPDATE tasks SET needsAlarm = :missing WHERE id = :id AND revision = :revision AND needsAlarm != :missing")
    suspend fun setMissing(id: Long, revision: String, missing: Boolean)

    @Transaction
    suspend fun replaceCurrent(id: Long, revision: String, next: TaskEntity?, history: List<TaskEntity>): Boolean {
        val current = getTaskById(id) ?: return false
        if (current.revision != revision) return false
        if (next == null) deleteTask(current) else updateTask(next)
        history.forEach { insertTask(it) }
        return true
    }

    @Update
    suspend fun updateTask(task: TaskEntity)

    @Delete
    suspend fun deleteTask(task: TaskEntity)

    @Query(
        "SELECT * FROM tasks " +
            "WHERE status IN ('PENDING', 'SNOOZED') " +
            "AND COALESCE(completedAt, snoozedUntil, scheduledDateTime) > :now"
    )
    fun getPendingTasksForReschedule(now: String): Flow<List<TaskEntity>>
}

@Dao
interface CategoryDao {
    @Query("SELECT * FROM categories ORDER BY name ASC")
    fun getAllCategories(): Flow<List<CategoryEntity>>

    @Query("SELECT * FROM categories WHERE id = :id")
    suspend fun getCategoryById(id: Long): CategoryEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertCategory(category: CategoryEntity): Long

    @Delete
    suspend fun deleteCategory(category: CategoryEntity)
}
