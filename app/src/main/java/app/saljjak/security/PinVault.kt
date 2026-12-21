package app.saljjak.security

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import javax.crypto.KeyGenerator
import javax.crypto.Mac
import javax.crypto.SecretKey

/** Keystore HMAC 키로 PIN 검증값을 기기에 묶는다. */
class PinVault {

    class PinUnavailableException : Exception("pin key unavailable")

    fun create(pin: CharArray): String = PinHasher.create(pin, ::bind)

    /** @throws PinUnavailableException Keystore 키가 사라져 검증할 수 없는 경우 */
    fun verify(pin: CharArray, stored: String): Boolean {
        val key = loadKey() ?: throw PinUnavailableException()
        return PinHasher.verify(pin, stored) { hmac(key, it) }
    }

    fun reset() {
        runCatching {
            val ks = KeyStore.getInstance(KeyManager.ANDROID_KEYSTORE).apply { load(null) }
            if (ks.containsAlias(ALIAS)) ks.deleteEntry(ALIAS)
        }
    }

    private fun bind(input: ByteArray): ByteArray {
        val key = loadKey() ?: generate()
        return hmac(key, input)
    }

    private fun hmac(key: SecretKey, input: ByteArray): ByteArray =
        Mac.getInstance("HmacSHA256").apply { init(key) }.doFinal(input)

    private fun loadKey(): SecretKey? {
        val ks = KeyStore.getInstance(KeyManager.ANDROID_KEYSTORE).apply { load(null) }
        return ks.getKey(ALIAS, null) as? SecretKey
    }

    private fun generate(): SecretKey {
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_HMAC_SHA256, KeyManager.ANDROID_KEYSTORE)
        gen.init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_SIGN).build())
        return gen.generateKey()
    }

    companion object {
        private const val ALIAS = "saljjak_pin_v1"
    }
}
