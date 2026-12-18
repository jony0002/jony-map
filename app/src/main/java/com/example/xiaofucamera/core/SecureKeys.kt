package com.example.xiaofucamera.core

import android.util.Base64
import com.example.xiaofucamera.BuildConfig

/**
 * 内置密钥（混淆存储）+ 用户自填 Key 的落盘加密。
 *
 * 诚实说明：客户端不存在「无法破解」的密钥——APK 可反编译、运行时内存可 dump。
 * 这里只做「防止被 grep 到明文 / 直接读字符串 / 界面里回显 Key」这一级别的保护：
 * 明文字节先按 [MASK] 异或，再 Base64 编码后写进常量或 DataStore，源码与界面里都不会出现
 * 32 位十六进制 tk；运行时才还原，用完不落盘。
 *
 * 换 key 时用同法重新生成密文（Python 一行）：
 * ```
 * import base64; print(base64.b64encode(bytes([c ^ 0x5A for c in "新key".encode()])).decode())
 * ```
 *
 * 取值优先级（见 SettingsRepositoryImpl）：
 * DataStore 用户值（加密保存）→ local.properties 注入的 BuildConfig 值（本机覆盖）
 * → 本文件的混淆内置值（发布包兜底）。
 */
object SecureKeys {

    private const val MASK = 0x5A

    /** 用户自填 Key 在 DataStore 里的密文前缀；没有该前缀的按旧版明文兼容读取。 */
    private const val ENC_PREFIX = "v1:"

    /** 天地图 tk：地理解码类型，`api.tianditu.gov.cn/geocoder` 与影像瓦片共用同一个 tk。 */
    private const val TIANDITU_OBF = "Pj9rb2M5bWw+Ymw5O2o7bW88aGJpazxsazhiamo+a2g="

    /** 天地图 tk（已解密）。解密失败返回空串，上层会提示「未配置 Key」。 */
    val tianditu: String by lazy { deobf(TIANDITU_OBF) }

    /**
     * 实际生效的内置 tk：本机 `local.properties` 注入值优先，否则用上面的混淆内置值。
     * 设置页拿它和当前 Key 比对，判断「现在用的是内置 Key 还是用户自定义 Key」——
     * 只比对、不回显，界面上永远看不到 Key 明文。
     */
    val tiandituDefault: String by lazy {
        BuildConfig.TIANDITU_DEFAULT_KEY.takeIf { it.isNotBlank() } ?: tianditu
    }

    /** 明文 → 可落盘的密文（Base64 + XOR）。 */
    fun obfuscate(plain: String): String {
        if (plain.isEmpty()) return ""
        val masked = ByteArray(plain.length) { i -> (plain[i].code xor MASK).toByte() }
        return ENC_PREFIX + Base64.encodeToString(masked, Base64.NO_WRAP)
    }

    /**
     * 落盘字符串 → 明文。
     * 带 `v1:` 前缀的按密文解；不带前缀的视为旧版明文 Key 原样返回（兼容升级用户）。
     * 解密异常返回空串。
     */
    fun deobfuscate(stored: String): String {
        if (stored.isEmpty()) return ""
        if (!stored.startsWith(ENC_PREFIX)) return stored
        return runCatching {
            val raw = Base64.decode(stored.removePrefix(ENC_PREFIX), Base64.NO_WRAP)
            String(ByteArray(raw.size) { i -> (raw[i].toInt() xor MASK).toByte() }, Charsets.UTF_8)
        }.getOrDefault("")
    }

    private fun deobf(encoded: String): String = runCatching {
        val raw = Base64.decode(encoded, Base64.NO_WRAP)
        String(ByteArray(raw.size) { i -> (raw[i].toInt() xor MASK).toByte() }, Charsets.UTF_8)
    }.getOrDefault("")
}
