package app.saljjak.floating

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Chat
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.saljjak.data.settings.AppSettings
import app.saljjak.ui.common.TimeFormat
import app.saljjak.ui.theme.SaljjakTheme
import kotlinx.coroutines.flow.StateFlow

@Composable
internal fun FloatingBubble(
    controller: FloatingController,
    settings: StateFlow<AppSettings>,
    onDrag: (Float, Float) -> Unit,
    onDragEnd: () -> Unit,
    onTap: () -> Unit,
    onLongPress: () -> Unit,
) {
    val s by settings.collectAsState()
    val count by controller.unreadCount.collectAsState()
    SaljjakTheme(mode = s.theme) {
        Box(
            Modifier
                .fillMaxSize()
                .alpha(s.floatingAlpha)
                .pointerInput(Unit) { detectTapGestures(onTap = { onTap() }, onLongPress = { onLongPress() }) }
                .pointerInput(Unit) {
                    detectDragGestures(
                        onDragEnd = onDragEnd,
                        onDragCancel = onDragEnd,
                    ) { change, drag ->
                        change.consume()
                        onDrag(drag.x, drag.y)
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .padding(3.dp)
                    .shadow(4.dp, CircleShape)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.AutoMirrored.Outlined.Chat, contentDescription = "새 메시지",
                    tint = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.size((s.floatingSizeDp * 0.45f).dp),
                )
            }
            if (count > 0) {
                Box(
                    Modifier
                        .align(Alignment.TopEnd)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.error)
                        .padding(horizontal = 5.dp, vertical = 1.dp),
                ) {
                    Text(
                        if (count > 99) "99+" else count.toString(),
                        color = MaterialTheme.colorScheme.onError,
                        fontSize = 10.sp, fontWeight = FontWeight.Bold,
                    )
                }
            }
        }
    }
}

@Composable
internal fun FloatingPanel(
    controller: FloatingController,
    settings: StateFlow<AppSettings>,
    onOpenApp: (Long?) -> Unit,
    onMarkAllRead: () -> Unit,
    onClose: () -> Unit,
) {
    val s by settings.collectAsState()
    val items by controller.panelItems.collectAsState()
    val locked by controller.panelLocked.collectAsState()
    val count by controller.unreadCount.collectAsState()
    SaljjakTheme(mode = s.theme, fontScale = s.fontScale) {
        Surface(
            shape = RoundedCornerShape(20.dp),
            tonalElevation = 3.dp,
            shadowElevation = 8.dp,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(Modifier.padding(vertical = 12.dp)) {
                Text(
                    "확인하지 않은 메시지 $count",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                )
                if (locked) {
                    Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.Lock, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            "앱이 잠겨 있어 미리보기를 표시하지 않습니다.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                } else if (items.isEmpty()) {
                    Text(
                        "새 메시지가 없습니다.",
                        modifier = Modifier.padding(16.dp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    // weight: 화면이 낮아도(가로 모드 등) 아래 버튼이 잘리지 않고 목록만 줄어든다.
                    LazyColumn(Modifier.weight(1f, fill = false).heightIn(max = 360.dp)) {
                        items(items, key = { it.message.id }) { m ->
                            Column(
                                Modifier
                                    .fillMaxWidth()
                                    .clickable { onOpenApp(m.message.roomId) }
                                    .padding(horizontal = 16.dp, vertical = 8.dp)
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        m.roomName, style = MaterialTheme.typography.labelLarge,
                                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                                    )
                                    Text(
                                        TimeFormat.short(m.message.timestamp),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                Text(
                                    "${m.message.sender}: ${m.message.text}",
                                    style = MaterialTheme.typography.bodyMedium,
                                    maxLines = 3, overflow = TextOverflow.Ellipsis,
                                )
                            }
                            HorizontalDivider()
                        }
                    }
                }
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp),
                    horizontalArrangement = Arrangement.End,
                ) {
                    TextButton(onClick = onClose) { Text("닫기") }
                    if (!locked && count > 0) TextButton(onClick = onMarkAllRead) { Text("모두 확인") }
                    TextButton(onClick = { onOpenApp(null) }) { Text("앱 열기") }
                }
            }
        }
    }
}
