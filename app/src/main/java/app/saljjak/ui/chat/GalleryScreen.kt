package app.saljjak.ui.chat

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.room.withTransaction
import app.saljjak.Core
import app.saljjak.data.db.MediaEntity
import app.saljjak.data.db.MediaStatus
import app.saljjak.ui.common.ConfirmDialog
import app.saljjak.ui.common.EmptyState
import app.saljjak.ui.common.EncryptedImage
import app.saljjak.ui.common.LocalCore
import app.saljjak.ui.common.TimeFormat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

suspend fun deleteMedia(core: Core, ids: Collection<Long>) = withContext(Dispatchers.IO) {
    val list = core.db.media().getByIds(ids.toList())
    core.db.withTransaction { core.db.media().markRemoved(list.map { it.id }, MediaStatus.DELETED) }
    core.media.deleteFiles(list.mapNotNull { it.fileName })
}

/** roomId = 0 이면 전체 사진 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun GalleryScreen(roomId: Long, onBack: () -> Unit, onOpenImage: (Long) -> Unit) {
    val core = LocalCore.current
    val room by remember(roomId) { core.db.rooms().observe(roomId) }.collectAsState(initial = null)
    val media by remember(roomId) {
        if (roomId > 0) core.db.media().observeRoom(roomId) else core.db.media().observeAll().map { l -> l.map { it.media } }
    }.collectAsState(initial = null)
    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "뒤로") } },
                title = { Text(if (roomId > 0) "사진 · ${room?.displayName ?: ""}" else "전체 사진") },
            )
        },
        contentWindowInsets = androidx.compose.foundation.layout.WindowInsets(0),
    ) { padding ->
        Box(Modifier.padding(padding)) {
            MediaGrid(media, onOpenImage)
        }
    }
}

/** 날짜별로 묶은 사진 격자(선택·삭제 지원) */
@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)
@Composable
fun MediaGrid(media: List<MediaEntity>?, onOpenImage: (Long) -> Unit) {
    val core = LocalCore.current
    val scope = rememberCoroutineScope()
    var selected by remember { mutableStateOf(setOf<Long>()) }
    var confirm by remember { mutableStateOf(false) }
    val thumbPx = with(LocalDensity.current) { 130.dp.roundToPx() }

    Column {
        if (selected.isNotEmpty()) {
            TopAppBar(
                navigationIcon = { IconButton(onClick = { selected = emptySet() }) { Icon(Icons.Outlined.Close, "선택 취소") } },
                title = { Text("${selected.size}장 선택") },
                actions = { IconButton(onClick = { confirm = true }) { Icon(Icons.Outlined.Delete, "삭제") } },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
            )
        }
        if (media != null && media.isEmpty()) {
            EmptyState("저장된 사진이 없습니다", "메신저가 알림에 이미지를 포함한 경우에만 저장할 수 있습니다.")
        }
        val groups = remember(media) { media.orEmpty().groupBy { TimeFormat.localDate(it.createdAt) } }
        LazyVerticalGrid(columns = GridCells.Adaptive(110.dp), modifier = Modifier.fillMaxSize()) {
            groups.forEach { (date, list) ->
                item(key = "h$date", span = { GridItemSpan(maxLineSpan) }) {
                    Text(
                        TimeFormat.dayHeader(list.first().createdAt) + " 저장",
                        style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    )
                }
                items(list, key = { it.id }) { md ->
                    val isSel = md.id in selected
                    Box(
                        Modifier
                            .padding(1.dp)
                            .aspectRatio(1f)
                            .combinedClickable(
                                onClick = {
                                    if (selected.isNotEmpty()) selected = if (isSel) selected - md.id else selected + md.id
                                    else onOpenImage(md.id)
                                },
                                onLongClick = { selected = if (isSel) selected - md.id else selected + md.id },
                            )
                    ) {
                        // 잘라내지 않고 사진 전체가 보이도록 맞춘다.
                        EncryptedImage(
                            md.id, thumbPx,
                            Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceVariant),
                            contentScale = ContentScale.Fit, showStatusText = false,
                        )
                        if (isSel) {
                            Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)))
                            Icon(
                                Icons.Filled.CheckCircle, null, tint = Color.White,
                                modifier = Modifier.align(Alignment.TopEnd).padding(4.dp).size(22.dp),
                            )
                        }
                    }
                }
            }
        }
    }
    if (confirm) {
        ConfirmDialog(
            "사진 삭제", "선택한 사진 ${selected.size}장을 삭제합니다. 메시지 기록은 남고 '삭제한 이미지'로 표시됩니다.", "삭제", true,
            onConfirm = {
                val ids = selected
                selected = emptySet()
                scope.launch { deleteMedia(core, ids) }
            },
            onDismiss = { confirm = false },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ImageViewerScreen(mediaId: Long, onBack: () -> Unit) {
    val core = LocalCore.current
    val scope = rememberCoroutineScope()
    val md by produceState<MediaEntity?>(null, mediaId) { value = withContext(Dispatchers.IO) { core.db.media().get(mediaId) } }
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    var confirm by remember { mutableStateOf(false) }
    var chrome by remember { mutableStateOf(true) }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        EncryptedImage(
            mediaId, 2560,
            Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .padding(top = if (chrome) 64.dp else 0.dp) // 상단 바가 사진을 가리지 않도록
                .pointerInput(Unit) {
                    detectTransformGestures { _, pan, zoom, _ ->
                        scale = (scale * zoom).coerceIn(1f, 6f)
                        offset = if (scale == 1f) Offset.Zero else offset + pan
                    }
                }
                .pointerInput(Unit) {
                    detectTapGestures(
                        onTap = { chrome = !chrome },
                        onDoubleTap = { if (scale > 1f) { scale = 1f; offset = Offset.Zero } else scale = 2.5f },
                    )
                }
                .graphicsLayer(scaleX = scale, scaleY = scale, translationX = offset.x, translationY = offset.y),
            contentScale = ContentScale.Fit,
        )
        if (chrome) {
            TopAppBar(
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "뒤로", tint = Color.White) } },
                title = {
                    md?.let {
                        Column {
                            Text(TimeFormat.dateTime(it.createdAt) + " 저장", color = Color.White, style = MaterialTheme.typography.titleSmall)
                            Text("${it.width}×${it.height} · ${TimeFormat.bytes(it.sizeBytes)}", color = Color.White.copy(alpha = 0.7f), style = MaterialTheme.typography.labelSmall)
                        }
                    }
                },
                actions = {
                    if (md?.status == MediaStatus.SAVED) IconButton(onClick = { confirm = true }) { Icon(Icons.Outlined.Delete, "삭제", tint = Color.White) }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Black.copy(alpha = 0.5f)),
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
    if (confirm) {
        ConfirmDialog("사진 삭제", "이 사진을 삭제합니다.", "삭제", true,
            onConfirm = { scope.launch { deleteMedia(core, listOf(mediaId)); onBack() } },
            onDismiss = { confirm = false })
    }
}
