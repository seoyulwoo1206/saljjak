package app.saljjak.ui.chat

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.saljjak.Core
import app.saljjak.data.db.ChatMessage
import app.saljjak.data.db.ExclusionEntity
import app.saljjak.data.db.ExclusionType
import app.saljjak.data.db.RoomEntity
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate

sealed interface ChatItem {
    val key: String
    data class Msg(val m: ChatMessage) : ChatItem { override val key = "m${m.message.id}" }
    data class DateSep(val date: LocalDate, val ts: Long) : ChatItem { override val key = "d$date" }
    data object NewMarker : ChatItem { override val key = "new" }
}

fun likePattern(q: String): String? {
    val t = q.trim()
    if (t.isEmpty()) return null
    val escaped = t.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")
    return "%$escaped%"
}

/**
 * 말풍선 안 이미지 크기(dp). 원본 비율을 그대로 지켜 잘리는 부분이 없게 한다.
 * 극단적으로 길거나 납작한 이미지는 누를 수 있는 최소 크기만 보장한다(남는 부분은 여백).
 */
fun chatImageSize(width: Int, height: Int): Pair<Float, Float> {
    val ratio = width.coerceAtLeast(1).toFloat() / height.coerceAtLeast(1)
    val w = minOf(IMG_MAX_W, IMG_MAX_H * ratio)
    return w.coerceAtLeast(IMG_MIN) to (w / ratio).coerceAtLeast(IMG_MIN)
}

private const val IMG_MAX_W = 240f
private const val IMG_MAX_H = 360f
private const val IMG_MIN = 72f

@OptIn(ExperimentalCoroutinesApi::class)
class ChatViewModel(private val core: Core, val roomId: Long, focusMessageId: Long) : ViewModel() {
    val room: StateFlow<RoomEntity?> = core.db.rooms().observe(roomId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val limit = MutableStateFlow(PAGE)
    val query = MutableStateFlow("")
    val unreadOnly = MutableStateFlow(false)
    val selection = MutableStateFlow<Set<Long>>(emptySet())
    val focusId = MutableStateFlow(focusMessageId)
    private val snapshotReady = kotlinx.coroutines.CompletableDeferred<Unit>()

    /** 화면을 연 시점에 확인하지 않았던 첫 메시지(‘여기부터 새 메시지’ 표시 위치) */
    val firstUnreadAtOpen = MutableStateFlow<Long?>(null)

    val messages: StateFlow<List<ChatMessage>?> = combine(limit, query, unreadOnly) { l, q, u -> Triple(l, likePattern(q), u) }
        .flatMapLatest { (l, p, u) -> core.db.messages().observeRoom(roomId, l, u, p) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val total: StateFlow<Int> = core.db.messages().observeRoomCount(roomId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    init {
        viewModelScope.launch {
            firstUnreadAtOpen.value = core.db.messages().unreadIds(roomId).firstOrNull()
            snapshotReady.complete(Unit)
            if (focusMessageId > 0) {
                val m = core.db.messages().get(focusMessageId)
                if (m != null && m.roomId == roomId) {
                    val newer = core.db.messages().countNewerThan(roomId, m.timestamp, m.id)
                    limit.value = maxOf(PAGE, newer + 60)
                }
            }
        }
    }

    fun loadMore() {
        if ((messages.value?.size ?: 0) >= limit.value) limit.value += PAGE
    }

    /** '새 메시지' 표시 위치를 먼저 기록한 뒤 확인 처리한다. 화면이 실제로 보일 때만(잠금 해제 상태) 호출된다. */
    fun markRead() = viewModelScope.launch {
        snapshotReady.await()
        core.db.messages().markRoomRead(roomId)
    }

    fun toggleBookmark(m: ChatMessage) = viewModelScope.launch {
        core.db.messages().setBookmarked(m.message.id, !m.message.bookmarked)
    }

    fun setMemo(id: Long, memo: String) = viewModelScope.launch {
        core.db.messages().setMemo(id, memo.ifBlank { null })
    }

    fun delete(ids: Collection<Long>) = viewModelScope.launch {
        core.messages.deleteMessages(ids.toList())
        selection.value = emptySet()
    }

    fun deleteRoom(onDone: () -> Unit) = viewModelScope.launch {
        core.messages.deleteRoom(roomId)
        onDone()
    }

    fun setAlias(alias: String) = viewModelScope.launch { core.db.rooms().setAlias(roomId, alias.ifBlank { null }) }
    fun setPinned(v: Boolean) = viewModelScope.launch { core.db.rooms().setPinned(roomId, v) }
    fun setFavorite(v: Boolean) = viewModelScope.launch { core.db.rooms().setFavorite(roomId, v) }
    fun setArchived(v: Boolean) = viewModelScope.launch { core.db.rooms().setArchived(roomId, v) }

    fun excludeSender(pkg: String, sender: String) = viewModelScope.launch {
        core.db.exclusions().insert(
            ExclusionEntity(type = ExclusionType.SENDER, packageName = pkg, value = sender, label = sender, createdAt = System.currentTimeMillis())
        )
    }

    fun toggleSelect(id: Long) {
        val s = selection.value
        selection.value = if (id in s) s - id else s + id
    }

    companion object {
        const val PAGE = 300

        /** 최신순 메시지 목록 → 날짜 구분선·새 메시지 표시가 들어간 화면 목록(reverseLayout용) */
        fun buildItems(messages: List<ChatMessage>, firstUnreadId: Long?, dateOf: (Long) -> LocalDate): List<ChatItem> {
            val out = ArrayList<ChatItem>(messages.size + 16)
            for (i in messages.indices) {
                val m = messages[i]
                out += ChatItem.Msg(m)
                if (firstUnreadId != null && m.message.id == firstUnreadId && i != messages.lastIndex) out += ChatItem.NewMarker
                val day = dateOf(m.message.timestamp)
                val nextDay = messages.getOrNull(i + 1)?.let { dateOf(it.message.timestamp) }
                if (nextDay != day) out += ChatItem.DateSep(day, m.message.timestamp)
            }
            return out
        }
    }
}
