package app.saljjak.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

data class ChatMessage(
    @androidx.room.Embedded val message: MessageEntity,
    val mediaId: Long?,
    val mediaStatus: Int?,
    val mediaWidth: Int?,
    val mediaHeight: Int?,
)

@Dao
interface TrackedAppDao {
    @Query("SELECT * FROM tracked_apps ORDER BY label")
    fun observeAll(): Flow<List<TrackedAppEntity>>

    @Query("SELECT * FROM tracked_apps")
    suspend fun getAll(): List<TrackedAppEntity>

    @Upsert
    suspend fun upsert(app: TrackedAppEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnore(apps: List<TrackedAppEntity>)

    @Query("DELETE FROM tracked_apps WHERE packageName = :pkg")
    suspend fun delete(pkg: String)
}

@Dao
interface RoomDao {
    @Query(
        """
        SELECT r.*, (SELECT COUNT(*) FROM messages m WHERE m.roomId = r.id AND m.isRead = 0) AS unread
        FROM rooms r
        WHERE r.archived = :archived
        ORDER BY r.pinned DESC, r.lastMessageAt DESC
        """
    )
    fun observeRooms(archived: Boolean): Flow<List<RoomWithUnread>>

    @Query("SELECT * FROM rooms ORDER BY lastMessageAt DESC")
    fun observeAllRooms(): Flow<List<RoomEntity>>

    @Query("SELECT * FROM rooms WHERE id = :id")
    fun observe(id: Long): Flow<RoomEntity?>

    @Query("SELECT * FROM rooms WHERE id = :id")
    suspend fun get(id: Long): RoomEntity?

    @Query("SELECT * FROM rooms WHERE packageName = :pkg AND roomKey = :key")
    suspend fun find(pkg: String, key: String): RoomEntity?

    @Query("SELECT * FROM rooms")
    suspend fun getAll(): List<RoomEntity>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnore(room: RoomEntity): Long

    @Update
    suspend fun update(room: RoomEntity)

    @Query("UPDATE rooms SET pinned = :v WHERE id = :id")
    suspend fun setPinned(id: Long, v: Boolean)

    @Query("UPDATE rooms SET favorite = :v WHERE id = :id")
    suspend fun setFavorite(id: Long, v: Boolean)

    @Query("UPDATE rooms SET archived = :v WHERE id = :id")
    suspend fun setArchived(id: Long, v: Boolean)

    @Query("UPDATE rooms SET alias = :alias WHERE id = :id")
    suspend fun setAlias(id: Long, alias: String?)

    @Query("DELETE FROM rooms WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("DELETE FROM rooms")
    suspend fun deleteAll()

    /** 메시지가 하나도 남지 않은 대화방 정리(고정·즐겨찾기·별칭 지정 대화방은 유지). */
    @Query(
        """
        DELETE FROM rooms WHERE pinned = 0 AND favorite = 0 AND alias IS NULL
        AND NOT EXISTS (SELECT 1 FROM messages m WHERE m.roomId = rooms.id)
        """
    )
    suspend fun deleteEmptyRooms(): Int

    /** 메시지 삭제 후 대화 목록의 최근 메시지 표시를 실제 남은 메시지로 맞춘다. */
    @Query(
        """
        UPDATE rooms SET
          lastMessageAt = COALESCE((SELECT MAX(m.timestamp) FROM messages m WHERE m.roomId = rooms.id), lastMessageAt),
          lastPreview = COALESCE((SELECT m.text FROM messages m WHERE m.roomId = rooms.id ORDER BY m.timestamp DESC, m.id DESC LIMIT 1), ''),
          lastSender = (SELECT m.sender FROM messages m WHERE m.roomId = rooms.id ORDER BY m.timestamp DESC, m.id DESC LIMIT 1)
        WHERE id = :roomId
        """
    )
    suspend fun refreshLast(roomId: Long)

    @Query(
        """
        SELECT r.id AS roomId, r.title, r.alias, r.packageName,
          (SELECT COUNT(*) FROM messages m WHERE m.roomId = r.id) AS messageCount,
          (SELECT COALESCE(SUM(LENGTH(CAST(m.text AS BLOB)) + LENGTH(CAST(m.sender AS BLOB)) + LENGTH(CAST(COALESCE(m.memo, '') AS BLOB)) + 120), 0)
             FROM messages m WHERE m.roomId = r.id) AS textBytes,
          (SELECT COALESCE(SUM(md.sizeBytes), 0) FROM media md WHERE md.roomId = r.id AND md.status = 0) AS mediaBytes,
          (SELECT COUNT(*) FROM media md WHERE md.roomId = r.id AND md.status = 0) AS mediaCount
        FROM rooms r
        ORDER BY (textBytes + mediaBytes) DESC
        """
    )
    fun observeUsage(): Flow<List<RoomUsage>>
}

@Dao
interface MessageDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnore(message: MessageEntity): Long

    @Query(
        """
        SELECT m.*, md.id AS mediaId, md.status AS mediaStatus, md.width AS mediaWidth, md.height AS mediaHeight
        FROM messages m
        LEFT JOIN media md ON md.id = (SELECT x.id FROM media x WHERE x.messageId = m.id ORDER BY x.id DESC LIMIT 1)
        WHERE m.roomId = :roomId
          AND (:unreadOnly = 0 OR m.isRead = 0)
          AND (:pattern IS NULL OR m.text LIKE :pattern ESCAPE '\' OR m.sender LIKE :pattern ESCAPE '\' OR m.memo LIKE :pattern ESCAPE '\')
        ORDER BY m.timestamp DESC, m.id DESC
        LIMIT :limit
        """
    )
    fun observeRoom(roomId: Long, limit: Int, unreadOnly: Boolean, pattern: String?): Flow<List<ChatMessage>>

    @Query("SELECT COUNT(*) FROM messages WHERE roomId = :roomId")
    fun observeRoomCount(roomId: Long): Flow<Int>

    /** 특정 메시지보다 최신인 메시지 수(검색 결과에서 해당 위치로 이동할 때 사용). */
    @Query(
        """
        SELECT COUNT(*) FROM messages
        WHERE roomId = :roomId AND (timestamp > :ts OR (timestamp = :ts AND id > :id))
        """
    )
    suspend fun countNewerThan(roomId: Long, ts: Long, id: Long): Int

    @Query("SELECT * FROM messages WHERE id = :id")
    suspend fun get(id: Long): MessageEntity?

    @Query("SELECT id FROM messages WHERE dedupKey = :key")
    suspend fun idForDedupKey(key: String): Long?

    /** 이미지가 뒤늦게 붙은 알림 갱신에서, 먼저 저장된 같은 메시지를 찾는다. */
    @Query("SELECT * FROM messages WHERE dedupKey IN (:keys) ORDER BY hasMedia DESC LIMIT 1")
    suspend fun findByDedupKeys(keys: List<String>): MessageEntity?

    @Query("UPDATE messages SET hasMedia = 1, kind = :kind WHERE id = :id")
    suspend fun markHasMedia(id: Long, kind: Int)

    @Query("SELECT id FROM messages WHERE roomId = :roomId AND isRead = 0 ORDER BY timestamp ASC, id ASC")
    suspend fun unreadIds(roomId: Long): List<Long>

    @Query("UPDATE messages SET isRead = 1 WHERE roomId = :roomId AND isRead = 0")
    suspend fun markRoomRead(roomId: Long): Int

    @Query("UPDATE messages SET isRead = 1 WHERE isRead = 0")
    suspend fun markAllRead(): Int

    @Query("SELECT COUNT(*) FROM messages WHERE isRead = 0")
    fun observeTotalUnread(): Flow<Int>

    @Query("SELECT COUNT(*) FROM messages WHERE isRead = 0")
    suspend fun totalUnread(): Int

    @Query(
        """
        SELECT m.*, r.title AS roomTitle, r.alias AS roomAlias
        FROM messages m JOIN rooms r ON r.id = m.roomId
        WHERE m.isRead = 0
        ORDER BY m.timestamp DESC, m.id DESC LIMIT :limit
        """
    )
    suspend fun latestUnread(limit: Int): List<MessageWithRoom>

    @Query("UPDATE messages SET bookmarked = :v WHERE id = :id")
    suspend fun setBookmarked(id: Long, v: Boolean)

    @Query("UPDATE messages SET memo = :memo WHERE id = :id")
    suspend fun setMemo(id: Long, memo: String?)

    @Query("DELETE FROM messages WHERE id IN (:ids)")
    suspend fun deleteByIds(ids: List<Long>)

    @Query("SELECT DISTINCT roomId FROM messages WHERE id IN (:ids)")
    suspend fun roomIdsFor(ids: List<Long>): List<Long>

    @Query(
        """
        SELECT m.*, r.title AS roomTitle, r.alias AS roomAlias
        FROM messages m JOIN rooms r ON r.id = m.roomId
        WHERE (:pattern IS NULL
               OR (:inText = 1 AND (m.text LIKE :pattern ESCAPE '\' OR m.memo LIKE :pattern ESCAPE '\'))
               OR (:inSender = 1 AND m.sender LIKE :pattern ESCAPE '\'))
          AND (:pkg IS NULL OR m.packageName = :pkg)
          AND (:roomId IS NULL OR m.roomId = :roomId)
          AND m.timestamp >= :from AND m.timestamp <= :to
          AND (:mediaOnly = 0 OR m.hasMedia = 1)
          AND (:bookmarkOnly = 0 OR m.bookmarked = 1)
        ORDER BY m.timestamp DESC, m.id DESC
        LIMIT :limit
        """
    )
    fun search(
        pattern: String?,
        inText: Boolean,
        inSender: Boolean,
        pkg: String?,
        roomId: Long?,
        from: Long,
        to: Long,
        mediaOnly: Boolean,
        bookmarkOnly: Boolean,
        limit: Int,
    ): Flow<List<MessageWithRoom>>

    @Query(
        """
        SELECT m.*, r.title AS roomTitle, r.alias AS roomAlias
        FROM messages m JOIN rooms r ON r.id = m.roomId
        WHERE m.bookmarked = 1 ORDER BY m.timestamp DESC
        """
    )
    fun observeBookmarks(): Flow<List<MessageWithRoom>>

    /** 내보내기/백업용 페이지 조회(id 순). */
    @Query(
        """
        SELECT m.*, r.title AS roomTitle, r.alias AS roomAlias
        FROM messages m JOIN rooms r ON r.id = m.roomId
        WHERE m.id > :afterId
          AND (:roomId IS NULL OR m.roomId = :roomId)
          AND m.timestamp >= :from AND m.timestamp <= :to
        ORDER BY m.id ASC LIMIT :limit
        """
    )
    suspend fun page(afterId: Long, roomId: Long?, from: Long, to: Long, limit: Int): List<MessageWithRoom>

    /** 내보내기용: 대화방 안에서 시간순 키셋 페이지 조회 */
    @Query(
        """
        SELECT m.*, r.title AS roomTitle, r.alias AS roomAlias
        FROM messages m JOIN rooms r ON r.id = m.roomId
        WHERE m.roomId = :roomId AND m.timestamp >= :from AND m.timestamp <= :to
          AND (m.timestamp > :afterTs OR (m.timestamp = :afterTs AND m.id > :afterId))
        ORDER BY m.timestamp ASC, m.id ASC LIMIT :limit
        """
    )
    suspend fun pageRoomByTime(roomId: Long, from: Long, to: Long, afterTs: Long, afterId: Long, limit: Int): List<MessageWithRoom>

    @Query("SELECT COUNT(*) FROM messages")
    fun observeCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM messages")
    suspend fun count(): Int

    @Query("SELECT id FROM messages WHERE timestamp < :cutoff AND bookmarked = 0")
    suspend fun idsOlderThan(cutoff: Long): List<Long>

    @Query("SELECT COUNT(*) FROM messages WHERE receivedAt >= :since")
    suspend fun countReceivedSince(since: Long): Int
}

@Dao
interface MediaDao {
    @Insert
    suspend fun insert(media: MediaEntity): Long

    @Query("SELECT * FROM media WHERE id = :id")
    suspend fun get(id: Long): MediaEntity?

    @Query("SELECT status FROM media WHERE messageId = :messageId ORDER BY id DESC LIMIT 1")
    suspend fun latestStatus(messageId: Long): Int?

    @Query("SELECT * FROM media WHERE roomId = :roomId AND status = 0 ORDER BY createdAt DESC")
    fun observeRoom(roomId: Long): Flow<List<MediaEntity>>

    @Query(
        """
        SELECT md.*, r.title AS roomTitle, r.alias AS roomAlias
        FROM media md JOIN rooms r ON r.id = md.roomId
        WHERE md.status = 0 ORDER BY md.createdAt DESC
        """
    )
    fun observeAll(): Flow<List<MediaWithRoom>>

    @Query("SELECT fileName FROM media WHERE messageId IN (:messageIds) AND fileName IS NOT NULL")
    suspend fun fileNamesForMessages(messageIds: List<Long>): List<String>

    @Query("SELECT fileName FROM media WHERE roomId = :roomId AND fileName IS NOT NULL")
    suspend fun fileNamesForRoom(roomId: Long): List<String>

    @Query("SELECT * FROM media WHERE id IN (:ids)")
    suspend fun getByIds(ids: List<Long>): List<MediaEntity>

    @Query("UPDATE media SET status = :status, fileName = NULL, sizeBytes = 0 WHERE id IN (:ids)")
    suspend fun markRemoved(ids: List<Long>, status: Int)

    @Query(
        """
        SELECT md.* FROM media md JOIN messages m ON m.id = md.messageId
        WHERE md.status = 0 AND md.createdAt < :cutoff AND m.bookmarked = 0
        """
    )
    suspend fun expiredCandidates(cutoff: Long): List<MediaEntity>

    @Query("SELECT * FROM media WHERE status = 0")
    suspend fun allSaved(): List<MediaEntity>

    @Query("SELECT COALESCE(SUM(sizeBytes), 0) FROM media WHERE status = 0")
    fun observeTotalBytes(): Flow<Long>

    @Query("SELECT COUNT(*) FROM media WHERE status = 0")
    fun observeCount(): Flow<Int>

    @Query("SELECT * FROM media WHERE id > :afterId ORDER BY id ASC LIMIT :limit")
    suspend fun page(afterId: Long, limit: Int): List<MediaEntity>
}

@Dao
interface ExclusionDao {
    @Query("SELECT * FROM exclusions ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<ExclusionEntity>>

    @Query("SELECT * FROM exclusions")
    suspend fun getAll(): List<ExclusionEntity>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(e: ExclusionEntity): Long

    @Query("DELETE FROM exclusions WHERE id = :id")
    suspend fun delete(id: Long)
}

@Dao
interface KeywordRuleDao {
    @Query("SELECT * FROM keyword_rules ORDER BY createdAt ASC")
    fun observeAll(): Flow<List<KeywordRuleEntity>>

    @Query("SELECT * FROM keyword_rules")
    suspend fun getAll(): List<KeywordRuleEntity>

    @Query("SELECT * FROM keyword_rules WHERE id = :id")
    suspend fun get(id: Long): KeywordRuleEntity?

    @Upsert
    suspend fun upsert(rule: KeywordRuleEntity): Long

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnore(rule: KeywordRuleEntity): Long

    @Query("UPDATE keyword_rules SET enabled = :v WHERE id = :id")
    suspend fun setEnabled(id: Long, v: Boolean)

    @Query("DELETE FROM keyword_rules WHERE id = :id")
    suspend fun delete(id: Long)
}
