package com.teddyhn.beary.data.local

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * 数据库迁移。铁律：不许 destructive migration 丢用户日记
 * （docs/protocol/data-model.md §9），每升一版写一条 Migration。
 *
 * DDL 须与 Room 由实体生成的 schema 逐列一致（类型/可空/主键/索引名），
 * 否则迁移后 Room 校验 TableInfo 失败。改实体时同步改这里并升版。
 */
object Migrations {

    /**
     * v1 骨架单表 diary_entries(id, title, body, createdAtEpochMillis,
     * updatedAtEpochMillis, bookId, tags, isPinned) → v2 与 iOS 对齐
     * （§11）：diary_entries 补齐核心字段并改 snake_case 列名、删 bookId
     * 改 book_assignments 指派、tags 分隔符拼接拆 entry_tags 子表，
     * 新增 books/comments/bookmarks/snapshots/attachments/drafts/
     * trash/templates/settings 表。
     *
     * 旧数据口径：updated_at 沿用旧值（旧版新建也写当前时刻，无法区分
     * 「从未编辑」，不伪造 null）；bookId 非空篇生成指派行（books 表
     * 为空，指派先行保留，待播种/同步补本）；新字段一律 NULL/0。
     */
    val MIGRATION_1_2: Migration = object : Migration(1, 2) {
        override fun migrate(db: SupportSQLiteDatabase) {
            // 新增表（diary_entries 与 entry_tags 的数据搬运在下面）
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `books` (" +
                    "`id` TEXT NOT NULL, `name` TEXT NOT NULL, " +
                    "`cover_theme` TEXT NOT NULL, " +
                    "`custom_cover_image_file_name` TEXT, " +
                    "`custom_cover_image_key` TEXT, " +
                    "`custom_cover_color_hex` TEXT, `cover_font` TEXT, " +
                    "`created_at` INTEGER NOT NULL, " +
                    "`updated_at` INTEGER NOT NULL, " +
                    "`sort_order` INTEGER NOT NULL, PRIMARY KEY(`id`))",
            )
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `book_assignments` (" +
                    "`entry_id` TEXT NOT NULL, `book_id` TEXT, " +
                    "`updated_at` INTEGER NOT NULL, " +
                    "PRIMARY KEY(`entry_id`))",
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS " +
                    "`index_book_assignments_book_id` " +
                    "ON `book_assignments` (`book_id`)",
            )
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `entry_tags` (" +
                    "`entry_id` TEXT NOT NULL, `tag` TEXT NOT NULL, " +
                    "`position` INTEGER NOT NULL, " +
                    "PRIMARY KEY(`entry_id`, `tag`))",
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_entry_tags_tag` " +
                    "ON `entry_tags` (`tag`)",
            )
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `comments` (" +
                    "`uuid` TEXT NOT NULL, `entry_id` TEXT NOT NULL, " +
                    "`content` TEXT NOT NULL, `image_hash` TEXT, " +
                    "`created_at` INTEGER NOT NULL, " +
                    "`deleted` INTEGER NOT NULL, `anchor_json` TEXT, " +
                    "PRIMARY KEY(`uuid`))",
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_comments_entry_id` " +
                    "ON `comments` (`entry_id`)",
            )
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `bookmarks` (" +
                    "`entry_id` TEXT NOT NULL, " +
                    "`bookmarked_at` INTEGER NOT NULL, " +
                    "`deleted` INTEGER NOT NULL, " +
                    "PRIMARY KEY(`entry_id`))",
            )
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `snapshots` (" +
                    "`id` INTEGER NOT NULL, `entry_id` TEXT, " +
                    "`content` TEXT, `title` TEXT, `created_at` INTEGER, " +
                    "`starred` INTEGER, `pending_starred` INTEGER, " +
                    "PRIMARY KEY(`id`))",
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_snapshots_entry_id` " +
                    "ON `snapshots` (`entry_id`)",
            )
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `attachments` (" +
                    "`id` TEXT NOT NULL, `entry_id` TEXT NOT NULL, " +
                    "`file_name` TEXT NOT NULL, " +
                    "`stored_name` TEXT NOT NULL, `size` INTEGER NOT NULL, " +
                    "`mime_type` TEXT, `content_hash` TEXT, " +
                    "`updated_at` INTEGER, `deleted` INTEGER NOT NULL, " +
                    "PRIMARY KEY(`id`))",
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_attachments_entry_id` " +
                    "ON `attachments` (`entry_id`)",
            )
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `drafts` (" +
                    "`draft_id` TEXT NOT NULL, `content` TEXT NOT NULL, " +
                    "`title` TEXT, `payload_json` TEXT NOT NULL, " +
                    "`updated_at` INTEGER NOT NULL, " +
                    "PRIMARY KEY(`draft_id`))",
            )
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `trash` (" +
                    "`id` TEXT NOT NULL, `content` TEXT, `title` TEXT, " +
                    "`created_at` INTEGER, `publish_at` INTEGER, " +
                    "`published` INTEGER, `visibility` TEXT, " +
                    "`deleted_at` INTEGER, `days_left` INTEGER, " +
                    "`tz_name` TEXT, `image_keys_json` TEXT, " +
                    "`is_vaulted` INTEGER NOT NULL, " +
                    "`is_face_locked` INTEGER NOT NULL, " +
                    "`is_device_only` INTEGER NOT NULL, " +
                    "`is_local_origin` INTEGER NOT NULL, " +
                    "`entry_snapshot_json` TEXT, PRIMARY KEY(`id`))",
            )
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `templates` (" +
                    "`id` TEXT NOT NULL, `name` TEXT NOT NULL, " +
                    "`body` TEXT NOT NULL, `created_at` INTEGER NOT NULL, " +
                    "`updated_at` INTEGER NOT NULL, PRIMARY KEY(`id`))",
            )
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `settings` (" +
                    "`key` TEXT NOT NULL, `value` TEXT NOT NULL, " +
                    "PRIMARY KEY(`key`))",
            )

            // 旧 bookId → 指派表（删旧表前搬）
            db.execSQL(
                "INSERT INTO `book_assignments` " +
                    "(`entry_id`, `book_id`, `updated_at`) " +
                    "SELECT `id`, `bookId`, `updatedAtEpochMillis` " +
                    "FROM `diary_entries` WHERE `bookId` IS NOT NULL",
            )

            // 旧 tags 分隔符拼接 → entry_tags 子表（保序）
            db.query("SELECT `id`, `tags` FROM `diary_entries`").use { cursor ->
                while (cursor.moveToNext()) {
                    val entryId = cursor.getString(0)
                    val joined = cursor.getString(1)
                    if (joined.isNullOrEmpty()) continue
                    joined.split(TAG_SEPARATOR)
                        .filter { it.isNotEmpty() }
                        .distinct()
                        .forEachIndexed { position, tag ->
                            db.execSQL(
                                "INSERT INTO `entry_tags` " +
                                    "(`entry_id`, `tag`, `position`) " +
                                    "VALUES (?, ?, ?)",
                                arrayOf<Any?>(entryId, tag, position),
                            )
                        }
                }
            }

            // diary_entries 重建为 v2 形态并搬数据
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `diary_entries_new` (" +
                    "`id` TEXT NOT NULL, `author_id` INTEGER, " +
                    "`author_name` TEXT, `author_avatar` TEXT, " +
                    "`author_cover` TEXT, `author_handle` TEXT, " +
                    "`body` TEXT NOT NULL, `title` TEXT NOT NULL, " +
                    "`images_json` TEXT, `live_videos_json` TEXT, " +
                    "`video_key` TEXT, `video_poster_key` TEXT, " +
                    "`video_duration` INTEGER, `img_dims_json` TEXT, " +
                    "`weather` TEXT, `temperature_c` INTEGER, " +
                    "`location_name` TEXT, `location_district` TEXT, " +
                    "`location_latitude` REAL, `location_longitude` REAL, " +
                    "`location_country` TEXT, `location_region` TEXT, " +
                    "`location_city` TEXT, `location_street` TEXT, " +
                    "`quote_id` TEXT, `quote_json` TEXT, " +
                    "`created_at` INTEGER NOT NULL, `publish_at` INTEGER, " +
                    "`edit_deadline` INTEGER, `updated_at` INTEGER, " +
                    "`is_public` INTEGER, `published_at` INTEGER, " +
                    "`visibility` TEXT, `tz_name` TEXT, " +
                    "`mentioned_user_id` INTEGER, `mentioned_name` TEXT, " +
                    "`is_locked` INTEGER, `is_pinned` INTEGER NOT NULL, " +
                    "`pinned_at` INTEGER, `is_archived` INTEGER NOT NULL, " +
                    "`archived_at` INTEGER, " +
                    "`is_face_locked` INTEGER NOT NULL, " +
                    "`face_locked_at` INTEGER, " +
                    "`device_only` INTEGER NOT NULL, " +
                    "`local_origin` INTEGER NOT NULL, " +
                    "`server_baseline_fingerprint` TEXT, " +
                    "`recipient_id` INTEGER, `recipient_name` TEXT, " +
                    "`emotes_json` TEXT, `transcript_text` TEXT, " +
                    "`voice_key` TEXT, `voice_duration` INTEGER, " +
                    "`voice_file_extension` TEXT, `extra_json` TEXT, " +
                    "PRIMARY KEY(`id`))",
            )
            db.execSQL(
                "INSERT INTO `diary_entries_new` (" +
                    "`id`, `body`, `title`, `created_at`, `updated_at`, " +
                    "`is_pinned`, `is_archived`, `is_face_locked`, " +
                    "`device_only`, `local_origin`) " +
                    "SELECT `id`, `body`, `title`, `createdAtEpochMillis`, " +
                    "`updatedAtEpochMillis`, `isPinned`, 0, 0, 0, 0 " +
                    "FROM `diary_entries`",
            )
            db.execSQL("DROP TABLE `diary_entries`")
            db.execSQL(
                "ALTER TABLE `diary_entries_new` " +
                    "RENAME TO `diary_entries`",
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS " +
                    "`index_diary_entries_created_at` " +
                    "ON `diary_entries` (`created_at`)",
            )
        }
    }

    /** v1 tags 拼接分隔符（单元分隔符），与骨架 DiaryEntryEntity 一致。 */
    private const val TAG_SEPARATOR = "\u001F"
}
