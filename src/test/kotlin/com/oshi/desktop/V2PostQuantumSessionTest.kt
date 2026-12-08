package com.oshi.desktop

import com.oshi.desktop.store.InMemorySecretStore
import com.oshi.desktop.store.KeyVault
import com.oshi.desktop.store.PrekeyStore
import com.oshi.desktop.store.SessionStore
import com.oshi.messenger.network.encryption.PostQuantumKEM
import com.oshi.messenger.network.v2.FetchedBundle
import com.oshi.messenger.network.v2.OSHICryptoV2
import com.oshi.messenger.network.v2.OSHIRatchetV2
import com.oshi.messenger.network.v2.V2PostQuantum
import com.oshi.messenger.network.v2.V2Session
import java.io.File
import java.nio.file.Files
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * __V2_PQ_HYBRID_2026_11_30__ The properties the hybrid X3DH exists for, on the shared code
 * (`V2Session.kt`, `V2PostQuantum.kt`, `OSHICryptoV2.kt` compiled from the Android tree).
 */
class V2PostQuantumSessionTest {

    private class Bob {
        val ik = OSHICryptoV2.generateX25519()
        val spk = OSHICryptoV2.generateX25519()
        val opk = OSHICryptoV2.generateX25519()
        val pq = V2PostQuantum.newOwnPreKey("pq-1")
        fun bundle(withPq: Boolean = true, withOpk: Boolean = true) = FetchedBundle(
            identityKey = ik.pub, signingKey = ByteArray(32), signedPreKeyId = "spk-1", signedPreKey = spk.pub,
            oneTimePreKeyId = if (withOpk) "opk-1" else null, oneTimePreKey = if (withOpk) opk.pub else null,
            pqPreKey = if (withPq) V2PostQuantum.PqPreKey(pq.keyId, pq.publicKey) else null,
        )
    }

    private val ad = ByteArray(0)

    private fun roundTrip(alice: OSHIRatchetV2.State, bob: OSHIRatchetV2.State) {
        val (h1, c1) = OSHIRatchetV2.encrypt(alice, "a→b".toByteArray(), ad)
        assertEquals("a→b", String(OSHIRatchetV2.decrypt(bob, h1, c1, ad)))
        val (h2, c2) = OSHIRatchetV2.encrypt(bob, "b→a".toByteArray(), ad)
        assertEquals("b→a", String(OSHIRatchetV2.decrypt(alice, h2, c2, ad)))
    }

    @Test fun `hybrid session round-trips with and without a one-time pre-key`() {
        for (withOpk in listOf(true, false)) {
            val a = OSHICryptoV2.generateX25519(); val b = Bob()
            val init = V2Session.initiator(a, b.bundle(withOpk = withOpk))
            assertTrue(init.x3dh.isHybrid)
            assertEquals("pq-1", init.x3dh.pqPreKeyId)
            assertEquals(V2PostQuantum.CIPHERTEXT_BYTES, init.x3dh.pqCiphertext!!.size)
            val bob = V2Session.responder(b.ik, b.spk, if (withOpk) b.opk else null, init.x3dh, b.pq)
            roundTrip(init.state, bob)
        }
    }

    @Test fun `classical X3DH is byte-for-byte what it was`() {
        val a = OSHICryptoV2.generateX25519(); val b = Bob()
        val init = V2Session.initiator(a, b.bundle(withPq = false))
        assertFalse(init.x3dh.isHybrid)
        assertNull(init.x3dh.pqPreKeyId)
        // The responder's classical root must equal the untouched pre-PQ function's output.
        val bobState = V2Session.responder(b.ik, b.spk, b.opk, init.x3dh)
        val legacySk = OSHICryptoV2.x3dhResponder(b.ik, b.spk, b.opk, a.pub, init.x3dh.ephemeralKey)
        assertArrayEquals(legacySk, bobState.rk)
        roundTrip(init.state, bobState)
    }

    @Test fun `the DH list split did not change the classical derivation`() {
        val ik = OSHICryptoV2.generateX25519(); val ek = OSHICryptoV2.generateX25519(); val b = Bob()
        assertArrayEquals(
            OSHICryptoV2.x3dhInitiator(ik, ek, b.ik.pub, b.spk.pub, b.opk.pub),
            OSHICryptoV2.x3dhDeriveSK(OSHICryptoV2.x3dhInitiatorDHs(ik, ek, b.ik.pub, b.spk.pub, b.opk.pub)),
        )
    }

    @Test fun `the kill switch keeps a PQ-capable bundle classical`() {
        val a = OSHICryptoV2.generateX25519(); val b = Bob()
        val init = V2Session.initiator(a, b.bundle(), allowPq = false)
        assertFalse(init.x3dh.isHybrid)
        roundTrip(init.state, V2Session.responder(b.ik, b.spk, b.opk, init.x3dh, b.pq))
    }

    @Test fun `the PQ secret really is in the root`() {
        val a = OSHICryptoV2.generateX25519(); val b = Bob()
        val init = V2Session.initiator(a, b.bundle())
        val hybridRoot = V2Session.responder(b.ik, b.spk, b.opk, init.x3dh, b.pq).rk
        val classicalRoot = OSHICryptoV2.x3dhResponder(b.ik, b.spk, b.opk, a.pub, init.x3dh.ephemeralKey)
        assertFalse("hybrid and classical roots must differ", hybridRoot.contentEquals(classicalRoot))
        val ss = PostQuantumKEM.decapsulate(init.x3dh.pqCiphertext!!, b.pq.seed)
        val dhs = OSHICryptoV2.x3dhResponderDHs(b.ik, b.spk, b.opk, a.pub, init.x3dh.ephemeralKey)
        assertArrayEquals(V2PostQuantum.deriveHybridSK(dhs, ss), hybridRoot)
    }

    @Test fun `stripping the ciphertext is a failed message, not a weaker session`() {
        val a = OSHICryptoV2.generateX25519(); val b = Bob()
        val init = V2Session.initiator(a, b.bundle())
        val stripped = init.x3dh.copy(pqPreKeyId = null, pqCiphertext = null)
        val bob = V2Session.responder(b.ik, b.spk, b.opk, stripped, b.pq)
        val (h, c) = OSHIRatchetV2.encrypt(init.state, "x".toByteArray(), ad)
        assertThrows(Exception::class.java) { OSHIRatchetV2.decrypt(bob, h, c, ad) }
    }

    @Test fun `a tampered ciphertext does not authenticate`() {
        val a = OSHICryptoV2.generateX25519(); val b = Bob()
        val init = V2Session.initiator(a, b.bundle())
        val ct = init.x3dh.pqCiphertext!!.copyOf().also { it[100] = (it[100].toInt() xor 1).toByte() }
        val bob = V2Session.responder(b.ik, b.spk, b.opk, init.x3dh.copy(pqCiphertext = ct), b.pq)
        val (h, c) = OSHIRatchetV2.encrypt(init.state, "x".toByteArray(), ad)
        assertThrows(Exception::class.java) { OSHIRatchetV2.decrypt(bob, h, c, ad) }
    }

    @Test fun `a hybrid header without the named pre-key fails closed`() {
        val a = OSHICryptoV2.generateX25519(); val b = Bob()
        val init = V2Session.initiator(a, b.bundle())
        assertThrows(V2PostQuantum.MissingPqPreKey::class.java) { V2Session.responder(b.ik, b.spk, b.opk, init.x3dh, null) }
        val other = V2PostQuantum.newOwnPreKey("pq-2")
        assertThrows(V2PostQuantum.MissingPqPreKey::class.java) { V2Session.responder(b.ik, b.spk, b.opk, init.x3dh, other) }
    }

    @Test fun `only a correctly signed PQ pre-key is used`() {
        val idDir = Files.createTempDirectory("oshi-pq-id").toFile()
        val id = try {
            com.oshi.desktop.store.IdentityStore.loadOrCreate(KeyVault.open(File(idDir, KeyVault.FILE_NAME), InMemorySecretStore()))
        } finally { idDir.deleteRecursively() }
        val pq = V2PostQuantum.newOwnPreKey("pq-9")
        val sig = id.sign(V2PostQuantum.signedBytes(pq.keyId, pq.publicKey))
        val verify = { m: ByteArray, s: ByteArray -> DesktopIdentity.verify(m, s, id.signingPub) }
        assertNotNull(V2PostQuantum.verifiedPeerKey(pq.keyId, pq.publicKey, sig, verify))
        assertNull("another key id", V2PostQuantum.verifiedPeerKey("pq-other", pq.publicKey, sig, verify))
        val otherKey = V2PostQuantum.newOwnPreKey("pq-9").publicKey
        assertNull("another key", V2PostQuantum.verifiedPeerKey(pq.keyId, otherKey, sig, verify))
        assertNull("a bare signature over the key", V2PostQuantum.verifiedPeerKey(pq.keyId, pq.publicKey, id.sign(pq.publicKey), verify))
        assertNull("wrong length", V2PostQuantum.verifiedPeerKey(pq.keyId, pq.publicKey.copyOf(100), sig, verify))
        assertNull("absent", V2PostQuantum.verifiedPeerKey(null, null, null, verify))
    }

    @Test fun `wire and persisted headers keep both PQ fields, and old ones read as classical`() {
        val a = OSHICryptoV2.generateX25519(); val b = Bob()
        val x = V2Session.initiator(a, b.bundle()).x3dh
        val env = DesktopEnvelope(msgId = "m", from = "f", to = "t", x3dh = x, header = ByteArray(40), ciphertext = ByteArray(16), ts = 1)
        val back = DesktopEnvelope.fromJson(JSONObject(String(env.toWireBytes())))
        assertEquals(x.pqPreKeyId, back.x3dh!!.pqPreKeyId)
        assertArrayEquals(x.pqCiphertext, back.x3dh!!.pqCiphertext)

        val old = JSONObject(String(env.toWireBytes())).also { it.getJSONObject("x3dh").remove("pqCiphertext"); it.getJSONObject("x3dh").remove("pqPreKeyId") }
        assertFalse(DesktopEnvelope.fromJson(old).x3dh!!.isHybrid)
        val nul = JSONObject(String(env.toWireBytes())).also { it.getJSONObject("x3dh").put("pqCiphertext", JSONObject.NULL) }
        assertFalse(DesktopEnvelope.fromJson(nul).x3dh!!.isHybrid)

        val dir = Files.createTempDirectory("oshi-pq-ss").toFile()
        try {
            val vault = KeyVault.open(File(dir, KeyVault.FILE_NAME), InMemorySecretStore())
            val store = SessionStore(vault)
            val init = V2Session.initiator(a, b.bundle())
            store.save(SessionStore.Record("peer", SessionStore.Role.INITIATOR, init.state, b.ik.pub, null, init.x3dh), null)
            val loaded = store.load("peer", null)!!.pendingInitiatorHeader!!
            assertEquals(init.x3dh.pqPreKeyId, loaded.pqPreKeyId)
            assertArrayEquals(init.x3dh.pqCiphertext, loaded.pqCiphertext)
        } finally { dir.deleteRecursively() }
    }

    @Test fun `the PQ pre-key lives and dies with its signed pre-key generation`() {
        val dir = Files.createTempDirectory("oshi-pq-pk").toFile()
        try {
            val vault = KeyVault.open(File(dir, KeyVault.FILE_NAME), InMemorySecretStore())
            val store = PrekeyStore(vault)
            val first = store.currentPqPreKey()
            assertEquals("stable across calls", first, store.currentPqPreKey())
            assertArrayEquals("public half re-derives from the seed", PostQuantumKEM.publicKey(first.seed), first.publicKey)
            assertEquals(first, store.pqPreKey(first.keyId))
            assertNull(store.pqPreKey("someone-else"))
            assertFalse(store.pqAnnounced())
            store.markPublished()
            assertTrue(store.pqAnnounced())
            assertEquals("survives a reopen", first, PrekeyStore(vault).currentPqPreKey())

            store.rotateSignedPreKey()
            assertNull("dropped with the old SPK", store.pqPreKey(first.keyId))
            val second = store.currentPqPreKey()
            assertFalse(second.keyId == first.keyId)
            assertFalse("a new generation must be announced again", store.pqAnnounced())
        } finally { dir.deleteRecursively() }
    }
}
