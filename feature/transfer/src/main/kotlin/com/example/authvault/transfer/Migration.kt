package com.example.authvault.transfer

import com.example.authvault.otp.Account
import com.example.authvault.otp.Algorithm
import com.example.authvault.otp.Base32
import com.example.authvault.otp.Folder
import com.example.authvault.otp.OtpType
import com.example.authvault.otp.VaultSnapshot
import com.google.protobuf.CodedInputStream
import java.net.URI
import java.net.URLDecoder
import java.security.MessageDigest
import java.util.Base64
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

internal class ImportPreview(val snapshot: VaultSnapshot, val unsupported: Int = 0)
internal enum class Source { AEGIS, TWOFAS }

private fun JsonObject.value(key: String): String? = get(key)?.takeUnless { it == JsonNull }?.jsonPrimitive?.content
internal fun JsonObject.field(key: String): String = requireNotNull(value(key))

internal fun parseExport(source: Source, bytes: ByteArray, password: CharArray? = null): ImportPreview {
    require(bytes.size <= MAX_INPUT)
    val text = bytes.decodeToString(throwOnInvalidSequence = true)
    checkJsonBounds(text)
    val outer = Json.parseToJsonElement(text).jsonObject
    val entries: JsonArray
    val folders: List<Folder>
    if (source == Source.AEGIS) {
        require(outer.field("version") == "1")
        val db = if (outer["db"] is JsonObject) outer.getValue("db").jsonObject else decryptAegis(outer, password ?: throw ImportPasswordRequired())
        require(db.field("version") == "3")
        folders = db["groups"]?.jsonArray.orEmpty().map { Folder(it.jsonObject.field("name"), it.jsonObject.field("uuid")) }
        entries = db.getValue("entries").jsonArray
    } else {
        require(outer.field("schemaVersion") == "4")
        val encrypted = outer.value("servicesEncrypted") != null || outer.value("reference") != null
        folders = outer["groups"]?.jsonArray.orEmpty().map { Folder(it.jsonObject.field("name"), it.jsonObject.field("id")) }
        entries = if (encrypted) decryptTwoFas(outer, password ?: throw ImportPasswordRequired()) else outer.getValue("services").jsonArray
    }
    require(entries.size + folders.size <= MAX_RECORDS)
    var unsupported = 0
    val accounts = entries.mapIndexedNotNull { index, entry ->
        val item = entry.jsonObject
        val aegis = source == Source.AEGIS
        val otp = item.getValue(if (aegis) "info" else "otp").jsonObject
        val typeName = (if (aegis) item.field("type") else otp.value("tokenType") ?: "TOTP").uppercase()
        val algoName = (if (aegis) otp.field("algo") else otp.value("algorithm") ?: "SHA1").uppercase()
        val type = OtpType.entries.find { it.name == typeName }
        val algorithm = Algorithm.entries.find { it.name == algoName }
        val digits = (otp.value("digits") ?: "6").toInt()
        val groups = if (aegis) item["groups"]?.jsonArray.orEmpty().map { it.jsonPrimitive.content } else listOfNotNull(item.value("groupId"))
        if (type == null || algorithm == null || digits !in listOf(6, 8) || groups.size > 1) {
            unsupported++
            return@mapIndexedNotNull null
        }
        val issuer = if (aegis) item.value("issuer").orEmpty() else otp.value("issuer") ?: item.field("name")
        val label = if (aegis) item.field("name").ifBlank { issuer } else otp.value("account")?.takeIf(String::isNotBlank) ?: item.field("name")
        Account(
            label = label, issuer = issuer, secret = if (aegis) otp.field("secret") else item.field("secret"),
            type = type, algorithm = algorithm, digits = digits, period = (otp.value("period") ?: "30").toInt(),
            counter = if (type == OtpType.HOTP) otp.field("counter").toLong() else 0,
            sortOrder = index.toLong(), folderId = groups.singleOrNull(), notes = if (aegis) item.value("note").orEmpty() else "",
            favorite = aegis && (item.value("favorite") ?: "false").toBooleanStrict()
        )
    }
    return ImportPreview(VaultSnapshot(accounts, folders).also { it.validate() }, unsupported)
}

internal class GoogleBatch(val index: Int, val count: Int, val id: Int, val fingerprint: ByteArray, val preview: ImportPreview)
internal class BatchSession {
    private val parts = sortedMapOf<Int, GoogleBatch>()
    val received get() = parts.size
    fun add(part: GoogleBatch): ImportPreview? {
        val first = parts.values.firstOrNull()
        require(first == null || (first.count == part.count && first.id == part.id))
        val existing = parts[part.index]
        require(existing == null || existing.fingerprint.contentEquals(part.fingerprint))
        parts[part.index] = part
        require(parts.values.sumOf { it.preview.snapshot.accounts.size + it.preview.unsupported } <= MAX_RECORDS)
        if (parts.size != part.count) return null
        return ImportPreview(VaultSnapshot(parts.values.flatMap { it.preview.snapshot.accounts }), parts.values.sumOf { it.preview.unsupported })
    }
}

internal fun parseGoogle(uriText: String): GoogleBatch {
    require(uriText.length <= 16_384)
    val uri = URI(uriText)
    require(uri.scheme.equals("otpauth-migration", true) && uri.rawAuthority == "offline" && uri.rawPath.isNullOrEmpty() && uri.rawFragment == null)
    val q = requireNotNull(uri.rawQuery)
    require(q.startsWith("data=") && '&' !in q)
    val encoded = URLDecoder.decode(q.substring(5).replace("+", "%2B"), "UTF-8")
    val bytes = Base64.getDecoder().decode(encoded)
    try {
        val input = CodedInputStream.newInstance(bytes)
        val accounts = mutableListOf<Account>()
        var skipped = 0
        var version = 0
        var count = 0
        var index = 0
        var id = 0
        val seen = mutableSetOf<Int>()
        while (!input.isAtEnd) {
            val tag = input.readTag()
            require(tag == 10 || seen.add(tag))
            when (tag) {
                10 -> {
                    require(accounts.size + skipped < 200)
                    val record = input.readByteArray()
                    val account = try {
                        googleAccount(record)
                    } finally {
                        record.fill(0)
                    }
                    if (account == null) skipped++ else accounts.add(account)
                }
                16 -> version = input.readInt32()
                24 -> count = input.readInt32()
                32 -> index = input.readInt32()
                40 -> id = input.readInt32()
                else -> error("Unsupported migration field")
            }
        }
        require(version == 1 && count in 1..128 && index in 0 until count && (count == 1 || 40 in seen))
        return GoogleBatch(index, count, id, MessageDigest.getInstance("SHA-256").digest(bytes), ImportPreview(VaultSnapshot(accounts), skipped))
    } finally {
        bytes.fill(0)
    }
}
private fun googleAccount(record: ByteArray): Account? {
    val input = CodedInputStream.newInstance(record)
    val seen = mutableSetOf<Int>()
    var secret = ""
    var name = ""
    var issuer = ""
    var algorithm = 0
    var digits = 0
    var type = 0
    var counter = 0L
    while (!input.isAtEnd) {
        val tag = input.readTag()
        require(seen.add(tag))
        when (tag) {
            10 -> {
                val key = input.readByteArray()
                try {
                    secret = Base32.encode(key)
                } finally {
                    key.fill(0)
                }
            }
            18 -> name = input.readStringRequireUtf8()
            26 -> issuer = input.readStringRequireUtf8()
            32 -> algorithm = input.readEnum()
            40 -> digits = input.readEnum()
            48 -> type = input.readEnum()
            56 -> counter = input.readInt64()
            else -> error("Unsupported account field")
        }
    }
    require(name.isNotBlank() && secret.isNotBlank() && counter >= 0)
    if (type !in 1..2 || algorithm !in 1..3 || digits !in 1..2) return null
    val label = if (':' in name) {
        val prefix = name.substringBefore(':')
        require(issuer.isEmpty() || prefix == issuer)
        issuer = prefix
        name.substringAfter(':').trimStart()
    } else {
        name
    }
    return Account(
        label = label,
        secret = secret,
        issuer = issuer,
        type = if (type == 1) OtpType.HOTP else OtpType.TOTP,
        digits = if (digits == 1) 6 else 8,
        algorithm = listOf(Algorithm.SHA1, Algorithm.SHA256, Algorithm.SHA512)[algorithm - 1],
        counter = counter
    )
}
