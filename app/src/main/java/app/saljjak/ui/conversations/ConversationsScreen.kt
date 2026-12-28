package app.saljjak.ui.conversations

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.DoneAll
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.MarkChatUnread
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import app.saljjak.capture.NotificationParser
import app.saljjak.Core
import app.saljjak.capture.ServiceStatus
import app.saljjak.container
import app.saljjak.data.db.ExclusionEntity
import app.saljjak.data.db.ExclusionType
import app.saljjak.data.db.RoomEntity
import app.saljjak.data.db.RoomWithUnread
import app.saljjak.ui.common.AppIcon
import app.saljjak.ui.common.ConfirmDialog
import app.saljjak.ui.common.EmptyState
import app.saljjak.ui.common.LocalCore
import app.saljjak.ui.common.TextInputDialog
import app.saljjak.ui.common.TimeFormat
import app.saljjak.ui.common.appLabel
import app.saljjak.ui.common.rememberContainer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class ConversationsViewModel(private val core: Core) : ViewModel() {
    val appFilter = MutableStateFlow<String?>(null)
    val unreadOnly = MutableStateFlow(false)
    val favoritesOnly = MutableStateFlow(false)

    private val all = core.db.rooms().observeRooms(archived = false)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val packages = combine(all, appFilter) { list, _ -> list.map { it.room.packageName }.distinct() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val rooms = combine(all, appFilter, unreadOnly, favoritesOnly) { list, app, unread, fav ->
        list.filter { r ->
            (app == null || r.room.packageName == app) && (!unread || r.unread > 0) && (!fav || r.room.favorite)
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    fun setPinned(r: RoomEntity, v: Boolean) = viewModelScope.launch { core.db.rooms().setPinned(r.id, v) }
    fun setFavorite(r: RoomEntity, v: Boolean) = viewModelScope.launch { core.db.rooms().setFavorite(r.id, v) }
    fun setArchived(r: RoomEntity, v: Boolean) = viewModelScope.launch { core.db.rooms().setArchived(r.id, v) }
    fun setAlias(r: RoomEntity, alias: String) = viewModelScope.launch { core.db.rooms().setAlias(r.id, alias.ifBlank { null }) }
    fun markRead(r: RoomEntity) = viewModelScope.launch { core.db.messages().markRoomRead(r.id) }
    fun markAllRead() = viewModelScope.launch { core.db.messages().markAllRead() }
    fun delete(r: RoomEntity) = viewModelScope.launch { core.messages.deleteRoom(r.id) }
    fun excludeAndDelete(r: RoomEntity, deleteHistory: Boolean) = viewModelScope.launch {
        core.db.exclusions().insert(
            ExclusionEntity(type = ExclusionType.ROOM, packageName = r.packageName, value = r.roomKey, label = r.displayName, createdAt = System.currentTimeMillis())
        )
        if (deleteHistory) core.messages.deleteRoom(r.id)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ConversationsScreen(onOpenRoom: (Long) -> Unit, onOpenSettings: (String) -> Unit) {
    val core = LocalCore.current
    val vm: ConversationsViewModel = viewModel { ConversationsViewModel(core) }
    val rooms by vm.rooms.collectAsState()
    val packages by vm.packages.collectAsState()
    val appFilter by vm.appFilter.collectAsState()
    val unreadOnly by vm.unreadOnly.collectAsState()
    val favOnly by vm.favoritesOnly.collectAsState()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("대화") },
                actions = {
                    IconButton(onClick = { vm.markAllRead() }) { Icon(Icons.Outlined.DoneAll, "모두 확인함으로 표시") }
                },
            )
        },
        contentWindowInsets = androidx.compose.foundation.layout.WindowInsets(0),
    ) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding)) {
            item { StatusBanner(onOpenSettings) }
            item {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    item { FilterChip(selected = appFilter == null && !unreadOnly && !favOnly, onClick = { vm.appFilter.value = null; vm.unreadOnly.value = false; vm.favoritesOnly.value = false }, label = { Text("전체") }) }
                    item { FilterChip(selected = unreadOnly, onClick = { vm.unreadOnly.value = !unreadOnly }, label = { Text("안 읽음") }) }
                    item { FilterChip(selected = favOnly, onClick = { vm.favoritesOnly.value = !favOnly }, label = { Text("즐겨찾기") }) }
                    items(packages, key = { it }) { pkg ->
                        FilterChip(
                            selected = appFilter == pkg,
                            onClick = { vm.appFilter.value = if (appFilter == pkg) null else pkg },
                            label = { Text(appLabel(pkg)) },
                            leadingIcon = { AppIcon(pkg, 18.dp) },
                        )
                    }
                }
            }
            val list = rooms
            if (list != null && list.isEmpty()) {
                item {
                    EmptyState(
                        if (appFilter != null || unreadOnly || favOnly) "조건에 맞는 대화가 없습니다" else "아직 기록된 대화가 없습니다",
                        if (appFilter != null || unreadOnly || favOnly) null else "기록 대상 앱에서 알림이 오면 여기에 표시됩니다.",
                    )
                }
            }
            items(list.orEmpty(), key = { it.room.id }) { r ->
                RoomRow(r, vm, onOpenRoom)
            }
        }
    }
}

@Composable
private fun StatusBanner(onOpenSettings: (String) -> Unit) {
    val ctx = LocalContext.current
    val container = rememberContainer()
    val settings by container.settingsState.collectAsState()
    val status by ServiceStatus.state.collectAsState()
    var granted by remember { mutableStateOf(ServiceStatus.isPermissionGranted(ctx)) }
    val scope = rememberCoroutineScope()
    LifecycleResumeEffect(Unit) {
        granted = ServiceStatus.isPermissionGranted(ctx)
        if (granted && !ServiceStatus.state.value.connected) ServiceStatus.requestRebind(ctx)
        onPauseOrDispose { }
    }
    val (text, action, onAction) = when {
        !granted -> Triple("알림 접근 권한이 꺼져 있어 메시지를 기록할 수 없습니다.", "허용하기") {
            container.lockManager.allowExternalScreen()
            ctx.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
        settings.capturePaused -> Triple("메시지 기록이 일시정지되어 있습니다.", "재개") {
            scope.launch { container.settings.setCapturePaused(false) }
            Unit
        }
        !status.connected -> Triple("알림 수집 서비스 연결을 기다리는 중입니다.", "진단") { onOpenSettings("settings/diagnostics") }
        else -> return
    }
    Card(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
    ) {
        Row(Modifier.padding(start = 16.dp, end = 8.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            TextButton(onClick = onAction) { Text(action) }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun RoomRow(r: RoomWithUnread, vm: ConversationsViewModel, onOpenRoom: (Long) -> Unit) {
    val room = r.room
    var menu by remember { mutableStateOf(false) }
    var aliasDialog by remember { mutableStateOf(false) }
    var deleteDialog by remember { mutableStateOf(false) }
    var excludeDialog by remember { mutableStateOf(false) }

    Box {
        Row(
            Modifier
                .fillMaxWidth()
                .combinedClickable(onClick = { onOpenRoom(room.id) }, onLongClick = { menu = true })
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AppIcon(room.packageName, 44.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (room.isGroup) {
                        Icon(Icons.Outlined.Groups, "단체 대화", Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.width(4.dp))
                    }
                    Text(
                        room.displayName, style = MaterialTheme.typography.titleSmall,
                        fontWeight = if (r.unread > 0) FontWeight.Bold else FontWeight.Medium,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false),
                    )
                    if (room.pinned) {
                        Spacer(Modifier.width(4.dp))
                        Icon(Icons.Filled.PushPin, "고정됨", Modifier.size(14.dp), tint = MaterialTheme.colorScheme.primary)
                    }
                    if (room.favorite) {
                        Spacer(Modifier.width(2.dp))
                        Icon(Icons.Filled.Star, "즐겨찾기", Modifier.size(14.dp), tint = MaterialTheme.colorScheme.tertiary)
                    }
                }
                Text(
                    if (room.lastSender != null && (room.isGroup || room.lastSender == NotificationParser.SELF_NAME)) "${room.lastSender}: ${room.lastPreview}" else room.lastPreview,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.width(8.dp))
            Column(horizontalAlignment = Alignment.End) {
                Text(TimeFormat.short(room.lastMessageAt), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.size(4.dp))
                if (r.unread > 0) {
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(50))
                            .background(MaterialTheme.colorScheme.primary)
                            .padding(horizontal = 7.dp, vertical = 1.dp),
                    ) {
                        Text(
                            if (r.unread > 999) "999+" else r.unread.toString(),
                            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onPrimary,
                        )
                    }
                }
            }
        }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            DropdownMenuItem(text = { Text(if (room.pinned) "고정 해제" else "상단 고정") }, onClick = { vm.setPinned(room, !room.pinned); menu = false })
            DropdownMenuItem(text = { Text(if (room.favorite) "즐겨찾기 해제" else "즐겨찾기") }, onClick = { vm.setFavorite(room, !room.favorite); menu = false })
            if (r.unread > 0) DropdownMenuItem(text = { Text("확인함으로 표시") }, onClick = { vm.markRead(room); menu = false })
            DropdownMenuItem(text = { Text("별칭 지정") }, onClick = { aliasDialog = true; menu = false })
            DropdownMenuItem(text = { Text("보관(목록에서 숨기기)") }, onClick = { vm.setArchived(room, true); menu = false })
            DropdownMenuItem(text = { Text("이 대화방 기록 제외") }, onClick = { excludeDialog = true; menu = false })
            DropdownMenuItem(text = { Text("대화 기록 삭제", color = MaterialTheme.colorScheme.error) }, onClick = { deleteDialog = true; menu = false })
        }
    }
    HorizontalDivider(Modifier.padding(start = 72.dp), color = MaterialTheme.colorScheme.outlineVariant)

    if (aliasDialog) {
        TextInputDialog("별칭 지정", room.alias.orEmpty(), "비우면 원래 이름(${room.title})", onConfirm = { vm.setAlias(room, it) }, onDismiss = { aliasDialog = false })
    }
    if (deleteDialog) {
        ConfirmDialog(
            "대화 기록 삭제", "'${room.displayName}'의 저장된 메시지와 이미지를 모두 삭제합니다.",
            confirmLabel = "삭제", destructive = true, onConfirm = { vm.delete(room) }, onDismiss = { deleteDialog = false },
        )
    }
    if (excludeDialog) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { excludeDialog = false },
            title = { Text("이 대화방 기록 제외") },
            text = { Text("앞으로 '${room.displayName}'의 메시지를 기록하지 않습니다. 제외 목록은 설정에서 해제할 수 있습니다.") },
            confirmButton = {
                TextButton(onClick = { vm.excludeAndDelete(room, true); excludeDialog = false }) {
                    Text("제외 + 기록 삭제", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = { excludeDialog = false }) { Text("취소") }
                    TextButton(onClick = { vm.excludeAndDelete(room, false); excludeDialog = false }) { Text("제외만") }
                }
            },
        )
    }
}
