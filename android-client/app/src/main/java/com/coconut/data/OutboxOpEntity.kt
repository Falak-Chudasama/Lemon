package com.coconut.data

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "outbox_ops")
data class OutboxOpEntity(
    @PrimaryKey
    val opId: String,
    val entity: String,
    val recordId: String,
    val action: String, // create | update | delete
    val fieldsJson: String,
    val editedAtIso: String,
    val status: String = "pending", // pending | rejected
    val lastError: String? = null,
    val createdAtMs: Long = System.currentTimeMillis()
)

@Dao
interface OutboxDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(op: OutboxOpEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(ops: List<OutboxOpEntity>)

    @Query("SELECT * FROM outbox_ops WHERE status = 'pending' ORDER BY createdAtMs ASC")
    suspend fun getPending(): List<OutboxOpEntity>

    @Query("SELECT COUNT(*) FROM outbox_ops WHERE status = 'pending'")
    fun observePendingCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM outbox_ops WHERE status = 'pending'")
    suspend fun pendingCount(): Int

    @Query("DELETE FROM outbox_ops WHERE opId IN (:opIds)")
    suspend fun deleteByIds(opIds: List<String>)

    @Query("UPDATE outbox_ops SET status = 'rejected', lastError = :reason WHERE opId = :opId")
    suspend fun markRejected(opId: String, reason: String?)
}
