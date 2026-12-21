package app.saljjak.data.repo

import androidx.room.withTransaction
import app.saljjak.data.db.AppDatabase
import app.saljjak.data.db.MediaStatus
import app.saljjak.data.settings.SettingsRepository
import java.util.concurrent.TimeUnit

/**
 * 자동 삭제. 주기 작업(WorkManager/알람)을 쓰지 않고, 새 메시지를 저장하거나 앱을 열 때
 * 마지막 정리 후 24시간이 지났으면 한 번 실행한다(추가 기상·배터리 소모 없음).
 * 북마크한 메시지와 그 이미지는 삭제하지 않는다.
 */
class RetentionManager(
    private val db: AppDatabase,
    private val settings: SettingsRepository,
    private val messages: MessageRepository,
    private val media: MediaRepository,
) {
    data class Result(val messagesDeleted: Int, val imagesDeleted: Int)

    suspend fun runIfDue(now: Long = System.currentTimeMillis()) {
        val s = settings.current()
        if (now - s.lastCleanupAt < TimeUnit.HOURS.toMillis(24)) return
        run(now)
    }

    suspend fun run(now: Long = System.currentTimeMillis()): Result {
        val s = settings.current()
        var msgCount = 0
        var imgCount = 0
        if (s.messageRetentionDays > 0) {
            val cutoff = now - TimeUnit.DAYS.toMillis(s.messageRetentionDays.toLong())
            val ids = db.messages().idsOlderThan(cutoff)
            messages.deleteMessages(ids)
            msgCount = ids.size
            db.rooms().deleteEmptyRooms()
        }
        if (s.imageRetentionDays > 0) {
            val cutoff = now - TimeUnit.DAYS.toMillis(s.imageRetentionDays.toLong())
            val expired = db.media().expiredCandidates(cutoff)
            if (expired.isNotEmpty()) {
                db.withTransaction { db.media().markRemoved(expired.map { it.id }, MediaStatus.EXPIRED) }
                media.deleteFiles(expired.mapNotNull { it.fileName })
                imgCount = expired.size
            }
        }
        media.removeOrphans()
        settings.setLastCleanupAt(now)
        return Result(msgCount, imgCount)
    }
}
