package app.saljjak.data.repo

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.AtomicFile
import app.saljjak.data.db.AppDatabase
import app.saljjak.data.db.MediaEntity
import app.saljjak.data.db.MediaStatus
import app.saljjak.security.MediaCipher
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID

/**
 * 이미지 저장소. 모든 이미지는 AES-256-GCM으로 암호화하여 noBackupFilesDir/media에 저장한다.
 * (갤러리·다른 앱에서 보이지 않으며 클라우드 백업 대상에서도 제외된다.)
 */
class MediaRepository(
    private val context: Context,
    private val db: AppDatabase,
    private val cipher: MediaCipher,
) {
    val dir: File = File(context.noBackupFilesDir, "media").apply { mkdirs() }

    /** 메신저가 알림에 넣은 content:// 이미지 읽기. 운영체제가 권한을 주지 않으면 null. */
    fun readUri(uri: String): ByteArray? = try {
        context.contentResolver.openInputStream(Uri.parse(uri))?.use { input ->
            val out = ByteArrayOutputStream()
            val buf = ByteArray(16 * 1024)
            var total = 0
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                total += n
                if (total > MAX_BYTES) return null
                out.write(buf, 0, n)
            }
            out.toByteArray()
        }
    } catch (e: SecurityException) {
        null
    } catch (e: Exception) {
        null
    }

    fun encodeBitmap(bitmap: Bitmap): Pair<ByteArray, String> {
        val scaled = scaleDown(bitmap, MAX_DIMENSION)
        val out = ByteArrayOutputStream()
        val mime = if (scaled.hasAlpha()) {
            scaled.compress(Bitmap.CompressFormat.PNG, 100, out); "image/png"
        } else {
            scaled.compress(Bitmap.CompressFormat.JPEG, 92, out); "image/jpeg"
        }
        return out.toByteArray() to mime
    }

    suspend fun save(messageId: Long, roomId: Long, bytes: ByteArray, mimeType: String, createdAt: Long): MediaEntity? {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
        if (opts.outWidth <= 0 || opts.outHeight <= 0) {
            recordStatus(messageId, roomId, MediaStatus.UNAVAILABLE, mimeType, createdAt)
            return null
        }
        val name = UUID.randomUUID().toString() + ".bin"
        writeEncrypted(name, bytes)
        val entity = MediaEntity(
            messageId = messageId, roomId = roomId, fileName = name, mimeType = mimeType,
            sizeBytes = bytes.size.toLong(), width = opts.outWidth, height = opts.outHeight,
            createdAt = createdAt, status = MediaStatus.SAVED,
        )
        return try {
            entity.copy(id = db.media().insert(entity))
        } catch (e: Exception) {
            deleteFiles(listOf(name))
            null
        }
    }

    suspend fun recordStatus(messageId: Long, roomId: Long, status: Int, mimeType: String, createdAt: Long) {
        runCatching {
            db.media().insert(
                MediaEntity(
                    messageId = messageId, roomId = roomId, fileName = null, mimeType = mimeType,
                    sizeBytes = 0, width = 0, height = 0, createdAt = createdAt, status = status,
                )
            )
        }
    }

    fun writeEncrypted(name: String, plain: ByteArray) {
        val af = AtomicFile(File(dir, name))
        val out = af.startWrite()
        try {
            out.write(cipher.encrypt(plain, name))
            af.finishWrite(out)
        } catch (e: Exception) {
            af.failWrite(out)
            throw e
        }
    }

    /** 복호화된 이미지 바이트. 파일이 없거나 손상되었으면 null. */
    fun load(fileName: String): ByteArray? = try {
        val f = File(dir, fileName)
        if (!f.exists()) null else cipher.decrypt(AtomicFile(f).readFully(), fileName)
    } catch (e: Exception) {
        null
    }

    fun deleteFiles(names: Collection<String>) {
        names.forEach { runCatching { AtomicFile(File(dir, it)).delete() } }
    }

    fun diskBytes(): Long = dir.listFiles()?.sumOf { it.length() } ?: 0L

    /** DB에 기록되지 않은 고아 파일 정리(비정상 종료 대비). */
    suspend fun removeOrphans() {
        val known = db.media().allSaved().mapNotNull { it.fileName }.toSet()
        dir.listFiles()?.forEach { f ->
            if (f.name.endsWith(".bin") && f.name !in known && System.currentTimeMillis() - f.lastModified() > 60_000) {
                f.delete()
            }
        }
    }

    private fun scaleDown(b: Bitmap, max: Int): Bitmap {
        val w = b.width
        val h = b.height
        if (w <= max && h <= max) return b
        val ratio = max.toFloat() / maxOf(w, h)
        return Bitmap.createScaledBitmap(b, (w * ratio).toInt().coerceAtLeast(1), (h * ratio).toInt().coerceAtLeast(1), true)
    }

    companion object {
        const val MAX_BYTES = 15 * 1024 * 1024
        const val MAX_DIMENSION = 2560
    }
}
