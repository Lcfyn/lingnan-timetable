package com.lingnan.timetable.core

import java.math.BigInteger
import java.security.KeyFactory
import java.security.SecureRandom
import java.security.spec.RSAPublicKeySpec
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * 与学校 WebVPN / 统一身份认证 / 正方教务一致的加密算法。
 *
 * 这些算法与旧版 Python 客户端逐字节兼容：WebVPN 主机名使用 AES-128-CFB，
 * CAS 密码使用带随机前缀的 AES-CBC/PKCS7，教务密码使用 RSA PKCS#1 v1.5。
 */
object Crypto {
    const val WVPN_HOST_KEY = "wrdvpnisthebest!"
    const val CAS_RANDOM_ALPHABET = "ABCDEFGHJKMNPQRSTWXYZabcdefhijkmnprstwxyz2345678"

    private val secureRandom = SecureRandom()

    fun encryptWrdvpnHost(host: String): String {
        val key = WVPN_HOST_KEY.toByteArray(Charsets.UTF_8)
        val cipher = Cipher.getInstance("AES/CFB/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(key))
        val encrypted = cipher.doFinal(host.toByteArray(Charsets.UTF_8))
        return (key + encrypted).joinToString("") { "%02x".format(it) }
    }

    private fun randomString(length: Int): String {
        val out = StringBuilder(length)
        repeat(length) {
            out.append(CAS_RANDOM_ALPHABET[secureRandom.nextInt(CAS_RANDOM_ALPHABET.length)])
        }
        return out.toString()
    }

    fun encryptCasPassword(password: String, salt: String): String {
        if (salt.isBlank()) throw ApiException("统一身份认证登录页没有返回密码加密盐值。")
        return try {
            val key = salt.toByteArray(Charsets.UTF_8)
            val plain = (randomString(64) + password).toByteArray(Charsets.UTF_8)
            val iv = randomString(16).toByteArray(Charsets.US_ASCII)
            val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
            cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(iv))
            Base64.getEncoder().encodeToString(cipher.doFinal(plain))
        } catch (e: Exception) {
            throw ApiException("统一身份认证登录页的密码加密参数无效。")
        }
    }

    private fun decodeLenient(value: String): ByteArray {
        var cleaned = value.filterNot { it.isWhitespace() }
        cleaned += "=".repeat((4 - cleaned.length % 4) % 4)
        return try {
            Base64.getDecoder().decode(cleaned)
        } catch (e: IllegalArgumentException) {
            throw ApiException("教务系统返回的 RSA 公钥不是有效的 Base64。")
        }
    }

    fun rsaEncryptBase64(password: String, modulusBase64: String, exponentBase64: String): String {
        try {
            val n = BigInteger(1, decodeLenient(modulusBase64))
            val e = BigInteger(1, decodeLenient(exponentBase64))
            if (n <= BigInteger.ZERO || e <= BigInteger.ONE) {
                throw ApiException("教务系统返回的 RSA 公钥无效。")
            }
            val publicKey = KeyFactory.getInstance("RSA")
                .generatePublic(RSAPublicKeySpec(n, e))
            val cipher = Cipher.getInstance("RSA/ECB/PKCS1Padding")
            cipher.init(Cipher.ENCRYPT_MODE, publicKey)
            val encrypted = cipher.doFinal(password.toByteArray(Charsets.UTF_8))
            // JSBN 把密文整数按最短偶数位十六进制转成字节，可能省略最高位的 0x00。
            // 与学校网页和 Python 客户端保持同样的变长 Base64，而不是固定模长的 JCA 输出。
            var first = 0
            while (first < encrypted.lastIndex && encrypted[first] == 0.toByte()) first++
            return Base64.getEncoder().encodeToString(encrypted.copyOfRange(first, encrypted.size))
        } catch (e: AppException) {
            throw e
        } catch (e: Exception) {
            throw ApiException("使用教务系统公钥加密密码失败。")
        }
    }
}
