package app.saljjak.security

import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * 이미지 파일 암호화(AES-256-GCM).
 * 파일 형식: [12바이트 IV][암호문 + 16바이트 인증 태그]
 * AAD로 파일 이름을 묶어 다른 파일과 바꿔치기된 경우도 검출한다.
 */
class MediaCipher(private val key: SecretKey) {
    private val random = SecureRandom()

    fun encrypt(plain: ByteArray, aad: String): ByteArray {
        val iv = ByteArray(IV_LEN).also { random.nextBytes(it) }
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(TAG_BITS, iv))
        cipher.updateAAD(aad.toByteArray(Charsets.UTF_8))
        val ct = cipher.doFinal(plain)
        return iv + ct
    }

    /** @throws java.security.GeneralSecurityException 손상되었거나 다른 키로 암호화된 경우 */
    fun decrypt(blob: ByteArray, aad: String): ByteArray {
        if (blob.size < IV_LEN + TAG_BITS / 8) throw javax.crypto.AEADBadTagException("too short")
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, blob, 0, IV_LEN))
        cipher.updateAAD(aad.toByteArray(Charsets.UTF_8))
        return cipher.doFinal(blob, IV_LEN, blob.size - IV_LEN)
    }

    companion object {
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val IV_LEN = 12
        private const val TAG_BITS = 128
    }
}
