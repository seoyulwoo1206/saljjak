package app.saljjak.ui.search

import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DateRangePicker
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberDateRangePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import app.saljjak.Core
import app.saljjak.data.db.MessageWithRoom
import app.saljjak.ui.chat.likePattern
import app.saljjak.ui.common.AppIcon
import app.saljjak.ui.common.EmptyState
import app.saljjak.ui.common.HighlightedText
import app.saljjak.ui.common.LocalCore
import app.saljjak.ui.common.TimeFormat
import app.saljjak.ui.common.appLabel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

enum class SearchField(val label: String) { ALL("전체"), TEXT("내용"), SENDER("발신자") }

data class SearchFilter(
    val query: String = "",
    val field: SearchField = SearchField.ALL,
    val pkg: String? = null,
    val roomId: Long? = null,
    val roomName: String? = null,
    val from: LocalDate? = null,
    val to: LocalDate? = null,
    val mediaOnly: Boolean = false,
    val bookmarkOnly: Boolean = false,
) {
    val active: Boolean get() = query.isNotBlank() || pkg != null || roomId != null || from != null || mediaOnly || bookmarkOnly
}

@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
class SearchViewModel(private val core: Core) : ViewModel() {
    val filter = MutableStateFlow(SearchFilter())
    val rooms = core.db.rooms().observeAllRooms().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val results = filter.debounce(250).flatMapLatest { f ->
        if (!f.active) flowOf(null) else {
            val zone = ZoneId.systemDefault()
            val from = f.from?.atStartOfDay(zone)?.toInstant()?.toEpochMilli() ?: Long.MIN_VALUE
            val to = f.to?.plusDays(1)?.atStartOfDay(zone)?.toInstant()?.toEpochMilli()?.minus(1) ?: Long.MAX_VALUE
            core.db.messages().search(
                pattern = likePattern(f.query),
                inText = f.field != SearchField.SENDER,
                inSender = f.field != SearchField.TEXT,
                pkg = f.pkg, roomId = f.roomId, from = from, to = to,
                mediaOnly = f.mediaOnly, bookmarkOnly = f.bookmarkOnly, limit = 500,
            )
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SearchScreen(onOpenMessage: (Long, Long) -> Unit) {
    val core = LocalCore.current
    val vm: SearchViewModel = viewModel { SearchViewModel(core) }
    val f by vm.filter.collectAsState()
    val results by vm.results.collectAsState()
    val rooms by vm.rooms.collectAsState()
    var appMenu by remember { mutableStateOf(false) }
    var roomMenu by remember { mutableStateOf(false) }
    var dateDialog by remember { mutableStateOf(false) }
    fun update(block: (SearchFilter) -> SearchFilter) { vm.filter.value = block(vm.filter.value) }

    Scaffold(
        topBar = { TopAppBar(title = { Text("검색") }) },
        contentWindowInsets = androidx.compose.foundation.layout.WindowInsets(0),
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            OutlinedTextField(
                value = f.query, onValueChange = { q -> update { it.copy(query = q) } },
                placeholder = { Text("메시지·발신자 검색") },
                leadingIcon = { Icon(Icons.Outlined.Search, null) },
                trailingIcon = { if (f.query.isNotEmpty()) IconButton(onClick = { update { it.copy(query = "") } }) { Icon(Icons.Outlined.Close, "지우기") } },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
            )
            LazyRow(contentPadding = PaddingValues(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(SearchField.entries) { fld ->
                    FilterChip(selected = f.field == fld, onClick = { update { it.copy(field = fld) } }, label = { Text(fld.label) })
                }
            }
            LazyRow(contentPadding = PaddingValues(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                item {
                    Box {
                        FilterChip(
                            selected = f.pkg != null, onClick = { appMenu = true },
                            label = { Text(f.pkg?.let { appLabel(it) } ?: "앱") },
                        )
                        DropdownMenu(appMenu, { appMenu = false }) {
                            DropdownMenuItem(text = { Text("모든 앱") }, onClick = { update { it.copy(pkg = null) }; appMenu = false })
                            rooms.map { it.packageName }.distinct().forEach { pkg ->
                                DropdownMenuItem(
                                    text = { Text(appLabel(pkg)) }, leadingIcon = { AppIcon(pkg, 24.dp) },
                                    onClick = { update { it.copy(pkg = pkg, roomId = null, roomName = null) }; appMenu = false },
                                )
                            }
                        }
                    }
                }
                item {
                    Box {
                        FilterChip(
                            selected = f.roomId != null, onClick = { roomMenu = true },
                            label = { Text(f.roomName ?: "대화방", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        )
                        DropdownMenu(roomMenu, { roomMenu = false }) {
                            DropdownMenuItem(text = { Text("모든 대화방") }, onClick = { update { it.copy(roomId = null, roomName = null) }; roomMenu = false })
                            rooms.filter { f.pkg == null || it.packageName == f.pkg }.forEach { r ->
                                DropdownMenuItem(
                                    text = { Text(r.displayName, maxLines = 1) }, leadingIcon = { AppIcon(r.packageName, 24.dp) },
                                    onClick = { update { it.copy(roomId = r.id, roomName = r.displayName) }; roomMenu = false },
                                )
                            }
                        }
                    }
                }
                item {
                    FilterChip(
                        selected = f.from != null,
                        onClick = { if (f.from != null) update { it.copy(from = null, to = null) } else dateDialog = true },
                        label = {
                            Text(
                                f.from?.let { from -> "${from.monthValue}.${from.dayOfMonth} ~ ${f.to?.let { "${it.monthValue}.${it.dayOfMonth}" } ?: ""}" }
                                    ?: "기간"
                            )
                        },
                    )
                }
                item { FilterChip(selected = f.mediaOnly, onClick = { update { it.copy(mediaOnly = !it.mediaOnly) } }, label = { Text("사진") }, leadingIcon = { Icon(Icons.Outlined.Image, null, Modifier.size(16.dp)) }) }
                item { FilterChip(selected = f.bookmarkOnly, onClick = { update { it.copy(bookmarkOnly = !it.bookmarkOnly) } }, label = { Text("북마크") }, leadingIcon = { Icon(Icons.Filled.Bookmark, null, Modifier.size(16.dp)) }) }
            }
            HorizontalDivider(Modifier.padding(top = 6.dp))
            val list = results
            when {
                !f.active -> EmptyState("검색어를 입력하거나 필터를 선택하세요")
                list == null -> {}
                list.isEmpty() -> EmptyState("검색 결과가 없습니다")
                else -> {
                    Text(
                        if (list.size >= 500) "최근 500건 표시" else "${list.size}건",
                        style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                    )
                    LazyColumn(Modifier.fillMaxSize()) {
                        items(list, key = { it.message.id }) { r ->
                            ResultRow(r, if (f.field == SearchField.SENDER) "" else f.query, f.query.takeIf { f.field != SearchField.TEXT } ?: "") {
                                onOpenMessage(r.message.roomId, r.message.id)
                            }
                        }
                    }
                }
            }
        }
    }

    if (dateDialog) {
        val state = rememberDateRangePickerState()
        DatePickerDialog(
            onDismissRequest = { dateDialog = false },
            confirmButton = {
                TextButton(enabled = state.selectedStartDateMillis != null, onClick = {
                    val s = state.selectedStartDateMillis?.let { Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate() }
                    val e = state.selectedEndDateMillis?.let { Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate() } ?: s
                    update { it.copy(from = s, to = e) }
                    dateDialog = false
                }) { Text("적용") }
            },
            dismissButton = { TextButton(onClick = { dateDialog = false }) { Text("취소") } },
        ) {
            DateRangePicker(state = state, modifier = Modifier.weight(1f), title = { Text("기간 선택", Modifier.padding(16.dp)) })
        }
    }
}

@Composable
fun ResultRow(r: MessageWithRoom, textQuery: String, senderQuery: String, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.Top,
    ) {
        AppIcon(r.message.packageName, 36.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(r.roomName, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                if (r.message.bookmarked) Icon(Icons.Filled.Bookmark, "북마크", Modifier.size(14.dp), tint = MaterialTheme.colorScheme.tertiary)
                if (r.message.hasMedia) Icon(Icons.Outlined.Image, "사진", Modifier.size(14.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.width(4.dp))
                Text(TimeFormat.short(r.message.timestamp), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            HighlightedText(r.message.sender, senderQuery, style = MaterialTheme.typography.labelMedium, maxLines = 1)
            HighlightedText(r.message.text, textQuery, style = MaterialTheme.typography.bodyMedium, maxLines = 3)
            if (!r.message.memo.isNullOrBlank()) {
                HighlightedText("메모: ${r.message.memo}", textQuery, style = MaterialTheme.typography.bodySmall, maxLines = 2)
            }
        }
    }
    HorizontalDivider(Modifier.padding(start = 64.dp), color = MaterialTheme.colorScheme.outlineVariant)
}
