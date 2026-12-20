package com.teddyhn.beary.data.model

/**
 * 本地日记条目。
 *
 * 纯本地优先：正文只存本机，Room 落盘（见 data/local）。
 * 附件、暗格、上锁、快照等后续切片再扩展字段。
 */
data class DiaryEntry(
    val id: String,
    val title: String = "",
    val body: String = "",
    val createdAtEpochMillis: Long,
    val updatedAtEpochMillis: Long,
    val bookId: String? = null,
    val tags: List<String> = emptyList(),
    val isPinned: Boolean = false,
)
