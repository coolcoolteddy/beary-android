package com.teddyhn.beary.data.local

import androidx.room.withTransaction
import com.teddyhn.beary.data.model.DiaryEntry
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine

/** 本地仓储接口。UI 只认这个接口，落盘实现可替换。 */
interface DiaryRepository {
    fun observeEntries(): Flow<List<DiaryEntry>>
    suspend fun upsert(entry: DiaryEntry)
    suspend fun delete(id: String)
}

/**
 * Room 实现：条目落盘到本机数据库，进程重启不丢。
 * tags 在 entry_tags 子表，读写与条目同一事务拼装/拆分；
 * 归属日记本走 book_assignments，不在本仓储范围。
 */
class RoomDiaryRepository(
    private val database: BearyDatabase,
) : DiaryRepository {

    private val diaryDao: DiaryDao = database.diaryDao()
    private val entryTagDao: EntryTagDao = database.entryTagDao()

    override fun observeEntries(): Flow<List<DiaryEntry>> =
        combine(diaryDao.observeEntries(), entryTagDao.observeAll()) {
            entities, tagRows ->
            val tagsByEntry = tagRows.groupBy({ it.entryId }, { it.tag })
            entities.map { entity ->
                entity.toModel(tagsByEntry[entity.id].orEmpty())
            }
        }

    override suspend fun upsert(entry: DiaryEntry) {
        database.withTransaction {
            diaryDao.upsert(DiaryEntryEntity.fromModel(entry))
            entryTagDao.deleteByEntryId(entry.id)
            val tagRows = entry.tags.distinct().mapIndexed { position, tag ->
                EntryTagEntity(entryId = entry.id, tag = tag, position = position)
            }
            if (tagRows.isNotEmpty()) {
                entryTagDao.upsertAll(tagRows)
            }
        }
    }

    override suspend fun delete(id: String) {
        database.withTransaction {
            entryTagDao.deleteByEntryId(id)
            diaryDao.deleteById(id)
        }
    }
}
