package com.teddyhn.beary.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import com.teddyhn.beary.data.local.DiaryRepository
import com.teddyhn.beary.data.model.DiaryEntry
import com.teddyhn.beary.ui.editor.EditorScreen
import com.teddyhn.beary.ui.review.ReviewScreen
import com.teddyhn.beary.ui.timeline.TimelineScreen
import java.util.UUID
import kotlinx.coroutines.launch

private sealed interface Screen {
    data object Timeline : Screen
    data object Review : Screen
    data class Editor(val existing: DiaryEntry?) : Screen
}

/**
 * 骨架导航：三屏状态切换，先不引 Navigation 库。
 * 仓储由 MainActivity 注入（Room 落盘），保存/删除后回时间线，列表靠 Flow 自动刷新。
 */
@Composable
fun BearyApp(repository: DiaryRepository) {
    var screen by remember { mutableStateOf<Screen>(Screen.Timeline) }
    val entries by repository.observeEntries().collectAsState(initial = emptyList())
    val scope = rememberCoroutineScope()

    when (val current = screen) {
        Screen.Timeline -> TimelineScreen(
            entries = entries,
            onWriteClick = { screen = Screen.Editor(existing = null) },
            onEntryClick = { entry -> screen = Screen.Editor(existing = entry) },
            onReviewClick = { screen = Screen.Review },
        )
        Screen.Review -> ReviewScreen(
            onTimelineClick = { screen = Screen.Timeline },
            onWriteClick = { screen = Screen.Editor(existing = null) },
        )
        is Screen.Editor -> EditorScreen(
            initial = current.existing,
            onBack = { screen = Screen.Timeline },
            onSave = { title, body ->
                val now = System.currentTimeMillis()
                val existing = current.existing
                scope.launch {
                    repository.upsert(
                        if (existing != null) {
                            existing.copy(
                                title = title,
                                body = body,
                                updatedAtEpochMillis = now,
                            )
                        } else {
                            // 新建篇 updatedAt 留 null=从未编辑（协议 §0）
                            DiaryEntry(
                                id = UUID.randomUUID().toString(),
                                title = title,
                                body = body,
                                createdAtEpochMillis = now,
                            )
                        },
                    )
                }
                screen = Screen.Timeline
            },
            onDelete = current.existing?.let { existing ->
                {
                    scope.launch { repository.delete(existing.id) }
                    screen = Screen.Timeline
                }
            },
        )
    }
}
