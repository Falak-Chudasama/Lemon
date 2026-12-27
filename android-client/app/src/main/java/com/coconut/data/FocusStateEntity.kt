package com.coconut.data

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "focus_state")
data class FocusStateEntity(
    @PrimaryKey
    val id: Int = 1,
    val isActive: Boolean = false,
    val startedAtMs: Long = 0L,
    val endsAtMs: Long = 0L,
    val durationMinutes: Int = 45,
    val label: String = "Deep Focus"
)

@Dao
interface FocusStateDao {
    @Query("SELECT * FROM focus_state WHERE id = 1 LIMIT 1")
    fun observe(): Flow<FocusStateEntity?>

    @Query("SELECT * FROM focus_state WHERE id = 1 LIMIT 1")
    suspend fun get(): FocusStateEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(state: FocusStateEntity)
}
