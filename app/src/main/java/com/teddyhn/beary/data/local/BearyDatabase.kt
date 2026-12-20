package com.teddyhn.beary.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

/**
 * 本地数据库。纯本地优先：正文只存本机，不经服务器；单库单桶，
 * 不按账号分库（docs/protocol/data-model.md §0）。
 *
 * version 2 与 iOS 数据模型对齐（§11）；exportSchema 打开，schema
 * json 生成到 app/schemas/ 并随仓库提交。迁移只许写 Migration，
 * 不许 destructive migration 丢用户日记。
 */
@Database(
    entities = [
        DiaryEntryEntity::class,
        BookEntity::class,
        BookAssignmentEntity::class,
        EntryTagEntity::class,
        CommentEntity::class,
        BookmarkEntity::class,
        SnapshotEntity::class,
        AttachmentEntity::class,
        DraftEntity::class,
        TrashEntity::class,
        TemplateEntity::class,
        SettingEntity::class,
    ],
    version = 2,
    exportSchema = true,
)
abstract class BearyDatabase : RoomDatabase() {
    abstract fun diaryDao(): DiaryDao
    abstract fun bookDao(): BookDao
    abstract fun bookAssignmentDao(): BookAssignmentDao
    abstract fun entryTagDao(): EntryTagDao
    abstract fun commentDao(): CommentDao
    abstract fun bookmarkDao(): BookmarkDao
    abstract fun snapshotDao(): SnapshotDao
    abstract fun attachmentDao(): AttachmentDao
    abstract fun draftDao(): DraftDao
    abstract fun trashDao(): TrashDao
    abstract fun templateDao(): TemplateDao
    abstract fun settingDao(): SettingDao

    companion object {
        fun create(context: Context): BearyDatabase =
            Room.databaseBuilder(
                context.applicationContext,
                BearyDatabase::class.java,
                "beary.db",
            ).addMigrations(Migrations.MIGRATION_1_2)
                .build()
    }
}
