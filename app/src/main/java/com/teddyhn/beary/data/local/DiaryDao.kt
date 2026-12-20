package com.teddyhn.beary.data.local

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface DiaryDao {
    /**
     * 时间线：暗格篇不进时间线；置顶在前，其余创建时间倒序、
     * id 破平局（docs/protocol/data-model.md §1 排序口径）。
     */
    @Query(
        "SELECT * FROM diary_entries WHERE is_archived = 0 " +
            "ORDER BY is_pinned DESC, created_at DESC, id DESC",
    )
    fun observeEntries(): Flow<List<DiaryEntryEntity>>

    /** 暗格列表。 */
    @Query(
        "SELECT * FROM diary_entries WHERE is_archived = 1 " +
            "ORDER BY archived_at DESC, created_at DESC, id DESC",
    )
    fun observeArchived(): Flow<List<DiaryEntryEntity>>

    /** 按本查篇（经指派表；解绑墓碑 book_id 为空不命中）。 */
    @Query(
        "SELECT diary_entries.* FROM diary_entries " +
            "INNER JOIN book_assignments " +
            "ON book_assignments.entry_id = diary_entries.id " +
            "WHERE book_assignments.book_id = :bookId " +
            "ORDER BY diary_entries.is_pinned DESC, " +
            "diary_entries.created_at DESC, diary_entries.id DESC",
    )
    fun observeByBook(bookId: String): Flow<List<DiaryEntryEntity>>

    /** 按标签查篇。 */
    @Query(
        "SELECT diary_entries.* FROM diary_entries " +
            "INNER JOIN entry_tags ON entry_tags.entry_id = diary_entries.id " +
            "WHERE entry_tags.tag = :tag " +
            "ORDER BY diary_entries.created_at DESC, diary_entries.id DESC",
    )
    fun observeByTag(tag: String): Flow<List<DiaryEntryEntity>>

    /** 收藏列表（墓碑 deleted=1 不命中）。 */
    @Query(
        "SELECT diary_entries.* FROM diary_entries " +
            "INNER JOIN bookmarks ON bookmarks.entry_id = diary_entries.id " +
            "WHERE bookmarks.deleted = 0 " +
            "ORDER BY bookmarks.bookmarked_at DESC, diary_entries.id DESC",
    )
    fun observeBookmarked(): Flow<List<DiaryEntryEntity>>

    @Query("SELECT * FROM diary_entries WHERE id = :id")
    suspend fun getById(id: String): DiaryEntryEntity?

    @Upsert
    suspend fun upsert(entry: DiaryEntryEntity)

    @Delete
    suspend fun delete(entry: DiaryEntryEntity)

    @Query("DELETE FROM diary_entries WHERE id = :id")
    suspend fun deleteById(id: String)
}
