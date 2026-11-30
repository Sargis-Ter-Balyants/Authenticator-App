package com.example.authvault

import com.example.authvault.otp.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AccountFilterTest {
    private val folder = Folder("Engineering")
    private val items = listOf(
        Account("Test B", "MZXW6", issuer = "North", type = OtpType.HOTP, createdAt = 200, sortOrder = 2, folderId = folder.id),
        Account("Test A", "MY", issuer = "Atlas", favorite = true, createdAt = 300, sortOrder = 1)
    )
    private val snapshot = VaultSnapshot(items, listOf(folder))

    @Test fun filterAndSort() {
        assertEquals(listOf(items[0]), AccountFilter("tEsT", folder.id, type = OtpType.HOTP).apply(snapshot, "manual"))
        assertEquals(listOf(items[1]), AccountFilter(favorite = true).apply(snapshot, "manual"))
        for (sort in listOf("newest", "name", "manual")) assertEquals(items.reversed(), AccountFilter().apply(snapshot, sort))
        assertTrue(AccountFilter("Missing").apply(snapshot, "name").isEmpty())
    }

    @Test fun searchesLargeUnlockedSnapshot() {
        val input = VaultSnapshot((1..1000).map { Account("Synthetic $it", "MY", sortOrder = it.toLong()) })
        assertEquals(1, AccountFilter(query = "Synthetic 1000").apply(input, "manual").size)
        assertEquals(1000, AccountFilter().apply(input, "manual").size)
    }
}
