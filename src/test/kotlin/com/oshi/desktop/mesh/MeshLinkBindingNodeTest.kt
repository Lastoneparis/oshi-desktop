package com.oshi.desktop.mesh

import com.oshi.messenger.network.v2.OSHICryptoV2
import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.Base64
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * __MESH_LINK_BINDING_2026_12_07__ Relay attack, over real loopback sockets: M sits
 * between A and B and forwards frames verbatim, so B's genuine answer to A's challenge
 * reaches A through M. Part B makes that link VERIFIED-UNBOUND (tag2 is over B's socket,
 * not A's); Part A makes an ACK forged by M worthless while B's own ACK, forwarded by
 * M, still counts — a relay can deliver or drop, never fake delivery.
 */
class MeshLinkBindingNodeTest {

    private val nodes = mutableListOf<MeshNode>()
    private val closers = mutableListOf<AutoCloseable>()

    @After
    fun tearDown() {
        nodes.forEach { it.stop() }
        closers.forEach { runCatching { it.close() } }
    }

    private fun node(name: String, key: String, graceMs: Long = 600) =
        TestMeshKeys.node(key, name, graceMs).also { nodes.add(it); it.start(enableDiscovery = false) }

    /** M: accepts one socket, dials [targetPort], pumps frames both ways, can inject toward the dialler. */
    private inner class FrameRelay(targetPort: Int) {
        val server = ServerSocket(0).also { closers += it }
        val port get() = server.localPort
        @Volatile var toDialler: DataOutputStream? = null
        private val ready = CountDownLatch(1)

        init {
            Thread({
                val a = server.accept().also { closers += it }
                val b = Socket().also { it.connect(InetSocketAddress("127.0.0.1", targetPort), 5_000); closers += it }
                val outA = DataOutputStream(a.getOutputStream())
                val outB = DataOutputStream(b.getOutputStream())
                toDialler = outA
                ready.countDown()
                pump(DataInputStream(a.getInputStream()), outB)
                pump(DataInputStream(b.getInputStream()), outA)
            }, "relay-accept").apply { isDaemon = true; start() }
        }

        private fun pump(input: DataInputStream, out: DataOutputStream) {
            Thread({
                runCatching { while (true) { val f = MeshFraming.readFrame(input); synchronized(out) { MeshFraming.writeFrame(out, f) } } }
            }, "relay-pump").apply { isDaemon = true; start() }
        }

        fun inject(frame: ByteArray) {
            assertTrue(ready.await(5, TimeUnit.SECONDS))
            val out = toDialler!!
            synchronized(out) { MeshFraming.writeFrame(out, frame) }
        }
    }

    private fun ackFrame(from: String, to: String, messageId: String, am: String?) =
        MeshMessage("ack-" + messageId + "-" + System.nanoTime(), "MESH_ACK", from, "B", to, messageId,
            System.currentTimeMillis().toDouble(), 0, 5, listOf(from), "android", am = am).toWireBytes()

    @Test
    fun `a direct link is endpoint-bound and its authenticated ack counts`() {
        val kA = TestMeshKeys.newKey(); val kB = TestMeshKeys.newKey()
        val a = node("A", kA); val b = node("B", kB)
        val acks = Collections.synchronizedList(mutableListOf<String>())
        val got = CountDownLatch(1)
        a.onDeliveryAck = { id, from -> acks += id; assertEquals(kB, from); got.countDown() }
        a.connectToPeer("127.0.0.1", b.listenPort, kB)
        waitUntil("binding") { a.isVerified(kB) && b.isVerified(kA) }
        assertTrue(a.isEndpointBound(kB)); assertTrue(b.isEndpointBound(kA))
        assertEquals(MeshIdentityBindings.Trust.VERIFIED, a.trustOf(kB))
        assertTrue(b.sendDeliveryAck(kA, "m-0001"))
        assertTrue(got.await(5, TimeUnit.SECONDS))
        assertEquals(listOf("m-0001"), acks.toList())
    }

    @Test
    fun `relay - tag2 fails, a forged ack is rejected, the real peer's forwarded ack is accepted`() {
        val kA = TestMeshKeys.newKey(); val kB = TestMeshKeys.newKey()
        val a = node("A", kA); val b = node("B", kB)
        val m = FrameRelay(b.listenPort)
        val acks = Collections.synchronizedList(mutableListOf<String>())
        val genuine = CountDownLatch(1)
        a.onDeliveryAck = { id, _ -> acks += id; if (id == "real") genuine.countDown() }

        a.connectToPeer("127.0.0.1", m.port, kB)
        waitUntil("A binds B through M") { a.isConnectedTo(kB) }
        assertEquals("Part B: the proof is not for A's socket", MeshIdentityBindings.Trust.VERIFIED_UNBOUND, a.trustOf(kB))
        assertFalse(a.isEndpointBound(kB))
        waitUntil("B binds A through M") { b.isConnectedTo(kA) }
        assertEquals(MeshIdentityBindings.Trust.VERIFIED_UNBOUND, b.trustOf(kA))

        // M forges B's ack: no "am", a random "am", and an "am" under M's own key.
        val kM = TestMeshKeys.newKey()
        val mSecret = OSHICryptoV2.dh(TestMeshKeys.privateOf(kM), Base64.getDecoder().decode(kA))
        m.inject(ackFrame(kB, kA, "forged-1", null))
        m.inject(ackFrame(kB, kA, "forged-2", Base64.getEncoder().encodeToString(ByteArray(32) { 9 })))
        m.inject(ackFrame(kB, kA, "forged-3", MeshLinkAuth.ackMac(mSecret, "forged-3", kB, kA)))
        // The real B acks; M forwards it faithfully.
        assertTrue(b.sendDeliveryAck(kA, "real"))
        assertTrue(genuine.await(5, TimeUnit.SECONDS))
        Thread.sleep(200)
        assertEquals("only the genuine ack counts", listOf("real"), acks.toList())
    }

    @Test
    fun `an old peer without tag2 or am still connects, and its ack does not count`() {
        val kOld = TestMeshKeys.newKey()
        val kB = TestMeshKeys.newKey()
        val b = node("B", kB)
        val acks = Collections.synchronizedList(mutableListOf<String>())
        val counted = CountDownLatch(1)
        b.onDeliveryAck = { id, _ -> acks += id; counted.countDown() }

        val s = Socket().also { it.connect(InetSocketAddress("127.0.0.1", b.listenPort), 5_000); closers += it }
        val out = DataOutputStream(s.getOutputStream())
        val input = DataInputStream(s.getInputStream())
        fun frame(type: String, payload: String, am: String? = null, to: String = "") = MeshMessage(
            "o-" + System.nanoTime(), type, kOld, "Old", to, payload, 0.0, 0, 5, emptyList(), "android", am = am,
        ).toWireBytes()
        MeshFraming.writeFrame(out, frame("IDENTITY_EXCHANGE", JSONObject().put("publicKey", kOld).toString()))
        s.soTimeout = 5_000
        var challenge: MeshMessage? = null
        while (challenge == null) {
            val f = MeshMessage.parse(MeshFraming.readFrame(input))
            if (f?.type == "PEER_CHALLENGE") challenge = f
        }
        val nonce = Base64.getDecoder().decode(JSONObject(challenge.payload).getString("nonce"))
        val secret = OSHICryptoV2.dh(TestMeshKeys.privateOf(kOld), Base64.getDecoder().decode(kB))
        // The pre-spec answer: nonce + tag, no tag2.
        MeshFraming.writeFrame(out, frame("PEER_CHALLENGE_RESPONSE",
            JSONObject().put("nonce", Base64.getEncoder().encodeToString(nonce))
                .put("tag", Base64.getEncoder().encodeToString(MeshPeerAuthTag.tag(secret, nonce))).toString(), to = kB))
        Thread({ runCatching { while (true) MeshFraming.readFrame(input) } }, "old-rx").apply { isDaemon = true; start() }
        waitUntil("old peer verified as before") { b.isVerified(kOld) }
        assertEquals(MeshIdentityBindings.Trust.VERIFIED, b.trustOf(kOld))
        assertFalse(b.isEndpointBound(kOld))

        MeshFraming.writeFrame(out, frame("MESH_ACK", "old-ack", to = kB))
        Thread.sleep(300)
        assertTrue("an ack without am never counts", acks.isEmpty())
        // The same peer once updated (valid am) is counted.
        MeshFraming.writeFrame(out, frame("MESH_ACK", "new-ack", am = MeshLinkAuth.ackMac(secret, "new-ack", kOld, kB), to = kB))
        assertTrue(counted.await(5, TimeUnit.SECONDS))
        assertEquals(listOf("new-ack"), acks.toList())
    }

    @Test
    fun `a key that was endpoint-bound before is unbound at best on a link without tag2`() {
        val kA = TestMeshKeys.newKey(); val kB = TestMeshKeys.newKey()
        val a = node("A", kA); val b = node("B", kB)
        a.connectToPeer("127.0.0.1", b.listenPort, kB)
        waitUntil("bound") { b.isEndpointBound(kA) }
        a.stop()
        waitUntil("gone") { !b.isConnectedTo(kA) }

        // Someone holding A's key answers without tag2 (an old build, or a stripped answer).
        val s = Socket().also { it.connect(InetSocketAddress("127.0.0.1", b.listenPort), 5_000); closers += it }
        val out = DataOutputStream(s.getOutputStream()); val input = DataInputStream(s.getInputStream())
        MeshFraming.writeFrame(out, MeshMessage("i-1", "IDENTITY_EXCHANGE", kA, "A", "", "{}", 0.0, 0, 1, emptyList(), "android").toWireBytes())
        s.soTimeout = 5_000
        var ch: MeshMessage? = null
        while (ch == null) { val f = MeshMessage.parse(MeshFraming.readFrame(input)); if (f?.type == "PEER_CHALLENGE") ch = f }
        val nonce = Base64.getDecoder().decode(JSONObject(ch.payload).getString("nonce"))
        val secret = OSHICryptoV2.dh(TestMeshKeys.privateOf(kA), Base64.getDecoder().decode(kB))
        MeshFraming.writeFrame(out, MeshMessage("r-1", "PEER_CHALLENGE_RESPONSE", kA, "A", kB,
            JSONObject().put("nonce", Base64.getEncoder().encodeToString(nonce))
                .put("tag", Base64.getEncoder().encodeToString(MeshPeerAuthTag.tag(secret, nonce))).toString(),
            0.0, 0, 1, emptyList(), "android").toWireBytes())
        Thread({ runCatching { while (true) MeshFraming.readFrame(input) } }, "rx").apply { isDaemon = true; start() }
        waitUntil("bound again") { b.isConnectedTo(kA) }
        assertEquals(MeshIdentityBindings.Trust.VERIFIED_UNBOUND, b.trustOf(kA))
    }

    private fun waitUntil(message: String, timeoutMs: Long = 10_000, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (condition()) return
            Thread.sleep(25)
        }
        throw AssertionError("$message (waited ${timeoutMs}ms)")
    }
}
