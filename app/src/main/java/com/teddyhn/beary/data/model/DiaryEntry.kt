package com.teddyhn.beary.data.model

/**
 * 本地日记条目，与 iOS `Entry`（BearyAPIModels.swift）字段对齐。
 *
 * 协议口径见 docs/protocol/data-model.md §1：时间一律毫秒，缺失=nil，
 * 判定 fail-closed（只认显式 true/1）。归属日记本不在本类上，
 * 走 book_assignments 指派表（§2），故无 bookId。
 *
 * images/liveVideos/imgDims/quote/emotes 在 iOS 是嵌套结构，P0 以原始
 * JSON 字符串承载（*Json 字段）原样往返，协议编解码切片再解析；
 * tags 独立成 entry_tags 子表，此处为拼装后的列表。
 * extraJson 兜底 iOS 新增的未知字段，导入不丢数据（§12.8 建议）。
 * snippet/videoUrl/videoPosterUrl/placeholder/message/isMine 为瞬时
 * 字段，不落盘（§1 表「不存」），故不在本类。
 */
data class DiaryEntry(
    val id: String,
    val authorId: Int? = null,
    val authorName: String? = null,
    val authorAvatar: String? = null,
    val authorCover: String? = null,
    val authorHandle: String? = null,
    /** 正文，iOS 字段名 content，含 [mood:key]/[gif:rand] 内联记号。 */
    val body: String = "",
    val title: String = "",
    val imagesJson: String? = null,
    val liveVideosJson: String? = null,
    val videoKey: String? = null,
    val videoPosterKey: String? = null,
    val videoDuration: Int? = null,
    val imgDimsJson: String? = null,
    val tags: List<String> = emptyList(),
    val weather: String? = null,
    val temperatureC: Int? = null,
    val locationName: String? = null,
    val locationDistrict: String? = null,
    val locationLatitude: Double? = null,
    val locationLongitude: Double? = null,
    val locationCountry: String? = null,
    val locationRegion: String? = null,
    val locationCity: String? = null,
    val locationStreet: String? = null,
    val quoteId: String? = null,
    val quoteJson: String? = null,
    val createdAtEpochMillis: Long,
    val publishAtEpochMillis: Long? = null,
    val editDeadlineEpochMillis: Long? = null,
    /** 最后编辑时刻；null=从未编辑（协议须可往返，见 §0/§11）。 */
    val updatedAtEpochMillis: Long? = null,
    val isPublic: Boolean? = null,
    /** 最近公开时刻；null=从未公开。 */
    val publishedAtEpochMillis: Long? = null,
    /** private/friends/public（旧可见性）。 */
    val visibility: String? = null,
    /** 写下时设备时区 IANA 标识，缺失回落 Asia/Shanghai，编辑不改。 */
    val tzName: String? = null,
    val mentionedUserId: Int? = null,
    val mentionedName: String? = null,
    /** 服务端可见性锁标记，与本地上锁 [isFaceLocked] 无关，勿混。 */
    val isLocked: Boolean? = null,
    val isPinned: Boolean = false,
    val pinnedAtEpochMillis: Long? = null,
    /** 暗格。 */
    val isArchived: Boolean = false,
    val archivedAtEpochMillis: Long? = null,
    /** 上锁（生物识别），纯本地+同步标记。 */
    val isFaceLocked: Boolean = false,
    val faceLockedAtEpochMillis: Long? = null,
    /** 只留在这台手机：不同步、不外发。 */
    val deviceOnly: Boolean = false,
    /** 本地独有（游客/导入）：随 iCloud/LAN 同步但不自动上传服务端。 */
    val localOrigin: Boolean = false,
    /** 冲突判定基线指纹（纯本地，同步切片再用，P0 预留）。 */
    val serverBaselineFingerprint: String? = null,
    val recipientId: Int? = null,
    val recipientName: String? = null,
    val emotesJson: String? = null,
    val transcriptText: String? = null,
    val voiceKey: String? = null,
    val voiceDuration: Int? = null,
    val voiceFileExtension: String? = null,
    val extraJson: String? = null,
)
