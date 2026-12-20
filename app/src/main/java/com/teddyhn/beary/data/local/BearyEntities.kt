package com.teddyhn.beary.data.local

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * diary_entries 之外的全部表，字段对拍 docs/protocol/data-model.md
 * §2–§8。通用约定：时间一律毫秒 Long（iOS 秒级字段在协议边界 ×1000，
 * 见 §0）；墓碑行保留不删（评论/收藏/附件/解绑指派），同步与备份靠
 * 墓碑传播删除；不设外键——墓碑与跨端导入的孤儿行须能落盘，
 * 引用完整性由仓储/同步层维护。
 */

/** 日记本（§2）。默认本固定 id default-book-life / default-book-work。 */
@Entity(tableName = "books")
data class BookEntity(
    @PrimaryKey val id: String,
    val name: String,
    /** 封面主题 rawValue，16 档（none/halloween/spring/…/muertos）。 */
    @ColumnInfo(name = "cover_theme") val coverTheme: String,
    @ColumnInfo(name = "custom_cover_image_file_name")
    val customCoverImageFileName: String?,
    @ColumnInfo(name = "custom_cover_image_key")
    val customCoverImageKey: String?,
    @ColumnInfo(name = "custom_cover_color_hex")
    val customCoverColorHex: String?,
    /** 封面字体目录 id；null=从未选过（封面不印本名）。 */
    @ColumnInfo(name = "cover_font") val coverFont: String?,
    @ColumnInfo(name = "created_at") val createdAtEpochMillis: Long,
    /** 最后改动，LWW 判定；0=老文件无此字段，同步退回 created_at。 */
    @ColumnInfo(name = "updated_at") val updatedAtEpochMillis: Long,
    @ColumnInfo(name = "sort_order") val sortOrder: Int,
)

/**
 * 篇→本指派（§2）。book_id 为空行即解绑墓碑，不可直接删行，
 * 否则同步/备份无法传播解绑。
 */
@Entity(
    tableName = "book_assignments",
    indices = [Index(value = ["book_id"])],
)
data class BookAssignmentEntity(
    @PrimaryKey @ColumnInfo(name = "entry_id") val entryId: String,
    @ColumnInfo(name = "book_id") val bookId: String?,
    @ColumnInfo(name = "updated_at") val updatedAtEpochMillis: Long,
)

/** 标签子表（§3）：无独立标签实体，标签统计为派生查询。 */
@Entity(
    tableName = "entry_tags",
    primaryKeys = ["entry_id", "tag"],
    indices = [Index(value = ["tag"])],
)
data class EntryTagEntity(
    @ColumnInfo(name = "entry_id") val entryId: String,
    val tag: String,
    val position: Int,
)

/**
 * 评论与批注（§4）。deleted 墓碑恒胜、长留不回收，墓碑剥离正文/图/锚点；
 * anchor_json 为空=文末评论，非空=段下批注（BearyAnnotationAnchor 原样往返）。
 */
@Entity(
    tableName = "comments",
    indices = [Index(value = ["entry_id"])],
)
data class CommentEntity(
    @PrimaryKey val uuid: String,
    @ColumnInfo(name = "entry_id") val entryId: String,
    val content: String,
    @ColumnInfo(name = "image_hash") val imageHash: String?,
    @ColumnInfo(name = "created_at") val createdAtEpochMillis: Long,
    val deleted: Boolean,
    @ColumnInfo(name = "anchor_json") val anchorJson: String?,
)

/** 收藏（§4）：deleted 0=活、1=取消墓碑；LWW，同毫秒墓碑胜。 */
@Entity(tableName = "bookmarks")
data class BookmarkEntity(
    @PrimaryKey @ColumnInfo(name = "entry_id") val entryId: String,
    @ColumnInfo(name = "bookmarked_at") val bookmarkedAtEpochMillis: Long,
    val deleted: Int,
)

/**
 * 快照（§5）：id 为 Int 口径（本地新建为负 id，分配口径 §12.3 未定），
 * Room 用 Long 承载；starred 只认显式 1；保留 30 天、星标永久（清理逻辑
 * 后续切片）。pending_starred 为离线星标待重放账；pending_clear 按篇
 * 存 settings 表（键名后续切片定）。
 */
@Entity(
    tableName = "snapshots",
    indices = [Index(value = ["entry_id"])],
)
data class SnapshotEntity(
    @PrimaryKey val id: Long,
    @ColumnInfo(name = "entry_id") val entryId: String?,
    val content: String?,
    val title: String?,
    @ColumnInfo(name = "created_at") val createdAtEpochMillis: Long?,
    val starred: Int?,
    @ColumnInfo(name = "pending_starred") val pendingStarred: Boolean?,
)

/**
 * 文件附件（§6）：与同步记录合一，deleted=1 为墓碑行保留、字节可删。
 * entry_id 显式列（iOS 靠目录归属）。
 */
@Entity(
    tableName = "attachments",
    indices = [Index(value = ["entry_id"])],
)
data class AttachmentEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "entry_id") val entryId: String,
    @ColumnInfo(name = "file_name") val fileName: String,
    @ColumnInfo(name = "stored_name") val storedName: String,
    val size: Long,
    @ColumnInfo(name = "mime_type") val mimeType: String?,
    @ColumnInfo(name = "content_hash") val contentHash: String?,
    @ColumnInfo(name = "updated_at") val updatedAtEpochMillis: Long?,
    val deleted: Int,
)

/**
 * 草稿（§7）：content/title/updated_at 拆列供列表排序与计数，
 * 其余结构（图片/视频/语音/附件/引用快照等）整包 payload_json 原样往返。
 * updated_at 毫秒（iOS 草稿文件为秒，协议边界转换）。
 */
@Entity(tableName = "drafts")
data class DraftEntity(
    @PrimaryKey @ColumnInfo(name = "draft_id") val draftId: String,
    val content: String,
    val title: String?,
    @ColumnInfo(name = "payload_json") val payloadJson: String,
    @ColumnInfo(name = "updated_at") val updatedAtEpochMillis: Long,
)

/**
 * 回收站（§8）：原篇快照字段 + entry_snapshot_json（只留本机篇的完整
 * Entry 快照，本地恢复靠它，永不进同步腿）。image_keys_json 对应 iOS
 * TrashItem.imageKeys（JSON 键 images）。
 */
@Entity(tableName = "trash")
data class TrashEntity(
    @PrimaryKey val id: String,
    val content: String?,
    val title: String?,
    @ColumnInfo(name = "created_at") val createdAtEpochMillis: Long?,
    @ColumnInfo(name = "publish_at") val publishAtEpochMillis: Long?,
    val published: Int?,
    val visibility: String?,
    @ColumnInfo(name = "deleted_at") val deletedAtEpochMillis: Long?,
    /** 进桶时保留天数快照（免费 30 / Plus 90）。 */
    @ColumnInfo(name = "days_left") val daysLeft: Int?,
    @ColumnInfo(name = "tz_name") val tzName: String?,
    @ColumnInfo(name = "image_keys_json") val imageKeysJson: String?,
    @ColumnInfo(name = "is_vaulted") val isVaulted: Boolean,
    @ColumnInfo(name = "is_face_locked") val isFaceLocked: Boolean,
    @ColumnInfo(name = "is_device_only") val isDeviceOnly: Boolean,
    @ColumnInfo(name = "is_local_origin") val isLocalOrigin: Boolean,
    @ColumnInfo(name = "entry_snapshot_json") val entrySnapshotJson: String?,
)

/** 模板（§8）：时间毫秒（iOS 文件为秒，协议边界转换）。 */
@Entity(tableName = "templates")
data class TemplateEntity(
    @PrimaryKey val id: String,
    val name: String,
    val body: String,
    @ColumnInfo(name = "created_at") val createdAtEpochMillis: Long,
    @ColumnInfo(name = "updated_at") val updatedAtEpochMillis: Long,
)

/**
 * 设置键值（§8）：defaultsSeeded、头像记录、快照 pending_clear 等
 * 状态标记先进此表；键名清单待设置切片对拍（§12.5）。
 */
@Entity(tableName = "settings")
data class SettingEntity(
    @PrimaryKey val key: String,
    val value: String,
)
