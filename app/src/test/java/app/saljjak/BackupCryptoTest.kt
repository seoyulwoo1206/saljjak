package app.saljjak

import app.saljjak.backup.BackupCrypto
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import kotlin.random.Random

class BackupCryptoTest {
    private val pw = "correct horse battery".toCharArray()

    private fun encrypt(data: ByteArray, password: CharArray = pw): ByteArray {
        val out = ByteArrayOutputStream()
        BackupCrypto.EncryptingOutputStream(out, password.copyOf(), iterations = 1000).use { it.write(data) }
        return out.toByteArray()
    }

    private fun decrypt(blob: ByteArray, password: CharArray = pw): ByteArray =
        BackupCrypto.DecryptingInputStream(ByteArrayInputStream(blob), password.copyOf()).use { it.readBytes() }

    @Test
    fun roundTrip_empty_small_multiChunk() {
        for (size in listOf(0, 1, 1000, BackupCrypto.CHUNK_SIZE, BackupCrypto.CHUNK_SIZE + 1, 300_000)) {
            val data = Random(size).nextBytes(size)
            assertArrayEquals("size=$size", data, decrypt(encrypt(data)))
        }
    }

    @Test
    fun ciphertext_doesNotContainPlaintext() {
        val data = "비밀 메시지 내용입니다 SECRET".repeat(100).toByteArray()
        val blob = encrypt(data)
        assertFalse(String(blob, Charsets.ISO_8859_1).contains("SECRET"))
    }

    @Test(expected = BackupCrypto.WrongPasswordOrCorruptException::class)
    fun wrongPassword_rejected() {
        decrypt(encrypt("hello".toByteArray()), "wrong password".toCharArray())
    }

    @Test(expected = BackupCrypto.CorruptException::class)
    fun truncated_rejected() {
        val blob = encrypt(Random(1).nextBytes(200_000))
        decrypt(blob.copyOf(blob.size - 100))
    }

    @Test(expected = BackupCrypto.CorruptException::class)
    fun truncatedAtChunkBoundary_rejected() {
        // 첫 청크(헤더 37바이트 + 1 + 4 + 64KiB + 16)만 남기고 잘라도 마지막 청크 표시가 없으므로 거부
        val blob = encrypt(Random(2).nextBytes(200_000))
        val firstChunkEnd = 37 + 1 + 4 + BackupCrypto.CHUNK_SIZE + 16
        decrypt(blob.copyOf(firstChunkEnd))
    }

    @Test
    fun tamperedByte_rejected() {
        val blob = encrypt(Random(3).nextBytes(200_000))
        blob[blob.size / 2] = (blob[blob.size / 2].toInt() xor 1).toByte()
        val failed = runCatching { decrypt(blob) }.exceptionOrNull()
        assertTrue(failed is BackupCrypto.BackupFormatException)
    }

    @Test(expected = BackupCrypto.CorruptException::class)
    fun trailingGarbage_rejected() {
        decrypt(encrypt("abc".toByteArray()) + byteArrayOf(1, 2, 3))
    }

    @Test(expected = BackupCrypto.NotABackupException::class)
    fun notABackup_rejected() {
        decrypt("PK\u0003\u0004 this is a zip".toByteArray())
    }

    @Test
    fun sameInput_producesDifferentCiphertext() {
        val data = "same".toByteArray()
        assertFalse(encrypt(data).contentEquals(encrypt(data)))
    }
}
