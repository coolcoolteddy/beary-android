package com.teddyhn.beary.data.local

import com.teddyhn.beary.data.model.DiaryEntry
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/** 本地仓储接口。UI 只认这个接口，落盘实现可替换。 */
interface DiaryRepository {
    fun observeEntries(): Flow<List<DiaryEntry>>
    suspend fun upsert(entry: DiaryEntry)
    suspend fun delete(id: String)
}

/** Room 实现：条目落盘到本机数据库，进程重启不丢。 */
class RoomDiaryRepository(
    private val dao: DiaryDao,
) : DiaryRepository {

    override fun observeEntries(): Flow<List<DiaryEntry>> =
        dao.observeEntries().map { entities -> entities.map { it.toModel() } }

    override suspend fun upsert(entry: DiaryEntry) {
        dao.upsert(DiaryEntryEntity.fromModel(entry))
    }

    override suspend fun delete(id: String) {
        dao.deleteById(id)
    }
}
