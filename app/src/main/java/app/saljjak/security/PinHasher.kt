package app.saljjak.security

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/**
 * PIN 검증값 계산(순수 JVM 코드: 단위 테스트 대상).
 * 저장 형식: v1:<반복횟수>:<salt base64>:<검증값 base64>
 * 검증값 = binder(PBKDF2-HMAC-SHA256(PIN, salt))
 * Android에서는 binder가 Keystore 안의 HMAC 키이므로, 저장된 값을 빼내도 오프라인 대입 공격이 불가능하다.
 */
object PinHasher {
    const val ITERATIONS = 120_000
    private const val SALT_LEN = 16

    fun isValidPin(pin: String): Boolean = pin.length in 4..12 && pin.all { it in '0'..'9' }

    fun create(pin: CharArray, binder: (ByteArray) -> ByteArray, iterations: Int = ITERATIONS): String {
        val salt = ByteArray(SALT_LEN).also { SecureRandom().nextBytes(it) }
        val verifier = binder(derive(pin, salt, iterations))
        val enc = Base64.getEncoder()
        return "v1:$iterations:${enc.encodeToString(salt)}:${enc.encodeToString(verifier)}"
    }

    fun verify(pin: CharArray, stored: String, binder: (ByteArray) -> ByteArray): Boolean {
        val parts = stored.split(':')
        if (parts.size != 4 || parts[0] != "v1") return false
        val iterations = parts[1].toIntOrNull() ?: return false
        val dec = Base64.getDecoder()
        val salt = runCatching { dec.decode(parts[2]) }.getOrNull() ?: return false
        val expected = runCatching { dec.decode(parts[3]) }.getOrNull() ?: return false
        val actual = binder(derive(pin, salt, iterations))
        return MessageDigest.isEqual(expected, actual)
    }

    fun derive(pin: CharArray, salt: ByteArray, iterations: Int): ByteArray {
        val spec = PBEKeySpec(pin, salt, iterations, 256)
        try {
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }
}
