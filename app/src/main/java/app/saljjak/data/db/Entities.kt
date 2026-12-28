package app.saljjak.data.db

import androidx.room.ColumnInfo
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/** 기록 대상 앱. 이 표에 enabled=true로 등록된 앱의 알림만 저장한다. */
@Entity(tableName = "tracked_apps")
data class TrackedAppEntity(
    @PrimaryKey val packageName: String,
    val label: String,
    val enabled: Boolean,
    /** true면 MessagingStyle 또는 메시지 카테고리 알림만 기록한다(광고·시스템 알림 제외). */
    val messagesOnly: Boolean = false,
    val addedAt: Long,
)

@Entity(
    tableName = "rooms",
    indices = [
        Index(value = ["packageName", "roomKey"], unique = true),
        Index(value = ["lastMessageAt"]),
    ],
)
data class RoomEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val packageName: String,
    /** 앱 안에서 대화방을 구분하는 키(바로가기 ID 또는 대화방 이름 기반). */
    val roomKey: String,
    val title: String,
    val alias: String? = null,
    val isGroup: Boolean,
    val pinned: Boolean = false,
    val favorite: Boolean = false,
    val archived: Boolean = false,
    val lastMessageAt: Long,
    val lastPreview: String,
    val lastSender: String?,
    val createdAt: Long,
) {
    val displayName: String get() = alias?.takeIf { it.isNotBlank() } ?: title
}

object MessageKind {
    const val TEXT = 0
    const val IMAGE = 1
    const val EMOTICON = 2
}

@Entity(
    tableName = "messages",
    foreignKeys = [
        ForeignKey(
            entity = RoomEntity::class,
            parentColumns = ["id"],
            childColumns = ["roomId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["roomId", "timestamp"]),
        Index(value = ["roomId", "isRead"]),
        Index(value = ["dedupKey"], unique = true),
        Index(value = ["timestamp"]),
        Index(value = ["bookmarked"]),
    ],
)
data class MessageEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val roomId: Long,
    val packageName: String,
    val sender: String,
    val text: String,
    /** 메신저가 알림에 기록한 메시지 시각(없으면 알림 게시 시각). */
    val timestamp: Long,
    /** 이 앱이 알림을 받은 시각. */
    val receivedAt: Long,
    val kind: Int = MessageKind.TEXT,
    /** 이 앱 안에서 확인했는지 여부(원본 메신저의 읽음 상태와 무관). */
    val isRead: Boolean = false,
    val bookmarked: Boolean = false,
    val memo: String? = null,
    val dedupKey: String,
    val hasMedia: Boolean = false,
    /** 알림에 '나'로 표시된 메시지(알림창에서 보낸 답장 등) */
    @ColumnInfo(defaultValue = "0") val isMine: Boolean = false,
)

object MediaStatus {
    /** 암호화 파일로 저장됨 */
    const val SAVED = 0
    /** 알림에 이미지가 있다고 표시됐지만 운영체제/메신저가 접근을 허용하지 않음 */
    const val UNAVAILABLE = 1
    /** 수신 당시 이미지 저장이 꺼져 있었음 */
    const val DISABLED = 2
    /** 자동 삭제 기간이 지나 파일을 삭제함 */
    const val EXPIRED = 3
    /** 사용자가 삭제함 */
    const val DELETED = 4
}

@Entity(
    tableName = "media",
    foreignKeys = [
        ForeignKey(
            entity = MessageEntity::class,
            parentColumns = ["id"],
            childColumns = ["messageId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index(value = ["messageId"]), Index(value = ["roomId", "createdAt"])],
)
data class MediaEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val messageId: Long,
    val roomId: Long,
    val fileName: String?,
    val mimeType: String,
    val sizeBytes: Long,
    val width: Int,
    val height: Int,
    val createdAt: Long,
    val status: Int,
)

object ExclusionType {
    const val SENDER = 0
    const val ROOM = 1
}

@Entity(
    tableName = "exclusions",
    indices = [Index(value = ["type", "packageName", "value"], unique = true)],
)
data class ExclusionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val type: Int,
    val packageName: String,
    /** SENDER: 발신자 이름, ROOM: roomKey */
    val value: String,
    val label: String,
    val createdAt: Long,
)

@Entity(tableName = "keyword_rules")
data class KeywordRuleEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    /** 줄바꿈으로 구분한 키워드 목록. 비어 있으면 키워드 조건 없음(발신자/대화방 조건만). */
    val keywords: String,
    val matchAll: Boolean = false,
    /** 쉼표로 구분한 발신자 이름(부분 일치). */
    val senderFilter: String? = null,
    val roomId: Long? = null,
    val packageName: String? = null,
    val sound: Boolean = true,
    val vibrate: Boolean = true,
    val enabled: Boolean = true,
    val createdAt: Long,
)

// ── 조회 결과 ─────────────────────────────────────────

data class RoomWithUnread(
    @Embedded val room: RoomEntity,
    val unread: Int,
)

data class MessageWithRoom(
    @Embedded val message: MessageEntity,
    val roomTitle: String,
    val roomAlias: String?,
) {
    val roomName: String get() = roomAlias?.takeIf { it.isNotBlank() } ?: roomTitle
}

data class MediaWithRoom(
    @Embedded val media: MediaEntity,
    val roomTitle: String,
    val roomAlias: String?,
)

data class RoomUsage(
    val roomId: Long,
    val title: String,
    val alias: String?,
    val packageName: String,
    val messageCount: Int,
    val textBytes: Long,
    val mediaBytes: Long,
    @ColumnInfo(name = "mediaCount") val mediaCount: Int,
)

data class MessageMediaInfo(
    val messageId: Long,
    val mediaId: Long?,
    val fileName: String?,
    val status: Int?,
    val mimeType: String?,
)
