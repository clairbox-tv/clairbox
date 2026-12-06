package tv.clairbox.android.data

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import tv.clairbox.core.adb.protocol.AdbKeyPair
import tv.clairbox.core.adb.protocol.AdbKeyStore
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Keeps the phone's ADB key (PKCS#8 private key and X.509 public key) in [file], encrypted with AES-256-GCM under a key
 * that never leaves the Android Keystore. If the file cannot be read back (Keystore reset, file damaged), [load]
 * returns null: a new key is made and the TV asks once more to allow the phone.
 *
 * File format: version byte, IV length, IV, then the GCM ciphertext of `int length, PKCS#8, int length, X.509`.
 */
class KeystoreAdbKeyStore(private val file: File) : AdbKeyStore {
    @Synchronized
    override fun load(): AdbKeyPair? {
        if (!file.isFile) return null
        return try {
            val key = existingKey() ?: return null
            DataInputStream(ByteArrayInputStream(file.readBytes())).use { input ->
                if (input.readUnsignedByte() != FORMAT_VERSION) return null
                val iv = ByteArray(input.readUnsignedByte())
                input.readFully(iv)
                val cipherText = input.readBytes()
                val cipher = Cipher.getInstance(TRANSFORMATION)
                cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, iv))
                val plain = cipher.doFinal(cipherText)
                try {
                    DataInputStream(ByteArrayInputStream(plain)).use { data ->
                        val privateKey = ByteArray(data.readInt().coerceIn(0, MAX_PART)).also { data.readFully(it) }
                        val publicKey = ByteArray(data.readInt().coerceIn(0, MAX_PART)).also { data.readFully(it) }
                        AdbKeyPair.fromEncoded(privateKey, publicKey).also { privateKey.fill(0) }
                    }
                } finally {
                    plain.fill(0)
                }
            }
        } catch (_: GeneralSecurityException) {
            null
        } catch (_: IOException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    @Synchronized
    override fun save(keyPair: AdbKeyPair) {
        val privateKey = keyPair.privateKeyPkcs8()
        val publicKey = keyPair.publicKeyX509()
        val plain = ByteArrayOutputStream().use { bytes ->
            DataOutputStream(bytes).use { data ->
                data.writeInt(privateKey.size)
                data.write(privateKey)
                data.writeInt(publicKey.size)
                data.write(publicKey)
            }
            bytes.toByteArray()
        }
        privateKey.fill(0)
        try {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, existingKey() ?: createKey())
            val cipherText = cipher.doFinal(plain)
            val iv = cipher.iv
            val out = ByteArrayOutputStream()
            DataOutputStream(out).use { data ->
                data.writeByte(FORMAT_VERSION)
                data.writeByte(iv.size)
                data.write(iv)
                data.write(cipherText)
            }
            file.parentFile?.mkdirs()
            val temp = File(file.parentFile, file.name + ".tmp")
            temp.writeBytes(out.toByteArray())
            if (!temp.renameTo(file)) {
                file.delete()
                if (!temp.renameTo(file)) throw IOException("Cannot save the ADB key.")
            }
        } finally {
            plain.fill(0)
        }
    }

    private fun keyStore(): KeyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }

    private fun existingKey(): SecretKey? = keyStore().getKey(KEY_ALIAS, null) as? SecretKey

    private fun createKey(): SecretKey {
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(KEY_BITS)
                .build(),
        )
        return generator.generateKey()
    }

    private companion object {
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val KEY_ALIAS = "clairbox-adb-key-wrap"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val TAG_BITS = 128
        const val KEY_BITS = 256
        const val FORMAT_VERSION = 1
        const val MAX_PART = 16 * 1024
    }
}
