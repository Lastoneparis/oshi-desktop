package com.oshi.desktop.mesh

import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * __MESH_IDENTITY_BINDING_2026_12_07__ Researcher report: "Unauthenticated
 * peer-key→connection binding enables contact eclipse / routing-MITM on the
 * cross-platform mesh". Desktop ≤ 1.6.9 had it too: `handleIdentityExchange`
 * registered `connections[key]`, the one-hop route and the peer on the claim alone,
 * and flushed held messages to it.
 *
 * Driven over real loopback sockets, the attacker being a raw socket that writes the
 * researcher's frame and cannot answer the challenge.
 */
class MeshIdentityBindingNodeTest {

    private val nodes = mutableListOf<MeshNode>()
    private val sockets = mutableListOf<Socket>()

    @After
    fun tearDown() {
        nodes.forEach { it.stop() }
        sockets.forEach { runCatching { it.close() } }
    }

    private fun node(name: String, key: String, graceMs: Long = 600) =
        TestMeshKeys.node(key, name, graceMs).also { nodes.add(it); it.start(enableDiscovery = false) }

    private fun attackerFrame(victimKey: String) =
        """{"id":"att-0001","type":"IDENTITY_EXCHANGE","senderPublicKey":"$victimKey","senderName":"Alice","recipientPublicKey":"","payload":"","timestamp":0,"hopCount":0,"maxHops":50,"seenBy":[],"platform":"android"}"""
            .toByteArray()

    /** Connect a raw socket to [target], write [frames], and keep reading so nothing blocks. */
    private fun rawAttacker(target: MeshNode, vararg frames: ByteArray): Socket {
        val s = Socket()
        s.connect(InetSocketAddress("127.0.0.1", target.listenPort), 5_000)
        sockets += s
        val out = DataOutputStream(s.getOutputStream())
        frames.forEach { MeshFraming.writeFrame(out, it) }
        Thread({
            val input = DataInputStream(s.getInputStream())
            runCatching { while (true) MeshFraming.readFrame(input) }
        }, "attacker-rx").apply { isDaemon = true; start() }
        return s
    }

    @Test
    fun `the attacker frame alone gives the attacker no route`() {
        val alice = TestMeshKeys.newKey()
        val b = node("B", TestMeshKeys.newKey())
        rawAttacker(b, attackerFrame(alice))
        Thread.sleep(300)
        assertFalse("a claim must not bind (R1)", b.isConnectedTo(alice))
        assertTrue(b.routes()[alice] == null)
        assertFalse("nothing to send to", b.sendMessage(alice, "for Alice"))
    }

    @Test
    fun `a legitimate peer is bound after proving, and verified`() {
        val kA = TestMeshKeys.newKey()
        val kB = TestMeshKeys.newKey()
        val a = node("A", kA)
        val b = node("B", kB)
        a.connectToPeer("127.0.0.1", b.listenPort, kB)
        waitUntil("no binding") { a.isConnectedTo(kB) && b.isConnectedTo(kA) }
        assertTrue(a.isVerified(kB))
        assertTrue(b.isVerified(kA))
        assertEquals(1, b.routes()[kA]?.hopCount)
    }

    @Test
    fun `a verified binding is not stolen by a later claim`() {
        val kA = TestMeshKeys.newKey()
        val kB = TestMeshKeys.newKey()
        val a = node("A", kA)
        val b = node("B", kB)
        val got = CountDownLatch(1)
        a.onMessage = { if (it.payload == "still Alice") got.countDown() }
        a.connectToPeer("127.0.0.1", b.listenPort, kB)
        waitUntil("no binding") { b.isVerified(kA) }

        // The attacker claims Alice's key on its own connection and never answers.
        rawAttacker(b, attackerFrame(kA))
        Thread.sleep(1_200)   // past the (shortened) grace

        assertTrue("B still sends to the real Alice", b.sendMessage(kA, "still Alice"))
        assertTrue("message went to the impostor", got.await(5, TimeUnit.SECONDS))
        assertTrue(b.isVerified(kA))
    }

    @Test
    fun `a silent claim for a key that has proven itself is dropped, not granted legacy`() {
        val kA = TestMeshKeys.newKey()
        val kB = TestMeshKeys.newKey()
        val a = node("A", kA)
        val b = node("B", kB)
        a.connectToPeer("127.0.0.1", b.listenPort, kB)
        waitUntil("no binding") { b.isVerified(kA) }
        a.stop()
        waitUntil("A's link should be gone") { !b.isConnectedTo(kA) }

        rawAttacker(b, attackerFrame(kA))
        Thread.sleep(1_200)
        assertFalse("R4: no unverified binding for a key known to answer", b.isConnectedTo(kA))
        assertFalse(b.sendMessage(kA, "x"))
    }

    @Test
    fun `an old build that never answers gets a flagged legacy binding`() {
        // Desktop <= 1.6.9, iOS <= 1.0.43: never seen verified here, nothing bound.
        val oldPeer = TestMeshKeys.newKey()
        val b = node("B", TestMeshKeys.newKey())
        rawAttacker(b, attackerFrame(oldPeer))
        assertFalse(b.isConnectedTo(oldPeer))
        waitUntil("legacy binding after the grace") { b.isConnectedTo(oldPeer) }
        assertFalse("flagged unverified", b.isVerified(oldPeer))
    }

    @Test
    fun `a relayed identity binds nothing`() {
        val alice = TestMeshKeys.newKey()
        val b = node("B", TestMeshKeys.newKey())
        val relayed = String(attackerFrame(alice)).replace("\"hopCount\":0", "\"hopCount\":1").toByteArray()
        rawAttacker(b, relayed)
        Thread.sleep(1_200)
        assertFalse(b.isConnectedTo(alice))
    }

    @Test
    fun `challenge frames are rate limited per connection`() {
        val b = node("B", TestMeshKeys.newKey(), graceMs = 60_000)
        val frames = (1..50).map { i ->
            """{"id":"c-$i","type":"PEER_CHALLENGE","senderPublicKey":"${TestMeshKeys.newKey()}","senderName":"x","recipientPublicKey":"","payload":"{\"nonce\":\"AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=\"}","timestamp":0,"hopCount":0,"maxHops":1,"seenBy":[],"platform":"android"}""".toByteArray()
        }
        val s = Socket()
        s.connect(InetSocketAddress("127.0.0.1", b.listenPort), 5_000)
        sockets += s
        val out = DataOutputStream(s.getOutputStream())
        frames.forEach { MeshFraming.writeFrame(out, it) }
        var answers = 0
        val input = DataInputStream(s.getInputStream())
        s.soTimeout = 1_500
        runCatching { while (true) { val f = MeshMessage.parse(MeshFraming.readFrame(input)); if (f?.type == "PEER_CHALLENGE_RESPONSE") answers++ } }
        assertTrue("answered $answers challenges", answers in 1..MeshIdentityBindings.CONTROL_FRAME_BUDGET)
    }

    @Test
    fun `the tag is the phones' tag (cross-platform vector)`() {
        // Pinned in Android MeshPeerAuthTest and iOS MeshPeerAuthTests: DH secret → HMAC.
        val secret = hex("a84dc7c3c8f058b1b2dc4cd1e9b5dc0a7987f88b6a9564cde3391fc421159e77")
        val nonce = ByteArray(32) { 0xAB.toByte() }
        assertEquals(
            "d31d2641e11190fd13c4ae33c41eaad7356164f3dd4a602eb5cf36a9ade6ee1b",
            MeshPeerAuthTag.tag(secret, nonce).joinToString("") { "%02x".format(it) },
        )
    }

    private fun hex(s: String) = ByteArray(s.length / 2) { s.substring(it * 2, it * 2 + 2).toInt(16).toByte() }

    private fun waitUntil(message: String, timeoutMs: Long = 10_000, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (condition()) return
            Thread.sleep(25)
        }
        throw AssertionError("$message (waited ${timeoutMs}ms)")
    }
}
