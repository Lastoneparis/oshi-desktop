package com.oshi.desktop.store

import java.io.File
import java.nio.file.Files
import java.time.LocalDateTime
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * __SWITCH_TO_PHONE_ACCOUNT_2026_11_29__ The desktop account is set aside, never deleted; the
 * fresh profile accepts the phone's recovery key; cancelling puts the old account back; and
 * nothing here can discard a profile that holds an account.
 */
class AccountSwitchTest {

    private val root: File = Files.createTempDirectory("oshi-switch").toFile()
    private val home = File(root, "OSHI")
    private val pass = "test-passphrase".toCharArray()

    @After fun tearDown() { root.deleteRecursively() }

    private fun vault(dir: File = home) = KeyVault.open(File(dir, KeyVault.FILE_NAME), secretStore = null, passphrase = pass)

    /** A desktop that created its own account, with a chat file next to the vault. */
    private fun desktopAccount(): ByteArray {
        home.mkdirs()
        val id = IdentityStore.loadOrCreate(vault())
        File(home, "messages").mkdirs()
        File(home, "messages/chat.bin").writeText("history")
        return id.identity.pub
    }

    @Test fun `archive moves the whole profile aside and leaves an empty one`() {
        val oldKey = desktopAccount()
        AccountSwitch.request(home)
        assertTrue(AccountSwitch.isRequested(home))

        val archive = AccountSwitch.archive(home, LocalDateTime.of(2026, 11, 29, 21, 0, 0))

        assertEquals("OSHI-before-phone-account-20261129-210000", archive.name)
        assertEquals(root.absoluteFile, archive.parentFile.absoluteFile)
        assertEquals("history", File(archive, "messages/chat.bin").readText())
        assertFalse("the request must not follow into the archive", File(archive, AccountSwitch.REQUEST_FILE).exists())
        assertArrayEquals("the old account still opens", oldKey, IdentityStore.load(vault(archive))!!.identity.pub)

        assertFalse(File(home, KeyVault.FILE_NAME).exists())
        assertFalse(AccountSwitch.isRequested(home))
        assertEquals(archive.absoluteFile, AccountSwitch.pendingArchive(home)!!.absoluteFile)
    }

    @Test fun `the fresh profile takes the phone's recovery key`() {
        desktopAccount()
        AccountSwitch.archive(home)
        val phone = IdentityStore.loadOrCreate(vault(File(root, "phone").apply { mkdirs() }))
        val key = IdentityStore.exportRecoveryKey(phone)

        val fresh = vault()
        assertFalse(IdentityStore.hasAnyAccountMaterial(fresh))
        IdentityStore.importRecoveryKey(fresh, key)
        AccountSwitch.forgetArchive(home)

        assertArrayEquals(phone.identity.pub, IdentityStore.load(vault())!!.identity.pub)
        assertEquals(IdentityStore.Origin.IMPORTED, IdentityStore.origin(vault()))
        assertNull(AccountSwitch.pendingArchive(home))
    }

    @Test fun `cancelling puts the previous account back`() {
        val oldKey = desktopAccount()
        AccountSwitch.archive(home)
        vault().destroy(null) // what the launcher does with the empty vault it opened

        assertTrue(AccountSwitch.undo(home))

        assertArrayEquals(oldKey, IdentityStore.load(vault())!!.identity.pub)
        assertEquals("history", File(home, "messages/chat.bin").readText())
        assertEquals(listOf("OSHI"), root.list()!!.toList())
    }

    @Test fun `undo never discards a profile that has a vault`() {
        desktopAccount()
        AccountSwitch.archive(home)
        IdentityStore.loadOrCreate(vault()) // something was created on the fresh profile

        assertFalse(AccountSwitch.undo(home))
        assertNotNull(IdentityStore.load(vault()))
        assertNotNull(AccountSwitch.pendingArchive(home))
    }

    @Test fun `two switches never collide on the archive name`() {
        val now = LocalDateTime.of(2026, 11, 29, 21, 0, 0)
        desktopAccount()
        val first = AccountSwitch.archive(home, now)
        IdentityStore.loadOrCreate(vault())
        val second = AccountSwitch.archive(home, now)
        assertTrue(first.isDirectory && second.isDirectory)
        assertEquals(first.name + "-2", second.name)
    }
}
