package app.saljjak.ui.chat

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.PersistableBundle
import android.widget.Toast
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.viewmodel.compose.viewModel
import app.saljjak.container
import app.saljjak.data.db.ChatMessage
import app.saljjak.data.db.MediaStatus
import app.saljjak.data.db.MessageEntity
import app.saljjak.ui.common.ConfirmDialog
import app.saljjak.ui.common.EmptyState
import app.saljjak.ui.common.EncryptedImage
import app.saljjak.ui.common.HighlightedText
import app.saljjak.ui.common.LocalCore
import app.saljjak.ui.common.MediaPlaceholder
import app.saljjak.ui.common.TextInputDialog
import app.saljjak.ui.common.TimeFormat
import app.saljjak.ui.common.appLabel
import app.saljjak.ui.common.mediaStatusText
import kotlinx.coroutines.delay

fun copyToClipboard(context: Context, text: String) {
    val cm = context.getSystemService(ClipboardManager::class.java) ?: return
    val clip = ClipData.newPlainText("메시지", text)
    // 키보드 클립보드 미리보기 등에 내용이 노출되지 않도록 민감 데이터로 표시
    clip.description.extras = PersistableBundle().apply { putBoolean("android.content.extra.IS_SENSITIVE", true) }
    cm.setPrimaryClip(clip)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatScreen(
    roomId: Long,
    focusMessageId: Long,
    onBack: () -> Unit,
    onOpenGallery: (Long) -> Unit,
    onOpenImage: (Long) -> Unit,
) {
    val core = LocalCore.current
    val ctx = LocalContext.current
    val vm: ChatViewModel = viewModel(key = "chat$roomId") { ChatViewModel(core, roomId, focusMessageId) }
    val room by vm.room.collectAsState()
    val messages by vm.messages.collectAsState()
    val query by vm.query.collectAsState()
    val unreadOnly by vm.unreadOnly.collectAsState()
    val selection by vm.selection.collectAsState()
    val firstUnread by vm.firstUnreadAtOpen.collectAsState()
    val focusId by vm.focusId.collectAsState()
    var searching by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var aliasDialog by remember { mutableStateOf(false) }
    var deleteAllDialog by remember { mutableStateOf(false) }
    var deleteSelectedDialog by remember { mutableStateOf(false) }
    var openOriginalDialog by remember { mutableStateOf(false) }
    var memoTarget by remember { mutableStateOf<ChatMessage?>(null) }
    val listState = rememberLazyListState()

    val items = remember(messages, firstUnread) {
        ChatViewModel.buildItems(messages.orEmpty(), firstUnread, TimeFormat::localDate)
    }

    // 화면을 보고 있는 동안 새로 들어온 메시지는 확인한 것으로 처리(앱이 잠겨 있는 동안은 제외)
    val lockedState by ctx.container.lockManager.locked.collectAsState()
    val lockOn by ctx.container.settingsState.collectAsState()
    val hiddenByLock = lockOn.lockEnabled && lockedState
    LifecycleResumeEffect(messages?.firstOrNull()?.message?.id, hiddenByLock) {
        if (!hiddenByLock) vm.markRead()
        onPauseOrDispose { }
    }

    // 검색 결과에서 들어온 경우 해당 메시지로 스크롤
    LaunchedEffect(items, focusId) {
        if (focusId > 0) {
            val idx = items.indexOfFirst { it is ChatItem.Msg && it.m.message.id == focusId }
            if (idx >= 0) {
                listState.scrollToItem(idx)
                delay(2500)
                vm.focusId.value = 0
            }
        }
    }

    // 맨 아래를 보고 있을 때 새 메시지가 오면 따라 내려간다(그러지 않으면 새 메시지가 화면 아래에 숨는다).
    val newestId = messages?.firstOrNull()?.message?.id
    LaunchedEffect(newestId) {
        if (newestId != null && focusId == 0L && listState.firstVisibleItemIndex in 1..2) listState.animateScrollToItem(0)
    }

    val nearEnd by remember {
        derivedStateOf {
            val last = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            last >= listState.layoutInfo.totalItemsCount - 5
        }
    }
    LaunchedEffect(nearEnd, messages?.size) { if (nearEnd) vm.loadMore() }

    Scaffold(
        topBar = {
            if (selection.isNotEmpty()) {
                TopAppBar(
                    navigationIcon = { IconButton(onClick = { vm.selection.value = emptySet() }) { Icon(Icons.Outlined.Close, "선택 취소") } },
                    title = { Text("${selection.size}개 선택") },
                    actions = {
                        IconButton(onClick = {
                            val text = messages.orEmpty().filter { it.message.id in selection }.reversed()
                                .joinToString("\n") { "[${TimeFormat.dateTime(it.message.timestamp)}] ${it.message.sender}: ${it.message.text}" }
                            copyToClipboard(ctx, text)
                            vm.selection.value = emptySet()
                        }) { Icon(Icons.Outlined.ContentCopy, "복사") }
                        IconButton(onClick = { deleteSelectedDialog = true }) { Icon(Icons.Outlined.Delete, "삭제") }
                    },
                )
            } else {
                TopAppBar(
                    navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "뒤로") } },
                    title = {
                        Column {
                            Text(room?.displayName ?: "", maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
                            room?.let {
                                Text(
                                    appLabel(it.packageName) + if (it.isGroup) " · 단체 대화" else "",
                                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    },
                    actions = {
                        IconButton(onClick = { searching = !searching; if (!searching) vm.query.value = "" }) { Icon(Icons.Outlined.Search, "대화방 내 검색") }
                        IconButton(onClick = { onOpenGallery(roomId) }) { Icon(Icons.Outlined.PhotoLibrary, "사진 모아보기") }
                        IconButton(onClick = { openOriginalDialog = true }) { Icon(Icons.AutoMirrored.Outlined.OpenInNew, "원본 앱에서 열기") }
                        Box {
                            IconButton(onClick = { menu = true }) { Icon(Icons.Outlined.MoreVert, "더 보기") }
                            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                                DropdownMenuItem(text = { Text(if (unreadOnly) "전체 메시지 보기" else "확인 안 한 메시지만") }, onClick = { vm.unreadOnly.value = !unreadOnly; menu = false })
                                room?.let { r ->
                                    DropdownMenuItem(text = { Text(if (r.pinned) "고정 해제" else "상단 고정") }, onClick = { vm.setPinned(!r.pinned); menu = false })
                                    DropdownMenuItem(text = { Text(if (r.favorite) "즐겨찾기 해제" else "즐겨찾기") }, onClick = { vm.setFavorite(!r.favorite); menu = false })
                                    DropdownMenuItem(text = { Text(if (r.archived) "보관 해제" else "보관") }, onClick = { vm.setArchived(!r.archived); menu = false })
                                }
                                DropdownMenuItem(text = { Text("별칭 지정") }, onClick = { aliasDialog = true; menu = false })
                                DropdownMenuItem(text = { Text("대화 기록 전체 삭제", color = MaterialTheme.colorScheme.error) }, onClick = { deleteAllDialog = true; menu = false })
                            }
                        }
                    },
                )
            }
        },
        contentWindowInsets = androidx.compose.foundation.layout.WindowInsets(0),
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).imePadding()) {
            if (searching) {
                OutlinedTextField(
                    value = query, onValueChange = { vm.query.value = it },
                    placeholder = { Text("이 대화방에서 검색") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                    trailingIcon = { if (query.isNotEmpty()) IconButton(onClick = { vm.query.value = "" }) { Icon(Icons.Outlined.Close, "지우기") } },
                )
            }
            if (messages != null && items.isEmpty()) {
                EmptyState(if (query.isNotBlank() || unreadOnly) "조건에 맞는 메시지가 없습니다" else "메시지가 없습니다")
            }
            LazyColumn(
                state = listState,
                reverseLayout = true,
                modifier = Modifier.fillMaxSize(),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = 8.dp),
            ) {
                items(items, key = { it.key }, contentType = { it::class }) { item ->
                    when (item) {
                        is ChatItem.DateSep -> DateSeparator(item.ts)
                        ChatItem.NewMarker -> NewMarker()
                        is ChatItem.Msg -> MessageBubble(
                            m = item.m,
                            showSender = !item.m.message.isMine && (room?.let { r -> r.isGroup || item.m.message.sender != r.title } ?: true),
                            query = query,
                            selected = item.m.message.id in selection,
                            selectionMode = selection.isNotEmpty(),
                            focused = item.m.message.id == focusId,
                            onToggleSelect = { vm.toggleSelect(item.m.message.id) },
                            onOpenImage = onOpenImage,
                            onBookmark = { vm.toggleBookmark(item.m) },
                            onMemo = { memoTarget = item.m },
                            onDelete = { vm.delete(listOf(item.m.message.id)) },
                            onExcludeSender = { room?.let { r -> vm.excludeSender(r.packageName, item.m.message.sender) } },
                        )
                    }
                }
            }
        }
    }

    if (aliasDialog) {
        TextInputDialog("별칭 지정", room?.alias.orEmpty(), "비우면 원래 이름", onConfirm = { vm.setAlias(it) }, onDismiss = { aliasDialog = false })
    }
    if (deleteAllDialog) {
        ConfirmDialog("대화 기록 전체 삭제", "이 대화방의 저장된 메시지와 이미지를 모두 삭제합니다.", "삭제", true,
            onConfirm = { vm.deleteRoom(onBack) }, onDismiss = { deleteAllDialog = false })
    }
    if (deleteSelectedDialog) {
        ConfirmDialog("선택한 메시지 삭제", "${selection.size}개 메시지를 삭제합니다.", "삭제", true,
            onConfirm = { vm.delete(selection) }, onDismiss = { deleteSelectedDialog = false })
    }
    memoTarget?.let { t ->
        TextInputDialog("메모", t.message.memo.orEmpty(), "이 메시지에 대한 개인 메모", singleLine = false,
            onConfirm = { vm.setMemo(t.message.id, it) }, onDismiss = { memoTarget = null })
    }
    if (openOriginalDialog) {
        val r = room
        AlertDialog(
            onDismissRequest = { openOriginalDialog = false },
            title = { Text("원본 앱에서 열기") },
            text = {
                Text(
                    "원본 메신저에서 대화방을 열면 메신저가 메시지를 읽음으로 처리할 수 있습니다." +
                        if (r != null && !ctx.container.pipeline.hasDirectLink(r.packageName, r.roomKey)) "\n\n이 대화방으로 바로 가는 정보가 없어 앱 첫 화면이 열립니다." else ""
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    openOriginalDialog = false
                    if (r != null && !ctx.container.pipeline.openOriginal(ctx, r.packageName, r.roomKey)) {
                        Toast.makeText(ctx, "원본 앱을 열 수 없습니다", Toast.LENGTH_SHORT).show()
                    }
                }) { Text("열기") }
            },
            dismissButton = { TextButton(onClick = { openOriginalDialog = false }) { Text("취소") } },
        )
    }
}

@Composable
private fun DateSeparator(ts: Long) {
    Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), horizontalArrangement = Arrangement.Center) {
        Text(
            TimeFormat.dayHeader(ts),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier
                .clip(RoundedCornerShape(50))
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .padding(horizontal = 12.dp, vertical = 4.dp),
        )
    }
}

@Composable
private fun NewMarker() {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        HorizontalDivider(Modifier.weight(1f), color = MaterialTheme.colorScheme.primary)
        Text("  여기부터 새 메시지  ", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
        HorizontalDivider(Modifier.weight(1f), color = MaterialTheme.colorScheme.primary)
    }
}

@Composable
private fun MessageMeta(msg: MessageEntity, align: Alignment.Horizontal) {
    val cs = MaterialTheme.colorScheme
    Column(horizontalAlignment = align) {
        if (msg.bookmarked) Icon(Icons.Filled.Bookmark, "북마크됨", Modifier.size(14.dp), tint = cs.tertiary)
        Text(TimeFormat.time(msg.timestamp), style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant, maxLines = 1, softWrap = false)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MessageBubble(
    m: ChatMessage,
    showSender: Boolean,
    query: String,
    selected: Boolean,
    selectionMode: Boolean,
    focused: Boolean,
    onToggleSelect: () -> Unit,
    onOpenImage: (Long) -> Unit,
    onBookmark: () -> Unit,
    onMemo: () -> Unit,
    onDelete: () -> Unit,
    onExcludeSender: () -> Unit,
) {
    val ctx = LocalContext.current
    val msg = m.message
    var menu by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var confirmExclude by remember { mutableStateOf(false) }
    val maxBubble = (LocalConfiguration.current.screenWidthDp * 0.78f).dp
    val thumbPx = with(LocalDensity.current) { 240.dp.roundToPx() }
    val cs = MaterialTheme.colorScheme

    Row(
        Modifier
            .fillMaxWidth()
            .background(if (focused) cs.tertiaryContainer.copy(alpha = 0.5f) else if (selected) cs.primaryContainer.copy(alpha = 0.4f) else androidx.compose.ui.graphics.Color.Transparent)
            .combinedClickable(
                onClick = { if (selectionMode) onToggleSelect() },
                onLongClick = { if (selectionMode) onToggleSelect() else menu = true },
            )
            .padding(horizontal = 12.dp, vertical = 3.dp),
        verticalAlignment = Alignment.Top,
    ) {
        if (selectionMode) {
            Icon(
                if (selected) Icons.Filled.CheckCircle else Icons.Outlined.RadioButtonUnchecked, null,
                tint = if (selected) cs.primary else cs.outline,
                modifier = Modifier.padding(top = 6.dp, end = 8.dp).size(20.dp),
            )
        }
        val mine = msg.isMine
        Column(Modifier.weight(1f), horizontalAlignment = if (mine) Alignment.End else Alignment.Start) {
            if (showSender) {
                Text(msg.sender, style = MaterialTheme.typography.labelMedium, color = cs.onSurfaceVariant, modifier = Modifier.padding(start = 4.dp, bottom = 2.dp))
            }
            Row(verticalAlignment = Alignment.Bottom) {
                if (mine) {
                    MessageMeta(msg, Alignment.End)
                    Spacer(Modifier.width(6.dp))
                }
                // weight: 긴 메시지가 시각 표시를 화면 밖으로 밀어내지 않게 한다.
                Box(Modifier.weight(1f, fill = false)) {
                    Column(
                        Modifier
                            .widthIn(max = maxBubble)
                            .clip(RoundedCornerShape(topStart = if (mine) 16.dp else 4.dp, topEnd = if (mine) 4.dp else 16.dp, bottomEnd = 16.dp, bottomStart = 16.dp))
                            .background(if (mine) cs.primaryContainer else cs.surfaceContainerHigh)
                            .padding(if (msg.hasMedia) 4.dp else 10.dp),
                    ) {
                        if (msg.hasMedia) {
                            val mediaId = m.mediaId
                            when {
                                mediaId != null && m.mediaStatus == MediaStatus.SAVED -> {
                                    val (w, h) = chatImageSize(m.mediaWidth ?: 1, m.mediaHeight ?: 1)
                                    EncryptedImage(
                                        mediaId, thumbPx,
                                        Modifier
                                            .width(w.dp)
                                            .height(h.dp)
                                            .clip(RoundedCornerShape(12.dp))
                                            .clickable(enabled = !selectionMode) { onOpenImage(mediaId) },
                                        contentScale = ContentScale.Fit,
                                    )
                                }
                                m.mediaStatus != null -> MediaPlaceholder(
                                    mediaStatusText(m.mediaStatus),
                                    modifier = Modifier.width(220.dp).heightIn(min = 90.dp).clip(RoundedCornerShape(12.dp)),
                                )
                                else -> MediaPlaceholder("이미지 처리 중", modifier = Modifier.width(220.dp).height(90.dp).clip(RoundedCornerShape(12.dp)))
                            }
                            if (msg.text != "사진") {
                                HighlightedText(msg.text, query, Modifier.padding(6.dp), style = MaterialTheme.typography.bodyLarge)
                            }
                        } else {
                            HighlightedText(msg.text, query, style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(text = { Text("복사") }, leadingIcon = { Icon(Icons.Outlined.ContentCopy, null) }, onClick = {
                            copyToClipboard(ctx, msg.text); menu = false
                        })
                        DropdownMenuItem(text = { Text(if (msg.bookmarked) "북마크 해제" else "북마크") }, leadingIcon = { Icon(Icons.Filled.Bookmark, null) }, onClick = { onBookmark(); menu = false })
                        DropdownMenuItem(text = { Text(if (msg.memo == null) "메모 추가" else "메모 수정") }, leadingIcon = { Icon(Icons.Outlined.EditNote, null) }, onClick = { onMemo(); menu = false })
                        DropdownMenuItem(text = { Text("여러 개 선택") }, leadingIcon = { Icon(Icons.Filled.CheckCircle, null) }, onClick = { onToggleSelect(); menu = false })
                        if (!mine) DropdownMenuItem(text = { Text("이 발신자 기록 제외") }, onClick = { confirmExclude = true; menu = false })
                        DropdownMenuItem(text = { Text("삭제", color = cs.error) }, leadingIcon = { Icon(Icons.Outlined.Delete, null, tint = cs.error) }, onClick = { confirmDelete = true; menu = false })
                    }
                }
                if (!mine) {
                    Spacer(Modifier.width(6.dp))
                    MessageMeta(msg, Alignment.Start)
                }
            }
            if (!msg.memo.isNullOrBlank()) {
                Row(
                    Modifier
                        .padding(top = 3.dp)
                        .widthIn(max = maxBubble)
                        .clip(RoundedCornerShape(8.dp))
                        .border(1.dp, cs.tertiary.copy(alpha = 0.5f), RoundedCornerShape(8.dp))
                        .clickable { onMemo() }
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Outlined.EditNote, null, Modifier.size(14.dp), tint = cs.tertiary)
                    Spacer(Modifier.width(4.dp))
                    Text(msg.memo, style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                }
            }
        }
    }
    if (confirmDelete) {
        ConfirmDialog("메시지 삭제", "이 메시지를 삭제합니다.", "삭제", true, onConfirm = onDelete, onDismiss = { confirmDelete = false })
    }
    if (confirmExclude) {
        ConfirmDialog(
            "발신자 기록 제외", "앞으로 '${msg.sender}'이(가) 보낸 메시지를 이 앱에서 기록하지 않습니다. (이미 저장된 메시지는 유지)", "제외",
            onConfirm = onExcludeSender, onDismiss = { confirmExclude = false },
        )
    }
}
