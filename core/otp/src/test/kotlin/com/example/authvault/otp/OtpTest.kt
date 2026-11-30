package com.example.authvault.otp

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class OtpTest {
    private val seed = "12345678901234567890"

    @Test fun rfc4226() {
        val expected = listOf("755224", "287082", "359152", "969429", "338314", "254676", "287922", "162583", "399871", "520489")
        expected.forEachIndexed { i, value ->
            assertEquals(value, Otp.code(Account("test", Base32.encode(seed.toByteArray()), type = OtpType.HOTP, counter = i.toLong()), 0))
        }
    }

    @Test fun rfc6238() {
        val times = listOf(59L, 1111111109L, 1111111111L, 1234567890L, 2000000000L, 20000000000L)
        val values = listOf(
            listOf("94287082", "07081804", "14050471", "89005924", "69279037", "65353130"),
            listOf("46119246", "68084774", "67062674", "91819424", "90698825", "77737706"),
            listOf("90693936", "25091201", "99943326", "93441116", "38618901", "47863826")
        )
        val lengths = listOf(20, 32, 64)
        Algorithm.entries.forEachIndexed { i, alg ->
            val key = Base32.encode(seed.repeat(4).take(lengths[i]).toByteArray())
            val account = Account("fixture", key, algorithm = alg, digits = 8)
            for (t in times.indices.reversed()) assertEquals(values[i][t], Otp.code(account, times[t]))
        }
    }

    @Test fun base32CanonicalEncoding() {
        for (size in 1..512) {
            val bytes = ByteArray(size) { ((it + size) % 256).toByte() }
            val b32 = Base32.encode(bytes)
            assertArrayEquals(bytes, Base32.decode(b32.lowercase()))
            assertArrayEquals(bytes, Base32.decode(b32.padEnd((b32.length + 7) / 8 * 8, '=')))
        }
        for (bad in listOf("", "=", "AA=======", "A", "A1", "AAA", "AZ", "A=A", "ſA", " AA", "AA=")) {
            assertThrows(IllegalArgumentException::class.java) { Base32.decode(bad) }
        }
    }

    @Test fun uriContracts() {
        val account = Account("a+b@service/one", "my======", "Rock & Roll", counter = Long.MAX_VALUE, type = OtpType.HOTP)
        val parsed = OtpAuth.parse(OtpAuth.format(account))
        assertEquals(account.label, parsed.label)
        assertEquals(account.issuer, parsed.issuer)
        assertEquals(account.counter, parsed.counter)
        assertTrue(parsed.duplicates(account))
        assertFalse(account.toString().contains("my"))
        val base = "otpauth://totp/a?secret=MY"
        val bad = listOf(
            base + "&secret=MY", base + "&algorithm=unknown", base + "&period=0", base + "&period=4294967326",
            base + "#part", base.replace("totp", "hotp"), base.replace("a?", "%C0?"), base + "&counter=1",
            base.replace("totp", "evil@totp"), base.replace("a?", "x:y?") + "&issuer=z", base.replace("otpauth:", "https:")
        )
        for (url in bad) {
            val e = assertThrows(IllegalArgumentException::class.java) { OtpAuth.parse(url) }
            assertFalse(e.toString().contains("secret="))
        }
    }

    @Test fun timeBoundariesAndCounterRange() {
        val a = Account("test", "MY", period = 17)
        assertEquals(Otp.code(a, 0), Otp.code(a, 16))
        assertNotEquals(Otp.code(a, 16), Otp.code(a, 17))
        assertEquals(6, Otp.code(a, Long.MAX_VALUE).length)
        assertThrows(IllegalArgumentException::class.java) { a.copy(counter = -1) }
    }
}
