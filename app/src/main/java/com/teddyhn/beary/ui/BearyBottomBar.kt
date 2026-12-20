package com.teddyhn.beary.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.teddyhn.beary.R

enum class BottomTab { Timeline, Review }

/**
 * 底栏两段胶囊 + 右下橙色加号，与批准预览一致。
 * 图标全是 iOS 官方手绘原图（drawable-nodpi），不自画。
 */
@Composable
fun BearyBottomBar(
    selected: BottomTab,
    onTabSelected: (BottomTab) -> Unit,
    onWriteClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Surface(
            shape = RoundedCornerShape(999.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            shadowElevation = 2.dp,
        ) {
            Row(modifier = Modifier.padding(4.dp)) {
                BottomSegment(
                    iconRes = R.drawable.icon_home,
                    label = "时间线",
                    selected = selected == BottomTab.Timeline,
                    onClick = { onTabSelected(BottomTab.Timeline) },
                )
                BottomSegment(
                    iconRes = R.drawable.icon_history,
                    label = "回顾",
                    selected = selected == BottomTab.Review,
                    onClick = { onTabSelected(BottomTab.Review) },
                )
            }
        }
        Spacer(modifier = Modifier.weight(1f))
        Surface(
            shape = CircleShape,
            color = MaterialTheme.colorScheme.primary,
            shadowElevation = 4.dp,
            modifier = Modifier
                .size(56.dp)
                .clip(CircleShape)
                .clickable(role = Role.Button, onClick = onWriteClick),
        ) {
            Icon(
                painter = painterResource(R.drawable.icon_plus),
                contentDescription = "写日记",
                tint = Color.White,
                modifier = Modifier
                    .padding(16.dp)
                    .size(24.dp),
            )
        }
    }
}

@Composable
private fun BottomSegment(
    @DrawableRes iconRes: Int,
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val background = if (selected) {
        MaterialTheme.colorScheme.surfaceContainerHighest
    } else {
        Color.Transparent
    }
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(background)
            .clickable(role = Role.Tab, onClick = onClick)
            .heightIn(min = 48.dp)
            .padding(horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        Icon(
            painter = painterResource(iconRes),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.size(22.dp),
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}
