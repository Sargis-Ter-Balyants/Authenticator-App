package com.example.authvault.otp

import java.io.ByteArrayOutputStream
import java.net.URI
import java.net.URLEncoder
import java.nio.ByteBuffer
import java.nio.charset.StandardCharsets
import java.util.Locale

object OtpAuth {
    private val allowed = setOf("secret", "issuer", "algorithm", "digits", "period", "counter")

    fun parse(input: String): Account {
        try {
            require(input.length in 1..16_384)
            val uri = URI(input)
            require(uri.scheme.equals("otpauth", true) && uri.rawFragment == null)
            val type = when (uri.rawAuthority?.lowercase(Locale.ROOT)) {
                "totp" -> OtpType.TOTP
                "hotp" -> OtpType.HOTP
                else -> throw IllegalArgumentException()
            }
            val path = uri.rawPath
            require(path.startsWith('/') && '/' !in path.drop(1))
            val parts = decode(path.substring(1)).split(':')
            require(parts.size in 1..2 && parts.all { it.isNotBlank() })
            val params = mutableMapOf<String, String>()
            for (pair in requireNotNull(uri.rawQuery).split('&')) {
                val equal = pair.indexOf('=')
                require(equal > 0)
                val key = decode(pair.substring(0, equal)).lowercase(Locale.ROOT)
                val value = decode(pair.substring(equal + 1))
                require(key in allowed && value.isNotEmpty() && params.put(key, value) == null)
            }
            val prefix = parts.firstOrNull()?.takeIf { parts.size == 2 }
            val issuer = params["issuer"] ?: prefix.orEmpty()
            require(prefix == null || issuer == prefix)
            require(if (type == OtpType.HOTP) "counter" in params && "period" !in params else "counter" !in params)
            return Account(
                label = parts.last().trimStart(),
                issuer = issuer,
                secret = params.getValue("secret"),
                type = type,
                algorithm = Algorithm.valueOf((params["algorithm"] ?: "SHA1").uppercase(Locale.ROOT)),
                digits = decimal(params["digits"] ?: "6").toIntExact(),
                period = decimal(params["period"] ?: "30").toIntExact(),
                counter = decimal(params["counter"] ?: "0"),
            )
        } catch (_: Exception) {
            // URI and enum exceptions can contain the complete input.
            throw IllegalArgumentException("Unsupported authentication URI")
        }
    }

    fun format(account: Account): String {
        val label = if (account.issuer.isEmpty()) encode(account.label) else encode(account.issuer) + ":" + encode(account.label)
        return buildString {
            append("otpauth://").append(account.type.name.lowercase(Locale.ROOT)).append('/').append(label)
            append("?secret=").append(account.secret.trimEnd('=').uppercase(Locale.ROOT))
            if (account.issuer.isNotEmpty()) append("&issuer=").append(encode(account.issuer))
            append("&algorithm=").append(account.algorithm.name).append("&digits=").append(account.digits)
            if (account.type == OtpType.TOTP) append("&period=").append(account.period) else append("&counter=").append(account.counter)
        }
    }

    private fun decimal(input: String): Long {
        require(input.isNotEmpty() && input.all { it in '0'..'9' })
        return input.toLong()
    }

    private fun Long.toIntExact(): Int = Math.toIntExact(this)
    private fun encode(value: String) = URLEncoder.encode(value, "UTF-8").replace("+", "%20")

    private fun decode(raw: String): String {
        val encoded = raw.toByteArray(StandardCharsets.UTF_8)
        val out = ByteArrayOutputStream(encoded.size)
        var i = 0
        while (i < encoded.size) {
            if (encoded[i].toInt() == 37) {
                require(i + 2 < encoded.size)
                val high = Character.digit(encoded[i + 1].toInt().toChar(), 16)
                val low = Character.digit(encoded[i + 2].toInt().toChar(), 16)
                require(high >= 0 && low >= 0)
                out.write(high * 16 + low)
                i += 3
            } else {
                out.write(encoded[i++].toInt())
            }
        }
        return StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(out.toByteArray())).toString()
    }
}
