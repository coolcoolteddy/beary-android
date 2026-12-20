package com.teddyhn.beary.ui.review

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.teddyhn.beary.ui.BearyBottomBar
import com.teddyhn.beary.ui.BottomTab

/** 回顾空态占位：热力图、月历等后续切片再接，先不假装有内容。 */
@Composable
fun ReviewScreen(
    onTimelineClick: () -> Unit,
    onWriteClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    BackHandler(onBack = onTimelineClick)
    Scaffold(
        modifier = modifier,
        bottomBar = {
            BearyBottomBar(
                selected = BottomTab.Review,
                onTabSelected = { tab ->
                    if (tab == BottomTab.Timeline) onTimelineClick()
                },
                onWriteClick = onWriteClick,
            )
        },
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentAlignment = Alignment.TopCenter,
        ) {
            Text(
                text = "写下第一篇，这里慢慢长出来。",
                modifier = Modifier.padding(top = 120.dp),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
