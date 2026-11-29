package com.oshi.desktop.store

import com.oshi.desktop.DesktopIdentity
import java.nio.file.Files
import java.io.File
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertThrows
import org.junit.Test

/**
 * __RECOVERY_KEY_PASTE_TOLERANCE_2026_11_29__ The same 64-byte recovery key, as it really arrives
 * on a PC (mailed, chatted to oneself, typed from the phone), must import; a wrong-length secret
 * (the passphrase-encrypted backup, a truncated copy) must still be refused.
 */
class RecoveryKeyPasteTest {

    private fun phoneKey(): Pair<DesktopIdentity, String> {
        val dir: File = Files.createTempDirectory("oshi-rk").toFile()
        try {
            val v = KeyVault.open(File(dir, KeyVault.FILE_NAME), secretStore = null, passphrase = "p".toCharArray())
            val id = IdentityStore.loadOrCreate(v)
            return id to IdentityStore.exportRecoveryKey(id)
        } finally { dir.deleteRecursively() }
    }

    private fun assertSame(id: DesktopIdentity, pasted: String) =
        assertArrayEquals(pasted, id.identity.pub, IdentityStore.parseRecoveryKey(pasted).identity.pub)

    @Test fun `canonical key still imports`() { val (id, k) = phoneKey(); assertSame(id, k) }

    @Test fun `line breaks, spaces and tabs inside the key are ignored`() {
        val (id, k) = phoneKey()
        assertSame(id, k.chunked(22).joinToString("\r\n"))
        assertSame(id, k.chunked(4).joinToString(" "))
        assertSame(id, "\t" + k.chunked(30).joinToString("\n  ") + "\n")
    }

    @Test fun `QR prefix, invisible characters, URL-safe letters and missing padding are accepted`() {
        val (id, k) = phoneKey()
        assertSame(id, "oshi-recovery:$k")
        assertSame(id, "OSHI-RECOVERY: $k")
        assertSame(id, "​" + k.substring(0, 40) + "​" + k.substring(40) + "﻿")
        assertSame(id, k.replace('+', '-').replace('/', '_'))
        assertSame(id, k.trimEnd('='))
    }

    @Test fun `a secret of the wrong length is still refused`() {
        val (_, k) = phoneKey()
        assertThrows(IdentityImportException::class.java) { IdentityStore.parseRecoveryKey(k.dropLast(6)) }
        assertThrows(IdentityImportException::class.java) { IdentityStore.parseRecoveryKey(k + k) }
        assertThrows(IdentityImportException::class.java) { IdentityStore.parseRecoveryKey("not a key at all") }
    }
}
