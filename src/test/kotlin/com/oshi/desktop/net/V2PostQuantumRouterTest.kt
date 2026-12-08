package com.oshi.desktop.net

import com.oshi.desktop.DesktopIdentity
import com.oshi.desktop.DesktopV2Signer
import com.oshi.desktop.store.IdentityStore
import com.oshi.desktop.store.InMemorySecretStore
import com.oshi.desktop.store.KeyVault
import com.oshi.desktop.store.PrekeyStore
import com.oshi.desktop.store.SessionStore
import com.oshi.messenger.network.v2.V2PostQuantum
import java.io.File
import java.nio.file.Files
import java.util.Base64
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * __V2_PQ_HYBRID_2026_11_30__ Two independent desktop clients, one relay: a real hybrid X3DH, end to
 * end, through the same publish → fetch → seal → relay → open path production uses.
 *
 * Each test checks the WIRE, not only delivery: a conversation that works but silently stayed
 * classical would pass a delivery-only test and protect nobody.
 */
class V2PostQuantumRouterTest {

    private val dir: File = Files.createTempDirectory("oshi-pq-router").toFile()
    private val relay = RelayServer()
    private val secretStores = HashMap<String, InMemorySecretStore>()

    @After
    fun tearDown() { relay.close(); dir.deleteRecursively() }

    private inner class Client(name: String) {
        val home = File(dir, name).apply { mkdirs() }
        val vault = KeyVault.open(File(home, KeyVault.FILE_NAME), secretStores.getOrPut(name) { InMemorySecretStore() })
        val identity: DesktopIdentity = IdentityStore.loadOrCreate(vault)
        val prekeys = PrekeyStore(vault)
        val sessions = SessionStore(vault)
        val http = V2Http(DesktopV2Signer(identity), relay.baseUrl)
        val keys = V2KeysClient(http, identity, prekeys)
        val messages = V2MessagesClient(http)
        val config = V2ConfigGate(baseUrl = relay.baseUrl, buildNumber = 1)
        val state = RouterState(File(home, RouterState.FILE_NAME))
        val logs = mutableListOf<String>()
        val router = V2Router(identity, config, keys, messages, sessions, prekeys, state, log = { logs.add(it) })
        val inbox = mutableListOf<V2Inbound>()
        init { router.onMessage = { inbox.add(it) }; config.refresh(identity.userKey) }
        val address: String get() = identity.userKey
        fun restart(): Client = Client(home.name)
    }

    private fun firstX3dh(to: String) = relay.queued(to).first().optJSONObject("x3dh")

    @Test
    fun `the published bundle carries a signed X-Wing pre-key`() {
        val bob = Client("bob")
        assertTrue(bob.router.publishBundleIfNeeded())
        val pq = relay.publishedPqPreKey(bob.address)
        assertNotNull("the bundle must carry a pqPreKey", pq); pq!!
        val key = Base64.getDecoder().decode(pq.getString("key"))
        val sig = Base64.getDecoder().decode(pq.getString("signature"))
        assertEquals(V2PostQuantum.PUBLIC_KEY_BYTES, key.size)
        assertEquals(V2PostQuantum.ALGORITHM, pq.getString("alg"))
        assertTrue("signed by the identity, over the domain-separated bytes",
            DesktopIdentity.verify(V2PostQuantum.signedBytes(pq.getString("keyId"), key), sig, bob.identity.signingPub))
        assertFalse("never a bare signature over the key (that is what the SPK signs)",
            DesktopIdentity.verify(key, sig, bob.identity.signingPub))
        assertTrue("the pre-key it announces is the one it can open", bob.prekeys.pqAnnounced())
        assertEquals(bob.prekeys.currentPqPreKey().keyId, pq.getString("keyId"))
    }

    @Test
    fun `two current clients open a hybrid session and talk both ways`() {
        val alice = Client("alice"); val bob = Client("bob")
        bob.router.publishBundleIfNeeded(); alice.router.publishBundleIfNeeded()

        assertTrue(alice.router.sendText(bob.address, "hello post-quantum".toByteArray()))
        val x = firstX3dh(bob.address)
        assertNotNull("message #1 carries an X3DH header", x); x!!
        val ct = Base64.getDecoder().decode(x.getString("pqCiphertext"))
        assertEquals("the first message carries the X-Wing ciphertext", V2PostQuantum.CIPHERTEXT_BYTES, ct.size)
        assertEquals(bob.prekeys.currentPqPreKey().keyId, x.getString("pqPreKeyId"))

        assertEquals(1, bob.router.poll())
        assertEquals("hello post-quantum", bob.inbox.single().text)

        assertTrue(bob.router.sendText(alice.address, "reply".toByteArray()))
        assertEquals(1, alice.router.poll())
        assertEquals("reply", alice.inbox.single().text)

        assertTrue(alice.router.sendText(bob.address, "third".toByteArray()))
        assertEquals(1, bob.router.poll())
        assertEquals("third", bob.inbox.last().text)
    }

    @Test
    fun `a peer whose bundle has no PQ pre-key gets the classical first message it has always read`() {
        val alice = Client("alice"); val bob = Client("bob")
        bob.router.publishBundleIfNeeded(); alice.router.publishBundleIfNeeded()
        relay.pqHidden.add(bob.address) // iOS today, an older Android or desktop

        assertTrue(alice.router.sendText(bob.address, "classic".toByteArray()))
        val x = firstX3dh(bob.address)!!
        assertFalse("no PQ field may reach a peer that never advertised one", x.has("pqCiphertext"))
        assertFalse(x.has("pqPreKeyId"))
        assertEquals(1, bob.router.poll())
        assertEquals("classic", bob.inbox.single().text)
    }

    @Test
    fun `a hybrid first message stripped of its ciphertext is refused, never opened as classical`() {
        val alice = Client("alice"); val bob = Client("bob")
        bob.router.publishBundleIfNeeded(); alice.router.publishBundleIfNeeded()
        assertTrue(alice.router.sendText(bob.address, "secret".toByteArray()))

        // The downgrade an attacker on the relay would try: drop the KEM half.
        val env = relay.queued(bob.address).first()
        env.getJSONObject("x3dh").remove("pqCiphertext")
        env.getJSONObject("x3dh").remove("pqPreKeyId")

        bob.router.poll()
        assertTrue("nothing delivered from a downgraded header", bob.inbox.isEmpty())
        assertNull("and no session adopted from it", bob.sessions.load(alice.address, null))
    }

    @Test
    fun `a sender restarted before its first message keeps the PQ ciphertext`() {
        var alice = Client("alice"); val bob = Client("bob")
        bob.router.publishBundleIfNeeded(); alice.router.publishBundleIfNeeded()
        assertTrue(alice.router.sendText(bob.address, "one".toByteArray()))
        val pending = alice.sessions.load(bob.address, null)?.pendingInitiatorHeader
        if (pending != null) {
            assertTrue("a persisted pending header stays hybrid", pending.isHybrid)
            val reloaded = alice.restart().sessions.load(bob.address, null)!!.pendingInitiatorHeader!!
            assertTrue(reloaded.isHybrid)
            assertTrue(pending.pqCiphertext!!.contentEquals(reloaded.pqCiphertext!!))
            assertEquals(pending.pqPreKeyId, reloaded.pqPreKeyId)
        }
        alice = alice.restart()
        assertTrue(alice.router.sendText(bob.address, "two".toByteArray()))
        assertEquals(2, bob.router.poll())
        assertEquals(listOf("one", "two"), bob.inbox.map { it.text })
    }

    @Test
    fun `an install published before this build announces its PQ pre-key once`() {
        val bob = Client("bob")
        bob.router.publishBundleIfNeeded()
        // Model the bundle an older build left behind: same generation, no PQ pre-key, old caps.
        relay.dropStoredPq(bob.address)
        bob.state.setPublishedCaps(V2ConfigGate.MY_CAPS and V2PostQuantum.CAP_PQ_X3DH.inv())
        assertNull(relay.publishedPqPreKey(bob.address))
        assertTrue(bob.router.publishBundleIfNeeded())
        assertEquals("caps drift republished the bundle", V2ConfigGate.MY_CAPS, bob.state.publishedCaps())
        assertNotNull(relay.publishedPqPreKey(bob.address))
    }
}
