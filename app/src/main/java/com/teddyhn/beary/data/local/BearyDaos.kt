package com.teddyhn.beary.data.local

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

/** 标签计数派生行（docs/protocol/data-model.md §3）。 */
data class TagCount(val tag: String, val count: Int)

@Dao
interface BookDao {
    @Query("SELECT * FROM books ORDER BY sort_order ASC, created_at ASC, id ASC")
    fun observeBooks(): Flow<List<BookEntity>>

    @Query("SELECT * FROM books WHERE id = :id")
    suspend fun getById(id: String): BookEntity?

    @Upsert
    suspend fun upsert(book: BookEntity)

    @Delete
    suspend fun delete(book: BookEntity)

    @Query("DELETE FROM books WHERE id = :id")
    suspend fun deleteById(id: String)
}

@Dao
interface BookAssignmentDao {
    @Query("SELECT * FROM book_assignments")
    fun observeAssignments(): Flow<List<BookAssignmentEntity>>

    @Query("SELECT * FROM book_assignments WHERE entry_id = :entryId")
    suspend fun getByEntryId(entryId: String): BookAssignmentEntity?

    @Query("SELECT * FROM book_assignments WHERE book_id = :bookId")
    suspend fun getByBookId(bookId: String): List<BookAssignmentEntity>

    @Upsert
    suspend fun upsert(assignment: BookAssignmentEntity)

    /** 物理删行仅供本地清理；解绑须写 book_id=NULL 墓碑（§2）。 */
    @Delete
    suspend fun delete(assignment: BookAssignmentEntity)

    @Query("DELETE FROM book_assignments WHERE entry_id = :entryId")
    suspend fun deleteByEntryId(entryId: String)
}

@Dao
interface EntryTagDao {
    @Query("SELECT * FROM entry_tags ORDER BY entry_id ASC, position ASC")
    fun observeAll(): Flow<List<EntryTagEntity>>

    @Query(
        "SELECT * FROM entry_tags WHERE entry_id = :entryId " +
            "ORDER BY position ASC",
    )
    suspend fun getByEntryId(entryId: String): List<EntryTagEntity>

    @Query(
        "SELECT tag, COUNT(*) AS count FROM entry_tags " +
            "GROUP BY tag ORDER BY count DESC, tag ASC",
    )
    fun observeTagCounts(): Flow<List<TagCount>>

    @Upsert
    suspend fun upsertAll(tags: List<EntryTagEntity>)

    @Query("DELETE FROM entry_tags WHERE entry_id = :entryId")
    suspend fun deleteByEntryId(entryId: String)
}

@Dao
interface CommentDao {
    /** 含墓碑全量（同步合并用），按 created_at、uuid 升序（§4）。 */
    @Query(
        "SELECT * FROM comments WHERE entry_id = :entryId " +
            "ORDER BY created_at ASC, uuid ASC",
    )
    fun observeByEntryId(entryId: String): Flow<List<CommentEntity>>

    @Query("SELECT * FROM comments WHERE uuid = :uuid")
    suspend fun getByUuid(uuid: String): CommentEntity?

    @Upsert
    suspend fun upsert(comment: CommentEntity)

    /** 物理删行仅供本地清理；删除评论须写 deleted 墓碑（§4）。 */
    @Delete
    suspend fun delete(comment: CommentEntity)

    @Query("DELETE FROM comments WHERE uuid = :uuid")
    suspend fun deleteByUuid(uuid: String)
}

@Dao
interface BookmarkDao {
    @Query("SELECT * FROM bookmarks")
    fun observeBookmarks(): Flow<List<BookmarkEntity>>

    @Query("SELECT * FROM bookmarks WHERE entry_id = :entryId")
    suspend fun getByEntryId(entryId: String): BookmarkEntity?

    @Upsert
    suspend fun upsert(bookmark: BookmarkEntity)

    /** 物理删行仅供本地清理；取消收藏须写 deleted=1 墓碑（§4）。 */
    @Delete
    suspend fun delete(bookmark: BookmarkEntity)

    @Query("DELETE FROM bookmarks WHERE entry_id = :entryId")
    suspend fun deleteByEntryId(entryId: String)
}

@Dao
interface SnapshotDao {
    @Query(
        "SELECT * FROM snapshots WHERE entry_id = :entryId " +
            "ORDER BY created_at DESC, id DESC",
    )
    fun observeByEntryId(entryId: String): Flow<List<SnapshotEntity>>

    @Query("SELECT * FROM snapshots WHERE id = :id")
    suspend fun getById(id: Long): SnapshotEntity?

    @Upsert
    suspend fun upsert(snapshot: SnapshotEntity)

    @Delete
    suspend fun delete(snapshot: SnapshotEntity)

    @Query("DELETE FROM snapshots WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM snapshots WHERE entry_id = :entryId")
    suspend fun deleteByEntryId(entryId: String)
}

@Dao
interface AttachmentDao {
    /** 活附件（墓碑 deleted=1 不命中）。 */
    @Query(
        "SELECT * FROM attachments WHERE entry_id = :entryId " +
            "AND deleted = 0 ORDER BY file_name ASC, id ASC",
    )
    fun observeByEntryId(entryId: String): Flow<List<AttachmentEntity>>

    @Query("SELECT * FROM attachments WHERE id = :id")
    suspend fun getById(id: String): AttachmentEntity?

    @Upsert
    suspend fun upsert(attachment: AttachmentEntity)

    /** 物理删行仅供本地清理；删除附件须写 deleted=1 墓碑（§6）。 */
    @Delete
    suspend fun delete(attachment: AttachmentEntity)

    @Query("DELETE FROM attachments WHERE id = :id")
    suspend fun deleteById(id: String)
}

@Dao
interface DraftDao {
    @Query("SELECT * FROM drafts ORDER BY updated_at DESC, draft_id DESC")
    fun observeDrafts(): Flow<List<DraftEntity>>

    @Query("SELECT * FROM drafts WHERE draft_id = :draftId")
    suspend fun getById(draftId: String): DraftEntity?

    @Query("SELECT COUNT(*) FROM drafts")
    fun observeCount(): Flow<Int>

    @Upsert
    suspend fun upsert(draft: DraftEntity)

    @Delete
    suspend fun delete(draft: DraftEntity)

    @Query("DELETE FROM drafts WHERE draft_id = :draftId")
    suspend fun deleteById(draftId: String)
}

@Dao
interface TrashDao {
    @Query("SELECT * FROM trash ORDER BY deleted_at DESC, id DESC")
    fun observeTrash(): Flow<List<TrashEntity>>

    @Query("SELECT * FROM trash WHERE id = :id")
    suspend fun getById(id: String): TrashEntity?

    @Upsert
    suspend fun upsert(item: TrashEntity)

    @Delete
    suspend fun delete(item: TrashEntity)

    @Query("DELETE FROM trash WHERE id = :id")
    suspend fun deleteById(id: String)
}

@Dao
interface TemplateDao {
    @Query("SELECT * FROM templates ORDER BY created_at ASC, id ASC")
    fun observeTemplates(): Flow<List<TemplateEntity>>

    @Query("SELECT * FROM templates WHERE id = :id")
    suspend fun getById(id: String): TemplateEntity?

    @Upsert
    suspend fun upsert(template: TemplateEntity)

    @Delete
    suspend fun delete(template: TemplateEntity)

    @Query("DELETE FROM templates WHERE id = :id")
    suspend fun deleteById(id: String)
}

@Dao
interface SettingDao {
    @Query("SELECT * FROM settings")
    fun observeSettings(): Flow<List<SettingEntity>>

    @Query("SELECT * FROM settings WHERE key = :key")
    suspend fun getByKey(key: String): SettingEntity?

    @Query("SELECT value FROM settings WHERE key = :key")
    fun observeValue(key: String): Flow<String?>

    @Upsert
    suspend fun upsert(setting: SettingEntity)

    @Delete
    suspend fun delete(setting: SettingEntity)

    @Query("DELETE FROM settings WHERE key = :key")
    suspend fun deleteByKey(key: String)
}
