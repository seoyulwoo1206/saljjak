package app.saljjak.backup

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.security.GeneralSecurityException
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * 암호화 백업 파일 형식(순수 JVM 코드: 단위 테스트 대상).
 *
 * 헤더: "SLJKBK01"(8) | 버전(1) | PBKDF2 반복 횟수(4) | salt(16) | nonce 접두사(8)
 * 본문: 64KiB 단위 청크의 연속. 각 청크 = [마지막 여부(1)][암호문 길이(4)][AES-256-GCM 암호문+태그]
 *   - nonce = 접두사(8) + 청크 번호(4)
 *   - AAD = 헤더 전체 + 마지막 여부 → 청크 순서 변경·삭제·잘림·헤더 변조를 모두 검출한다.
 * 키: PBKDF2-HMAC-SHA256(백업 비밀번호, salt, 반복 횟수) → 256비트
 *
 * 기기 Keystore와 무관한 비밀번호 기반이므로 새 기기·초기화 후에도 비밀번호만 있으면 복원할 수 있다.
 */
object BackupCrypto {
    private val MAGIC = "SLJKBK01".toByteArray(Charsets.US_ASCII)
    private const val VERSION = 1
    const val DEFAULT_ITERATIONS = 210_000
    private const val SALT_LEN = 16
    private const val PREFIX_LEN = 8
    const val CHUNK_SIZE = 64 * 1024
    private const val TAG_BITS = 128
    private const val MAX_ITERATIONS = 5_000_000

    open class BackupFormatException(msg: String) : IOException(msg)
    class WrongPasswordOrCorruptException : BackupFormatException("wrong password or corrupt")
    class CorruptException(msg: String) : BackupFormatException(msg)
    class NotABackupException : BackupFormatException("not a backup file")

    fun deriveKey(password: CharArray, salt: ByteArray, iterations: Int): SecretKey {
        val spec = PBEKeySpec(password, salt, iterations, 256)
        try {
            val raw = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
            return SecretKeySpec(raw, "AES")
        } finally {
            spec.clearPassword()
        }
    }

    private fun nonce(prefix: ByteArray, counter: Int): ByteArray =
        ByteBuffer.allocate(12).put(prefix).putInt(counter).array()

    class EncryptingOutputStream(
        private val out: OutputStream,
        password: CharArray,
        iterations: Int = DEFAULT_ITERATIONS,
    ) : OutputStream() {
        private val header: ByteArray
        private val prefix = ByteArray(PREFIX_LEN)
        private val key: SecretKey
        private val buf = ByteArray(CHUNK_SIZE)
        private var pos = 0
        private var counter = 0
        private var closed = false
        private val dout = DataOutputStream(out)

        init {
            val random = SecureRandom()
            val salt = ByteArray(SALT_LEN).also { random.nextBytes(it) }
            random.nextBytes(prefix)
            header = ByteBuffer.allocate(MAGIC.size + 1 + 4 + SALT_LEN + PREFIX_LEN)
                .put(MAGIC).put(VERSION.toByte()).putInt(iterations).put(salt).put(prefix).array()
            key = deriveKey(password, salt, iterations)
            out.write(header)
        }

        override fun write(b: Int) {
            if (pos == buf.size) flushChunk(false)
            buf[pos++] = b.toByte()
        }

        override fun write(b: ByteArray, off: Int, len: Int) {
            var o = off
            var remaining = len
            while (remaining > 0) {
                if (pos == buf.size) flushChunk(false)
                val n = minOf(remaining, buf.size - pos)
                System.arraycopy(b, o, buf, pos, n)
                pos += n
                o += n
                remaining -= n
            }
        }

        private fun flushChunk(final: Boolean) {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(TAG_BITS, nonce(prefix, counter)))
            cipher.updateAAD(header)
            cipher.updateAAD(byteArrayOf(if (final) 1 else 0))
            val ct = cipher.doFinal(buf, 0, pos)
            dout.writeByte(if (final) 1 else 0)
            dout.writeInt(ct.size)
            dout.write(ct)
            counter++
            pos = 0
        }

        override fun flush() {
            dout.flush()
        }

        override fun close() {
            if (closed) return
            closed = true
            flushChunk(true)
            dout.flush()
            out.close()
        }
    }

    class DecryptingInputStream(input: InputStream, password: CharArray) : InputStream() {
        private val din = DataInputStream(input)
        private val header: ByteArray
        private val prefix: ByteArray
        private val key: SecretKey
        private var plain = ByteArray(0)
        private var pos = 0
        private var counter = 0
        private var finished = false

        init {
            val magic = ByteArray(MAGIC.size)
            try {
                din.readFully(magic)
            } catch (e: EOFException) {
                throw NotABackupException()
            }
            if (!magic.contentEquals(MAGIC)) throw NotABackupException()
            val version = din.readUnsignedByte()
            if (version != VERSION) throw CorruptException("unsupported version $version")
            val iterations = din.readInt()
            if (iterations !in 1..MAX_ITERATIONS) throw CorruptException("bad iterations")
            val salt = ByteArray(SALT_LEN).also { din.readFully(it) }
            prefix = ByteArray(PREFIX_LEN).also { din.readFully(it) }
            header = ByteBuffer.allocate(MAGIC.size + 1 + 4 + SALT_LEN + PREFIX_LEN)
                .put(MAGIC).put(version.toByte()).putInt(iterations).put(salt).put(prefix).array()
            key = deriveKey(password, salt, iterations)
        }

        private fun nextChunk(): Boolean {
            if (finished) return false
            val flag = try {
                din.readUnsignedByte()
            } catch (e: EOFException) {
                throw CorruptException("truncated")
            }
            if (flag != 0 && flag != 1) throw CorruptException("bad chunk flag")
            val len = try { din.readInt() } catch (e: EOFException) { throw CorruptException("truncated") }
            if (len < TAG_BITS / 8 || len > CHUNK_SIZE + TAG_BITS / 8) throw CorruptException("bad chunk length")
            val ct = ByteArray(len)
            try { din.readFully(ct) } catch (e: EOFException) { throw CorruptException("truncated") }
            plain = try {
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, nonce(prefix, counter)))
                cipher.updateAAD(header)
                cipher.updateAAD(byteArrayOf(flag.toByte()))
                cipher.doFinal(ct)
            } catch (e: GeneralSecurityException) {
                if (counter == 0) throw WrongPasswordOrCorruptException() else throw CorruptException("chunk $counter")
            }
            pos = 0
            counter++
            if (flag == 1) {
                finished = true
                if (din.read() != -1) throw CorruptException("trailing data")
            }
            return true
        }

        override fun read(): Int {
            while (pos >= plain.size) if (!nextChunk()) return -1
            return plain[pos++].toInt() and 0xff
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (len == 0) return 0
            while (pos >= plain.size) if (!nextChunk()) return -1
            val n = minOf(len, plain.size - pos)
            System.arraycopy(plain, pos, b, off, n)
            pos += n
            return n
        }

        override fun close() {
            din.close()
        }
    }
}
