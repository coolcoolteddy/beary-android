package com.teddyhn.beary.data.local

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface DiaryDao {
    /** 置顶在前，其余按创建时间倒序，与 iOS 时间线口径一致。 */
    @Query(
        "SELECT * FROM diary_entries " +
            "ORDER BY isPinned DESC, createdAtEpochMillis DESC",
    )
    fun observeEntries(): Flow<List<DiaryEntryEntity>>

    @Upsert
    suspend fun upsert(entry: DiaryEntryEntity)

    @Delete
    suspend fun delete(entry: DiaryEntryEntity)

    @Query("DELETE FROM diary_entries WHERE id = :id")
    suspend fun deleteById(id: String)
}
