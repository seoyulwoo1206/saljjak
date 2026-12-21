package app.saljjak.security

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * 데이터 암호화 키 관리.
 *
 * - 무작위 64바이트 데이터 키(DB 32바이트 + 이미지 32바이트)를 생성한다.
 * - 데이터 키는 Android Keystore 안에서만 존재하는 AES-256-GCM 마스터 키로 감싸서(wrap)
 *   noBackupFilesDir에 저장한다. 마스터 키는 기기 밖으로 추출할 수 없다.
 * - 알림은 화면이 잠긴 상태에서도 수신되므로 마스터 키에 사용자 인증 조건을 걸지 않는다.
 *   (앱 잠금은 화면 접근 제어이며, 저장 데이터 보호는 이 키 체계가 담당한다.)
 */
class KeyManager(private val context: Context) {

    private val keyFile = File(context.noBackupFilesDir, KEY_FILE)

    class DataKeys(raw: ByteArray) {
        /** SQLCipher raw key 형식(x'…'): 매번 PBKDF2를 돌리지 않아 DB 열기가 빠르다. */
        val dbPassphrase: ByteArray
        val mediaKey: SecretKey

        init {
            require(raw.size == 64)
            val hex = raw.copyOfRange(0, 32).joinToString("") { "%02x".format(it) }
            dbPassphrase = "x'$hex'".toByteArray(Charsets.US_ASCII)
            mediaKey = SecretKeySpec(raw.copyOfRange(32, 64), "AES")
            raw.fill(0)
        }
    }

    enum class Failure { KEYSTORE_KEY_MISSING, KEY_FILE_MISSING, KEY_FILE_CORRUPT, DECRYPT_FAILED, KEYSTORE_ERROR }

    class KeyUnavailableException(val failure: Failure, cause: Throwable? = null) : Exception(failure.name, cause)

    fun hasExistingData(): Boolean = context.getDatabasePath(DB_FILE_NAME).exists()

    @Throws(KeyUnavailableException::class)
    fun loadOrCreate(): DataKeys {
        val ks = try {
            KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        } catch (e: Exception) {
            throw KeyUnavailableException(Failure.KEYSTORE_ERROR, e)
        }
        val hasAlias = ks.containsAlias(MASTER_ALIAS)

        if (keyFile.exists()) {
            if (!hasAlias) throw KeyUnavailableException(Failure.KEYSTORE_KEY_MISSING)
            return try {
                unwrap(ks)
            } catch (e: IOException) {
                throw KeyUnavailableException(Failure.KEY_FILE_CORRUPT, e)
            } catch (e: GeneralSecurityException) {
                throw KeyUnavailableException(Failure.DECRYPT_FAILED, e)
            }
        }
        // 키 파일이 없는데 DB가 있다면 DB를 열 수 없다. 데이터를 임의로 지우지 않고 사용자에게 알린다.
        if (hasExistingData()) throw KeyUnavailableException(Failure.KEY_FILE_MISSING)

        return try {
            if (hasAlias) ks.deleteEntry(MASTER_ALIAS)
            val master = generateMaster()
            val raw = ByteArray(64).also { SecureRandom().nextBytes(it) }
            wrapAndStore(master, raw)
            DataKeys(raw)
        } catch (e: GeneralSecurityException) {
            throw KeyUnavailableException(Failure.KEYSTORE_ERROR, e)
        } catch (e: IOException) {
            throw KeyUnavailableException(Failure.KEYSTORE_ERROR, e)
        }
    }

    /** 키 파일과 Keystore 마스터 키를 삭제한다. 이후 기존 암호화 데이터는 복구할 수 없다. */
    fun destroy() {
        runCatching { AtomicFile(keyFile).delete() }
        runCatching {
            val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            if (ks.containsAlias(MASTER_ALIAS)) ks.deleteEntry(MASTER_ALIAS)
        }
    }

    /** 진단 화면용: 마스터 키가 StrongBox(보안 칩)에 있는지 여부. */
    fun describeKeyProtection(): String = try {
        val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val key = ks.getKey(MASTER_ALIAS, null) as? SecretKey
        if (key == null) "키 없음" else {
            val factory = javax.crypto.SecretKeyFactory.getInstance(key.algorithm, ANDROID_KEYSTORE)
            val info = factory.getKeySpec(key, android.security.keystore.KeyInfo::class.java) as android.security.keystore.KeyInfo
            if (android.os.Build.VERSION.SDK_INT >= 31) {
                when (info.securityLevel) {
                    KeyProperties.SECURITY_LEVEL_STRONGBOX -> "StrongBox 보안 칩"
                    KeyProperties.SECURITY_LEVEL_TRUSTED_ENVIRONMENT -> "TEE(하드웨어 보안 영역)"
                    KeyProperties.SECURITY_LEVEL_SOFTWARE -> "소프트웨어"
                    else -> "하드웨어 보안 영역"
                }
            } else {
                @Suppress("DEPRECATION")
                if (info.isInsideSecureHardware) "하드웨어 보안 영역" else "소프트웨어"
            }
        }
    } catch (e: Exception) {
        "확인 불가"
    }

    private fun generateMaster(): SecretKey {
        fun spec(strongBox: Boolean) = KeyGenParameterSpec.Builder(
            MASTER_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setRandomizedEncryptionRequired(true)
            .apply { if (strongBox && android.os.Build.VERSION.SDK_INT >= 28) setIsStrongBoxBacked(true) }
            .build()

        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        if (android.os.Build.VERSION.SDK_INT < 28) {
            gen.init(spec(false))
            return gen.generateKey()
        }
        return try {
            gen.init(spec(true))
            gen.generateKey()
        } catch (e: java.security.GeneralSecurityException) {
            // StrongBoxUnavailableException 등: 일반 하드웨어 보안 영역(TEE)으로 다시 생성
            gen.init(spec(false))
            gen.generateKey()
        } catch (e: java.security.ProviderException) {
            // 일부 기기에서 StrongBox 실패가 ProviderException으로 전달된다.
            gen.init(spec(false))
            gen.generateKey()
        }
    }

    private fun wrapAndStore(master: SecretKey, raw: ByteArray) {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, master)
        val iv = cipher.iv
        val ct = cipher.doFinal(raw)
        val af = AtomicFile(keyFile)
        val out = af.startWrite()
        try {
            DataOutputStream(out).apply {
                writeByte(FILE_VERSION)
                writeByte(iv.size)
                write(iv)
                writeInt(ct.size)
                write(ct)
                flush()
            }
            af.finishWrite(out)
        } catch (e: IOException) {
            af.failWrite(out)
            throw e
        }
    }

    private fun unwrap(ks: KeyStore): DataKeys {
        val master = ks.getKey(MASTER_ALIAS, null) as? SecretKey
            ?: throw java.security.UnrecoverableKeyException("master key missing")
        val bytes = AtomicFile(keyFile).readFully()
        DataInputStream(bytes.inputStream()).use { input ->
            val version = input.readUnsignedByte()
            if (version != FILE_VERSION) throw IOException("unknown key file version")
            val ivLen = input.readUnsignedByte()
            if (ivLen !in 12..16) throw IOException("bad iv")
            val iv = ByteArray(ivLen).also { input.readFully(it) }
            val ctLen = input.readInt()
            if (ctLen !in 1..1024) throw IOException("bad length")
            val ct = ByteArray(ctLen).also { input.readFully(it) }
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, master, GCMParameterSpec(128, iv))
            val raw = cipher.doFinal(ct)
            if (raw.size != 64) throw IOException("bad key size")
            return DataKeys(raw)
        }
    }

    companion object {
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val MASTER_ALIAS = "saljjak_master_v1"
        const val KEY_FILE = "vault.key"
        const val DB_FILE_NAME = "messages.db"
        private const val FILE_VERSION = 1
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
    }
}
