package com.oshi.desktop.mesh

import com.oshi.messenger.network.v2.OSHICryptoV2
import java.util.Base64
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * __MESH_LINK_BINDING_2026_12_07__ The shared vectors of MESH_LINK_BINDING_SPEC v1,
 * byte for byte as in `~/oshi-wt/MESH_LINK_BINDING_VECTORS.json` (written first by the
 * Android side; iOS pins the same numbers). Change one platform, change all three.
 */
class MeshLinkAuthTest {

    private val alicePriv = ByteArray(32) { (it + 1).toByte() }
    private val bobPriv = ByteArray(32) { (it + 0x21).toByte() }
    private val alice = b64(OSHICryptoV2.x25519PubFromPriv(alicePriv))
    private val bob = b64(OSHICryptoV2.x25519PubFromPriv(bobPriv))
    private val nonce = ByteArray(32) { 0xAA.toByte() }

    private fun b64(b: ByteArray) = Base64.getEncoder().encodeToString(b)
    private fun k() = OSHICryptoV2.dh(alicePriv, Base64.getDecoder().decode(bob))

    @Test
    fun `keys and shared secret`() {
        assertEquals("B6N8vBQgk8i3VdwbEOhstCY3StFqqFPtC9/AsrhtHHw=", alice)
        assertEquals("WGmv9FBUlzLLqu1eXfmzCm2jHLDldCutWtShp2jxpns=", bob)
        assertEquals("a84dc7c3c8f058b1b2dc4cd1e9b5dc0a7987f88b6a9564cde3391fc421159e77",
            k().joinToString("") { "%02x".format(it) })
        assertTrue(OSHICryptoV2.dh(bobPriv, Base64.getDecoder().decode(alice)).contentEquals(k()))
        assertEquals("qqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqo=", b64(nonce))
        assertEquals("gzeS62f1CsYCPG8J5WWRo9pX11FLvwH5skiXQXrv02M=", b64(MeshPeerAuthTag.tag(k(), nonce)))
    }

    @Test
    fun `am vectors`() {
        assertEquals(
            "OSHI-ACK1|m-0001|WGmv9FBUlzLLqu1eXfmzCm2jHLDldCutWtShp2jxpns=|B6N8vBQgk8i3VdwbEOhstCY3StFqqFPtC9/AsrhtHHw=",
            MeshLinkAuth.ackInput("m-0001", bob, alice),
        )
        assertEquals("VC2hNeneipGHd4II7EnoBM/zUvP4EtmjRMNbJyXzdaw=", MeshLinkAuth.ackMac(k(), "m-0001", bob, alice))
        assertEquals("TbiXpcTn+0YFpdwyEEGNRYTh6itZrQ6DBgnRoWIp0mU=", MeshLinkAuth.ackMac(k(), "m-0001", alice, bob))
        assertTrue(MeshLinkAuth.verifyAckMac("VC2hNeneipGHd4II7EnoBM/zUvP4EtmjRMNbJyXzdaw=", k(), "m-0001", bob, alice))
        // Key spelling on the wire (url-safe, unpadded) does not change the MAC input.
        val bobUrl = bob.replace('+', '-').replace('/', '_').trimEnd('=')
        assertTrue(MeshLinkAuth.verifyAckMac("VC2hNeneipGHd4II7EnoBM/zUvP4EtmjRMNbJyXzdaw=", k(), "m-0001", bobUrl, alice))
        assertFalse(MeshLinkAuth.verifyAckMac("VC2hNeneipGHd4II7EnoBM/zUvP4EtmjRMNbJyXzdaw=", k(), "m-0002", bob, alice))
        assertFalse("roles are not symmetric", MeshLinkAuth.verifyAckMac("VC2hNeneipGHd4II7EnoBM/zUvP4EtmjRMNbJyXzdaw=", k(), "m-0001", alice, bob))
        assertFalse(MeshLinkAuth.verifyAckMac(null, k(), "m-0001", bob, alice))
        assertFalse(MeshLinkAuth.verifyAckMac("not base64!!", k(), "m-0001", bob, alice))
    }

    @Test
    fun `tag2 vectors`() {
        assertEquals(
            "OSHI-PC2|qqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqo=|B6N8vBQgk8i3VdwbEOhstCY3StFqqFPtC9/AsrhtHHw=|WGmv9FBUlzLLqu1eXfmzCm2jHLDldCutWtShp2jxpns=|192.168.1.20:5555|192.168.1.10:49152",
            MeshLinkAuth.tag2Input(b64(nonce), alice, bob, "192.168.1.20:5555", "192.168.1.10:49152"),
        )
        val t2 = MeshLinkAuth.tag2(k(), nonce, alice, bob, "192.168.1.20:5555", "192.168.1.10:49152")
        assertEquals("bYtOZPsc7cEpqv403U4pVlw52uw5t+3RMYawFK6d21U=", t2)
        // Alice (challenger) checks with her own view: local .10:49152, remote .20:5555.
        assertTrue(MeshLinkAuth.verifyTag2(t2, k(), nonce, alice, bob, "192.168.1.10:49152", "192.168.1.20:5555"))
    }

    @Test
    fun `tag2 through a relay does not verify`() {
        val bobTag2 = MeshLinkAuth.tag2(k(), nonce, alice, bob, "192.168.1.20:5555", "192.168.1.99:40000")
        assertEquals("aL7+yNylOFIGdBJZsQ5FcIQYky1Qot9nw8+1EawXTQg=", bobTag2)
        val aliceExpects = MeshLinkAuth.tag2(k(), nonce, alice, bob, "192.168.1.99:5555", "192.168.1.10:49152")
        assertEquals("K7UNe53lAM0++c8+1039CuxiRdGnwlwBIz8WRfQCPCE=", aliceExpects)
        assertNotEquals(bobTag2, aliceExpects)
        assertFalse(MeshLinkAuth.verifyTag2(bobTag2, k(), nonce, alice, bob, "192.168.1.10:49152", "192.168.1.99:5555"))
    }

    @Test
    fun `endpoint normalization`() {
        assertEquals("192.168.1.20", MeshLinkAuth.normalizeHost("192.168.1.20"))
        assertEquals("192.168.1.20", MeshLinkAuth.normalizeHost("::ffff:192.168.1.20"))
        assertEquals("fe80::1", MeshLinkAuth.normalizeHost("[FE80::1%en0]"))
        assertEquals("fe80::1", MeshLinkAuth.normalizeHost("fe80:0:0:0:0:0:0:1%wlan0"))
        assertEquals("2001:db8::1:0:0:1", MeshLinkAuth.normalizeHost("2001:db8:0:0:1:0:0:1"))
        assertEquals("::1", MeshLinkAuth.normalizeHost("0:0:0:0:0:0:0:1"))
        assertEquals("::", MeshLinkAuth.normalizeHost("::"))
        assertEquals("2001:db8:0:1:1:1:1:1", MeshLinkAuth.normalizeHost("2001:db8:0:1:1:1:1:1"))
        // From a raw IPv4-mapped 16-byte address (the JVM folds the textual form itself).
        val mapped = ByteArray(16).also { it[10] = -1; it[11] = -1; it[12] = 192.toByte(); it[13] = 168.toByte(); it[14] = 1; it[15] = 20 }
        assertEquals("192.168.1.20", MeshLinkAuth.normalizeIp(mapped))
        assertEquals("fe80::1:5555", MeshLinkAuth.endpoint(java.net.Inet6Address.getByAddress(null, java.net.InetAddress.getByName("fe80::1").address, 5), 5555))
        assertNull(MeshLinkAuth.endpoint(null, 1))
    }

    // ── MeshIdentityBindings rules for Part B ────────────────────────────────

    private class Fixture {
        val verified = HashSet<String>()
        val bound = HashSet<String>()
        val b = MeshIdentityBindings<String>(
            normalize = { it }, everVerified = { it in verified }, recordVerified = { verified.add(it) },
            newNonce = { ByteArray(32) { 7 } }, everEndpointBound = { it in bound }, recordEndpointBound = { bound.add(it) },
        )
        fun proveOn(conn: String, key: String, t2: MeshIdentityBindings.Tag2): MeshIdentityBindings.ProofResult<String> {
            val c = b.claim(conn, key, "", "", 0) as MeshIdentityBindings.ClaimResult.Challenge
            return b.prove(conn, key, c.nonce, tagValid = { true }, tag2 = { t2 })
        }
    }

    @Test
    fun `valid tag2 is endpoint-bound, invalid is verified-unbound`() {
        val f = Fixture()
        assertTrue(f.proveOn("c1", "K", MeshIdentityBindings.Tag2.INVALID) is MeshIdentityBindings.ProofResult.Verified)
        assertEquals(MeshIdentityBindings.Trust.VERIFIED_UNBOUND, f.b.target("K")?.trust)
        assertTrue("still a proof of possession", f.b.isVerified("K"))
        // The real, endpoint-bound link displaces the unbound one.
        val r = f.proveOn("c2", "K", MeshIdentityBindings.Tag2.VALID) as MeshIdentityBindings.ProofResult.Verified
        assertEquals("c1", r.displaced)
        assertEquals("c2", f.b.target("K")?.conn)
        assertTrue(f.b.target("K")!!.endpointBound)
    }

    @Test
    fun `an unbound proof never displaces a verified link`() {
        val f = Fixture()
        f.proveOn("real", "K", MeshIdentityBindings.Tag2.ABSENT)
        assertTrue(f.proveOn("relay", "K", MeshIdentityBindings.Tag2.INVALID) is MeshIdentityBindings.ProofResult.Rejected)
        assertEquals("real", f.b.target("K")?.conn)
    }

    @Test
    fun `once endpoint-bound, a later proof without tag2 is unbound at best`() {
        val f = Fixture()
        f.proveOn("c1", "K", MeshIdentityBindings.Tag2.VALID)
        f.b.removeConnection("c1")
        f.proveOn("c2", "K", MeshIdentityBindings.Tag2.ABSENT)
        assertEquals(MeshIdentityBindings.Trust.VERIFIED_UNBOUND, f.b.target("K")?.trust)
        // And with an endpoint-bound link alive, it cannot take its place.
        f.proveOn("c3", "K", MeshIdentityBindings.Tag2.VALID)
        assertTrue(f.proveOn("c4", "K", MeshIdentityBindings.Tag2.ABSENT) is MeshIdentityBindings.ProofResult.Rejected)
        assertEquals("c3", f.b.target("K")?.conn)
    }

    @Test
    fun `an old client without tag2 is verified as before`() {
        val f = Fixture()
        f.proveOn("c1", "K", MeshIdentityBindings.Tag2.ABSENT)
        assertEquals(MeshIdentityBindings.Trust.VERIFIED, f.b.target("K")?.trust)
        assertFalse(f.b.target("K")!!.endpointBound)
    }

    @Test
    fun `am rides the frame additively and survives a relay`() {
        val m = MeshMessage("f1", "MESH_ACK", bob, "Bob", alice, "m-0001", 1.0, 0, 5, listOf(bob), "desktop",
            am = "VC2hNeneipGHd4II7EnoBM/zUvP4EtmjRMNbJyXzdaw=")
        val json = org.json.JSONObject(String(m.toWireBytes()))
        assertEquals("VC2hNeneipGHd4II7EnoBM/zUvP4EtmjRMNbJyXzdaw=", json.getString("am"))
        assertEquals("m-0001", json.getString("payload"))
        val back = MeshMessage.parse(m.relayedBy("relay").toWireBytes())!!
        assertEquals(m.am, back.am)
        val plain = m.copy(am = null)
        assertFalse(org.json.JSONObject(String(plain.toWireBytes())).has("am"))
        assertNull(MeshMessage.parse(plain.toWireBytes())!!.am)
    }
}
