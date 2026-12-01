package com.kingzcheung.xime.plugin

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.BadPaddingException
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** 插件配置值加解密抽象（set 加密 / get 解密）。 */
interface ValueCipher {
    fun encrypt(plain: String): String
    fun decrypt(stored: String): String?

    /**
     * 读一个存着的值，分清两种读不出：
     * - [Read.Broken]：密文本身对不上（换了手机、从别的手机恢复过来的设置，钥匙不是这一把），以后也读不出；
     * - [Read.Unavailable]：钥匙这会儿取不到（系统钥匙库忙、刚更新完还没就绪），值还在，过一会儿就能读。
     * 读不出的值不能当成「没填」：插件见空会写默认值，把用户填的盖掉（12-01 更新后翻译地址和模型被清空）。
     */
    fun read(stored: String): Read = decrypt(stored)?.let { Read.Value(it) } ?: Read.Broken

    sealed class Read {
        data class Value(val text: String) : Read()
        object Broken : Read()
        data class Unavailable(val cause: Throwable?) : Read()
    }
}

/**
 * Android Keystore AES-GCM 实现：密钥不可导出（硬件隔离），
 * 密文格式 `enc:` + base64(iv + ciphertext)，GCM 认证失败视为无效返回 null。
 * 明文（无 `enc:` 前缀）原样返回，兼容历史数据。
 */
object SecureValueCipher : ValueCipher {

    private const val KEYSTORE = "AndroidKeyStore"
    private const val ALIAS = "xime_plugin_config"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val GCM_TAG_BITS = 128
    private const val IV_BYTES = 12
    private const val PREFIX = "enc:"

    @Volatile
    private var cachedKey: SecretKey? = null

    private fun getOrCreateKey(): SecretKey {
        cachedKey?.let { return it }
        synchronized(this) {
            cachedKey?.let { return it }
            val keyStore = KeyStore.getInstance(KEYSTORE).apply { load(null) }
            (keyStore.getKey(ALIAS, null) as? SecretKey)?.let {
                cachedKey = it
                return it
            }
            // 钥匙在却取不到：不能新建一把顶替，新建会让以前存的值全部再也读不出。这次算「暂时读不出」。
            check(!keyStore.containsAlias(ALIAS)) { "插件配置的钥匙这会儿取不到" }
            val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE)
            generator.init(
                KeyGenParameterSpec.Builder(
                    ALIAS,
                    KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
                )
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .build()
            )
            return generator.generateKey().also { cachedKey = it }
        }
    }

    override fun encrypt(plain: String): String {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val cipherText = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        val iv = cipher.iv
        val blob = ByteArray(iv.size + cipherText.size)
        System.arraycopy(iv, 0, blob, 0, iv.size)
        System.arraycopy(cipherText, 0, blob, iv.size, cipherText.size)
        return PREFIX + Base64.encodeToString(blob, Base64.NO_WRAP)
    }

    override fun decrypt(stored: String): String? = (read(stored) as? ValueCipher.Read.Value)?.text

    override fun read(stored: String): ValueCipher.Read {
        if (!stored.startsWith(PREFIX)) return ValueCipher.Read.Value(stored)
        val blob = try {
            Base64.decode(stored.removePrefix(PREFIX), Base64.NO_WRAP)
        } catch (e: IllegalArgumentException) {
            return ValueCipher.Read.Broken
        }
        if (blob.size < IV_BYTES) return ValueCipher.Read.Broken
        val iv = blob.copyOfRange(0, IV_BYTES)
        val cipherText = blob.copyOfRange(IV_BYTES, blob.size)
        var failure: Exception? = null
        repeat(READ_ATTEMPTS) {
            try {
                val cipher = Cipher.getInstance(TRANSFORMATION)
                cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(GCM_TAG_BITS, iv))
                return ValueCipher.Read.Value(String(cipher.doFinal(cipherText), Charsets.UTF_8))
            } catch (e: BadPaddingException) {
                // GCM 校验不过（AEADBadTagException 是它的子类）：不是这把钥匙加密的，或者密文坏了，重试也没用
                return ValueCipher.Read.Broken
            } catch (e: Exception) {
                // 钥匙库一时出错（忙、还没就绪）：下一次重新取钥匙再试
                failure = e
                cachedKey = null
            }
        }
        return ValueCipher.Read.Unavailable(failure)
    }

    private const val READ_ATTEMPTS = 3
}
