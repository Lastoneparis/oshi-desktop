package com.oshi.desktop.net

import com.oshi.desktop.DesktopIdentity
import com.oshi.desktop.DesktopV2Signer
import com.oshi.desktop.store.IdentityStore
import com.oshi.desktop.store.InMemorySecretStore
import com.oshi.desktop.store.KeyVault
import com.oshi.desktop.store.PrekeyStore
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * __UNBOUND_ACCOUNT_2026_11_30__ The ownership rules around a `401` on `/v2/devices`, against a
 * scripted server: only a `reason` starting with "unbound" lets an imported identity publish the
 * account bundle; a binding mismatch never does; "the live check got no answer" is reported as
 * unsure (re-asked in minutes), a real foreign verdict is not.
 */
class DeviceMailboxUnboundTest {

    private val dir: File = Files.createTempDirectory("oshi-unbound").toFile()
    private val relay = FakeRelay()
    private val vault = KeyVault.open(File(dir, "v.json"), InMemorySecretStore())
    private val identity = DesktopIdentity.generate()
    private val http = V2Http(DesktopV2Signer(identity), relay.baseUrl)
    private val prekeys = PrekeyStore(vault)
    private val keys = V2KeysClient(http, identity, prekeys)
    private val config = V2ConfigGate(baseUrl = relay.baseUrl).apply { setLocalEnabled(true); setDeviceMailboxEnabled(true) }
    private val mailbox = DeviceMailbox(
        identity, vault, http, keys, prekeys, PrekeyStore(vault, PrekeyStore.DEVICE_VAULT_ACCOUNT), config,
        File(dir, DeviceMailbox.FILE_NAME), identityOrigin = { IdentityStore.Origin.IMPORTED },
    )

    /** What the server answers: `/v2/devices` and the account's own bundle. */
    private var devices: Pair<Int, String> = 200 to """{"devices":[]}"""
    private var ownBundle: Pair<Int, String> = 404 to """{"error":"unknown user"}"""

    init {
        relay.responder = { r ->
            when {
                r.path == "/v2/devices" -> devices
                r.path.startsWith("/v2/keys/") -> ownBundle
                else -> 404 to "{}"
            }
        }
    }

    @After
    fun tearDown() { relay.close(); dir.deleteRecursively() }

    private fun foreignBundle() = 200 to """{"signedPreKey":{"keyId":"1","key":"Zm9yZWlnbg==","signature":"x"}}"""

    @Test
    fun `unbound 401 lets an imported identity publish, once signalled, and shows UNBOUND`() {
        ownBundle = foreignBundle()
        assertFalse("a foreign live bundle: stand back", mailbox.mayPublishAccountBundle(null))
        assertFalse("a foreign verdict is a real answer, not 'unsure'", mailbox.accountVerdictUnsure)

        devices = 401 to """{"error":"unauthorized","reason":"unbound-grace"}"""
        mailbox.tick()
        val s = mailbox.snapshot()
        assertEquals(DeviceMailbox.Status.UNBOUND, s.status)
        assertTrue(s.lastError!!.contains("unbound-grace"))
        assertTrue(mailbox.serverSaysUnbound)
        assertTrue("the poll loop is told once…", mailbox.takeUnboundSignal())
        assertFalse("…not on every tick", mailbox.takeUnboundSignal())
        assertTrue("nobody owns the account: publishing binds it", mailbox.mayPublishAccountBundle(null))

        mailbox.onAccountBundlePublished()
        assertFalse(mailbox.serverSaysUnbound)
    }

    @Test
    fun `enforce-mode unbound-identity counts too`() {
        devices = 401 to """{"error":"unauthorized","reason":"unbound-identity"}"""
        mailbox.tick()
        assertTrue(mailbox.serverSaysUnbound)
    }

    @Test
    fun `a binding mismatch is NOT unbound and never triggers a takeover`() {
        ownBundle = foreignBundle()
        devices = 401 to """{"error":"unauthorized","reason":"binding-mismatch-grace"}"""
        mailbox.tick()
        assertFalse(mailbox.serverSaysUnbound)
        assertFalse(mailbox.takeUnboundSignal())
        assertEquals(DeviceMailbox.Status.ERROR, mailbox.snapshot().status)
        assertTrue("the server's answer is kept for the UI", mailbox.snapshot().lastError!!.contains("binding-mismatch"))
        assertFalse(mailbox.mayPublishAccountBundle(null))
    }

    @Test
    fun `no answer from the live check is 'unsure', so the caller re-asks in minutes`() {
        ownBundle = 502 to "bad gateway"
        assertFalse(mailbox.mayPublishAccountBundle(null))
        assertTrue(mailbox.accountVerdictUnsure)
        ownBundle = 404 to """{"error":"unknown user"}"""
        assertTrue("no bundle anywhere: publish", mailbox.mayPublishAccountBundle(null))
        assertFalse(mailbox.accountVerdictUnsure)
    }

    @Test
    fun `a 2xx device list clears the unbound state`() {
        devices = 401 to """{"error":"unauthorized","reason":"unbound-grace"}"""
        mailbox.tick()
        assertTrue(mailbox.serverSaysUnbound)
        devices = 200 to """{"devices":[]}"""
        mailbox.listDevices()
        assertFalse(mailbox.serverSaysUnbound)
    }

    @Test
    fun `remainingCountOrMissing tells a missing bundle from an unavailable count`() {
        ownBundle = 404 to """{"error":"unknown user"}"""
        assertEquals(V2KeysClient.BUNDLE_MISSING, keys.remainingCountOrMissing())
        assertEquals(null, keys.remainingCount())
        ownBundle = 404 to "<html>not found</html>"        // a proxy 404 is NOT "no bundle"
        assertEquals(null, keys.remainingCountOrMissing())
        ownBundle = 200 to """{"remaining":3}"""
        assertEquals(3, keys.remainingCountOrMissing())
    }
}
