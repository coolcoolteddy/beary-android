package com.teddyhn.beary.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

/**
 * 本地数据库。纯本地优先：正文只存本机，不经服务器。
 *
 * 骨架阶段 exportSchema = false；正式版前打开 schema 导出并写迁移，
 * 不许用 destructive migration 丢用户日记。
 */
@Database(
    entities = [DiaryEntryEntity::class],
    version = 1,
    exportSchema = false,
)
abstract class BearyDatabase : RoomDatabase() {
    abstract fun diaryDao(): DiaryDao

    companion object {
        fun create(context: Context): BearyDatabase =
            Room.databaseBuilder(
                context.applicationContext,
                BearyDatabase::class.java,
                "beary.db",
            ).build()
    }
}
