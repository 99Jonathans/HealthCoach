package com.example.healthcoach.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupCryptoTest {
    private val plain = """{"app":"HealthCoach","schema":10,"food":[{"text":"Oats","kcal":300}]}"""

    @Test
    fun encryptDecryptRoundTrip() {
        val env = BackupCrypto.encrypt(plain, "s3cret!", iterations = 2000)
        assertTrue(BackupCrypto.isEncrypted(env))
        assertFalse(env.contains("Oats"))
        assertFalse(env.contains("HealthCoach\""))
        assertEquals(plain, BackupCrypto.decrypt(env, "s3cret!"))
    }

    @Test
    fun plainJsonIsNotEncrypted() {
        assertFalse(BackupCrypto.isEncrypted(plain))
        assertFalse(BackupCrypto.isEncrypted("not json at all"))
        assertFalse(BackupCrypto.isEncrypted("{\"app\":\"HealthCoach\"}"))
    }

    @Test
    fun wrongPasswordFails() {
        val env = BackupCrypto.encrypt(plain, "s3cret!", iterations = 2000)
        val e = assertThrows(IllegalArgumentException::class.java) { BackupCrypto.decrypt(env, "wrong") }
        assertEquals(BackupCrypto.WRONG_PASSWORD, e.message)
        assertThrows(IllegalArgumentException::class.java) { BackupCrypto.decrypt(env, "") }
    }

    @Test
    fun tamperedDataFails() {
        val env = BackupCrypto.encrypt(plain, "s3cret!", iterations = 2000)
        val tampered = env.replace("\"v\":1", "\"v\":1") // structure unchanged
        val broken = tampered.dropLast(6) + "AAAA\"}"
        assertThrows(IllegalArgumentException::class.java) { BackupCrypto.decrypt(broken, "s3cret!") }
    }

    @Test
    fun eachEncryptionUsesFreshSaltAndIv() {
        val a = BackupCrypto.encrypt(plain, "pw", iterations = 2000)
        val b = BackupCrypto.encrypt(plain, "pw", iterations = 2000)
        assertNotEquals(a, b)
        assertEquals(plain, BackupCrypto.decrypt(a, "pw"))
        assertEquals(plain, BackupCrypto.decrypt(b, "pw"))
    }
}
