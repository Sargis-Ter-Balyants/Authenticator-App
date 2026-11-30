package com.example.authvault.otp

import java.nio.ByteBuffer
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/** Accepts RFC 4648 Base32 with complete padding or with padding omitted. */
object Base32 {
    private const val ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567"
    private const val MAX_SYMBOLS = 4096

    fun decode(input: String): ByteArray {
        require(input.length in 2..MAX_SYMBOLS)
        val length = input.indexOf('=').let { if (it < 0) input.length else it }
        require(length > 0 && length % 8 in setOf(0, 2, 4, 5, 7))
        if (length != input.length) {
            require(input.length == ((length + 7) / 8) * 8 && (length until input.length).all { input[it] == '=' })
        }
        val output = ByteArray(length * 5 / 8)
        var bits = 0
        var buffer = 0
        var index = 0
        try {
            for (symbol in input.take(length)) {
                val digit = when (symbol) {
                    in 'A'..'Z' -> symbol - 'A'
                    in 'a'..'z' -> symbol - 'a'
                    in '2'..'7' -> symbol - '2' + 26
                    else -> throw IllegalArgumentException("Invalid Base32")
                }
                buffer = (buffer shl 5) or digit
                bits += 5
                if (bits >= 8) {
                    bits -= 8
                    output[index++] = (buffer ushr bits).toByte()
                }
            }
            require(buffer and ((1 shl bits) - 1) == 0)
            return output
        } catch (error: IllegalArgumentException) {
            output.fill(0)
            throw error
        }
    }

    fun encode(input: ByteArray): String {
        require(input.isNotEmpty() && input.size <= MAX_SYMBOLS * 5 / 8)
        return buildString {
            var buffer = 0
            var bits = 0
            for (byte in input) {
                buffer = (buffer shl 8) or (byte.toInt() and 255)
                bits += 8
                while (bits >= 5) {
                    bits -= 5
                    append(ALPHABET[(buffer ushr bits) and 31])
                }
            }
            if (bits > 0) append(ALPHABET[(buffer shl (5 - bits)) and 31])
        }
    }
}

object Otp {
    fun code(account: Account, epochSeconds: Long): String {
        require(epochSeconds >= 0)
        val factor = if (account.type == OtpType.HOTP) account.counter else epochSeconds / account.period
        val key = Base32.decode(account.secret)
        return try {
            val algorithm = "Hmac" + account.algorithm.name
            val mac = Mac.getInstance(algorithm)
            mac.init(SecretKeySpec(key, algorithm))
            val digest = mac.doFinal(ByteBuffer.allocate(8).putLong(factor).array())
            try {
                val offset = digest.last().toInt() and 15
                val truncated = ByteBuffer.wrap(digest, offset, 4).int and Int.MAX_VALUE
                val modulus = if (account.digits == 6) 1_000_000 else 100_000_000
                (truncated % modulus).toString().padStart(account.digits, '0')
            } finally {
                digest.fill(0)
            }
        } finally {
            key.fill(0)
        }
    }
}
