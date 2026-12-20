package com.teddyhn.beary.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.teddyhn.beary.data.model.DiaryEntry

/**
 * Room 落盘实体。字段与 [DiaryEntry] 一一对应，tags 以单元分隔符拼接存储
 * （标签本身不含控制字符，骨架阶段够用；后续标签独立成表再迁移）。
 */
@Entity(tableName = "diary_entries")
data class DiaryEntryEntity(
    @PrimaryKey val id: String,
    val title: String,
    val body: String,
    val createdAtEpochMillis: Long,
    val updatedAtEpochMillis: Long,
    val bookId: String?,
    val tags: String,
    val isPinned: Boolean,
) {
    fun toModel(): DiaryEntry = DiaryEntry(
        id = id,
        title = title,
        body = body,
        createdAtEpochMillis = createdAtEpochMillis,
        updatedAtEpochMillis = updatedAtEpochMillis,
        bookId = bookId,
        tags = if (tags.isEmpty()) emptyList() else tags.split(TAG_SEPARATOR),
        isPinned = isPinned,
    )

    companion object {
        private const val TAG_SEPARATOR = "\u001F"

        fun fromModel(entry: DiaryEntry): DiaryEntryEntity = DiaryEntryEntity(
            id = entry.id,
            title = entry.title,
            body = entry.body,
            createdAtEpochMillis = entry.createdAtEpochMillis,
            updatedAtEpochMillis = entry.updatedAtEpochMillis,
            bookId = entry.bookId,
            tags = entry.tags.joinToString(TAG_SEPARATOR),
            isPinned = entry.isPinned,
        )
    }
}
