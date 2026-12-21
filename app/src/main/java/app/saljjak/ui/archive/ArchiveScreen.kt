package app.saljjak.ui.archive

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.saljjak.ui.chat.MediaGrid
import app.saljjak.ui.common.AppIcon
import app.saljjak.ui.common.EmptyState
import app.saljjak.ui.common.LocalCore
import app.saljjak.ui.common.TimeFormat
import app.saljjak.ui.search.ResultRow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ArchiveScreen(
    onOpenRoom: (Long) -> Unit,
    onOpenMessage: (Long, Long) -> Unit,
    onOpenImage: (Long) -> Unit,
) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    Scaffold(
        topBar = { TopAppBar(title = { Text("보관함") }) },
        contentWindowInsets = androidx.compose.foundation.layout.WindowInsets(0),
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            PrimaryTabRow(selectedTabIndex = tab) {
                listOf("북마크", "사진", "보관된 대화").forEachIndexed { i, t ->
                    Tab(selected = tab == i, onClick = { tab = i }, text = { Text(t) })
                }
            }
            when (tab) {
                0 -> Bookmarks(onOpenMessage)
                1 -> AllPhotos(onOpenImage)
                else -> ArchivedRooms(onOpenRoom)
            }
        }
    }
}

@Composable
private fun Bookmarks(onOpenMessage: (Long, Long) -> Unit) {
    val core = LocalCore.current
    val list by remember { core.db.messages().observeBookmarks() }.collectAsState(initial = null)
    val l = list ?: return
    if (l.isEmpty()) {
        EmptyState("북마크한 메시지가 없습니다", "대화에서 메시지를 길게 눌러 북마크할 수 있습니다. 북마크한 메시지는 자동 삭제되지 않습니다.")
        return
    }
    LazyColumn(Modifier.fillMaxSize()) {
        items(l, key = { it.message.id }) { r -> ResultRow(r, "", "") { onOpenMessage(r.message.roomId, r.message.id) } }
    }
}

@Composable
private fun AllPhotos(onOpenImage: (Long) -> Unit) {
    val core = LocalCore.current
    val media by remember { core.db.media().observeAll().map { l -> l.map { it.media } } }.collectAsState(initial = null)
    MediaGrid(media, onOpenImage)
}

@Composable
private fun ArchivedRooms(onOpenRoom: (Long) -> Unit) {
    val core = LocalCore.current
    val scope = rememberCoroutineScope()
    val rooms by remember { core.db.rooms().observeRooms(archived = true) }.collectAsState(initial = null)
    val l = rooms ?: return
    if (l.isEmpty()) {
        EmptyState("보관된 대화가 없습니다", "대화 목록에서 대화방을 길게 눌러 보관할 수 있습니다. 보관한 대화방도 계속 기록됩니다.")
        return
    }
    LazyColumn(Modifier.fillMaxSize()) {
        items(l, key = { it.room.id }) { r ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable { onOpenRoom(r.room.id) }
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AppIcon(r.room.packageName, 40.dp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(r.room.displayName, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        "${TimeFormat.short(r.room.lastMessageAt)} · ${r.room.lastPreview}",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
                TextButton(onClick = { scope.launch { core.db.rooms().setArchived(r.room.id, false) } }) { Text("보관 해제") }
            }
            HorizontalDivider(Modifier.padding(start = 68.dp), color = MaterialTheme.colorScheme.outlineVariant)
        }
    }
}
