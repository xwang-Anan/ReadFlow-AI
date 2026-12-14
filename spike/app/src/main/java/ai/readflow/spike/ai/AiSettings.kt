package ai.readflow.spike.ai

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * 模型接口配置。
 *
 * Key 只存在本机：用 Android Keystore 生成一把不可导出的 AES 密钥，
 * 加密后存 SharedPreferences。不写日志、不进备份、不进代码。
 */
object AiSettings {

    private const val PREF = "readflow_ai"
    private const val K_BASE = "base_url"
    private const val K_MODEL = "model"
    private const val K_KEY = "api_key"
    private const val KEY_ALIAS = "readflow_ai_master"
    private const val TRANSFORM = "AES/GCM/NoPadding"

    data class Config(
        val baseUrl: String = DEFAULT_BASE,
        val model: String = DEFAULT_MODEL,
        val key: String = "",
    ) {
        val configured: Boolean
            get() = baseUrl.isNotBlank() && model.isNotBlank() && key.isNotBlank()
    }

    const val DEFAULT_BASE = "https://api.deepseek.com"
    const val DEFAULT_MODEL = "deepseek-flash"

    fun load(context: Context): Config {
        val sp = context.getSharedPreferences(PREF, Context.MODE_PRIVATE)
        return Config(
            baseUrl = sp.getString(K_BASE, DEFAULT_BASE) ?: DEFAULT_BASE,
            model = sp.getString(K_MODEL, DEFAULT_MODEL) ?: DEFAULT_MODEL,
            key = runCatching { decrypt(sp.getString(K_KEY, null)) }.getOrDefault(""),
        )
    }

    fun save(context: Context, config: Config) {
        val sp = context.getSharedPreferences(PREF, Context.MODE_PRIVATE)
        sp.edit()
            .putString(K_BASE, config.baseUrl.trim().trimEnd('/'))
            .putString(K_MODEL, config.model.trim())
            .putString(K_KEY, if (config.key.isBlank()) null else encrypt(config.key.trim()))
            .apply()
    }

    // ------------------------------------------------------------- crypto

    private fun secretKey(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getEntry(KEY_ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return gen.generateKey()
    }

    private fun encrypt(plain: String): String {
        val cipher = Cipher.getInstance(TRANSFORM)
        cipher.init(Cipher.ENCRYPT_MODE, secretKey())
        val iv = cipher.iv
        val body = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        val packed = ByteArray(iv.size + body.size)
        iv.copyInto(packed)
        body.copyInto(packed, iv.size)
        return Base64.encodeToString(packed, Base64.NO_WRAP)
    }

    private fun decrypt(packed: String?): String {
        if (packed.isNullOrBlank()) return ""
        val bytes = Base64.decode(packed, Base64.NO_WRAP)
        if (bytes.size <= 12) return ""
        val iv = bytes.copyOfRange(0, 12)
        val body = bytes.copyOfRange(12, bytes.size)
        val cipher = Cipher.getInstance(TRANSFORM)
        cipher.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(128, iv))
        return String(cipher.doFinal(body), Charsets.UTF_8)
    }
}
