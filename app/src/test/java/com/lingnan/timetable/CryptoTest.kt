package com.lingnan.timetable

import com.lingnan.timetable.core.ApiException
import com.lingnan.timetable.core.Crypto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigInteger
import java.security.KeyPairGenerator
import java.security.interfaces.RSAPublicKey
import java.util.Base64
import javax.crypto.Cipher

class CryptoTest {
    @Test
    fun encryptWrdvpnHostMatchesReferenceValue() {
        assertEquals(
            "77726476706e69737468656265737421fae00f902e3e6f5e7f06c7a99c406d36a1",
            Crypto.encryptWrdvpnHost("jw.lingnan.edu.cn"),
        )
    }

    @Test
    fun casPasswordProducesRawAesCbcCiphertext() {
        val password = "TestPass123"
        val salt = "AbCdEfGh12345678"
        val first = Crypto.encryptCasPassword(password, salt)
        val second = Crypto.encryptCasPassword(password, salt)
        val bytes = Base64.getDecoder().decode(first)

        // Browser encrypt.js: 64 random chars + password, AES-CBC/PKCS7.
        // 75 plaintext bytes become 80 ciphertext bytes. CryptoJS omits the IV.
        assertEquals(80, bytes.size)
        assertTrue(first.startsWith("U2FsdGVk") == false)
        assertNotEquals(first, second)
        assertThrows(ApiException::class.java) {
            Crypto.encryptCasPassword(password, "")
        }
    }

    @Test
    fun rsaEncryptionUsesShortestUnsignedCiphertextAndDecrypts() {
        val generator = KeyPairGenerator.getInstance("RSA")
        generator.initialize(1024)
        val pair = generator.generateKeyPair()
        val publicKey = pair.public as RSAPublicKey
        val modulus = unsigned(publicKey.modulus)
        val exponent = unsigned(publicKey.publicExponent)
        val encodedModulus = Base64.getEncoder().encodeToString(modulus)
        val encodedExponent = Base64.getEncoder().encodeToString(exponent)

        val encoded = Crypto.rsaEncryptBase64("Password!2026", encodedModulus, encodedExponent)
        val ciphertext = Base64.getDecoder().decode(encoded)
        assertTrue(ciphertext.isNotEmpty())
        assertTrue(ciphertext.size <= modulus.size)
        assertNotEquals(0, ciphertext[0].toInt())
        // JSBN strips leading zero bytes. Padding restores fixed-width RSA input for JCA.
        val fixedWidth = ByteArray(modulus.size - ciphertext.size) + ciphertext
        val decrypted = Cipher.getInstance("RSA/ECB/PKCS1Padding").run {
            init(Cipher.DECRYPT_MODE, pair.private)
            doFinal(fixedWidth)
        }
        assertEquals("Password!2026", String(decrypted, Charsets.UTF_8))
    }

    @Test
    fun rsaEncryptionRejectsInvalidPublicKey() {
        assertThrows(ApiException::class.java) {
            Crypto.rsaEncryptBase64("Password!2026", "%%%not-base64%%%", "AQAB")
        }
        assertThrows(ApiException::class.java) {
            Crypto.rsaEncryptBase64("Password!2026", "AQAB", "AQAB")
        }
    }

    private fun unsigned(value: BigInteger): ByteArray {
        val bytes = value.toByteArray()
        return if (bytes.size > 1 && bytes[0] == 0.toByte()) {
            bytes.copyOfRange(1, bytes.size)
        } else bytes
    }
}
