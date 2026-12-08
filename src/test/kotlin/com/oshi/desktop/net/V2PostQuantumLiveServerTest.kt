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
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * __V2_PQ_ROLLOUT_2026_12_07__ The post-quantum X3DH against the REAL server (OSHI_SERVER, default
 * https://oshi-messenger.com) once `ServerPatches/v2_pq_prekey_2026_12_05` is deployed.
 *
 * Opt-in: runs only with `OSHI_PQ_LIVE=1`. Every identity it creates is throwaway (fresh keys in
 * a temp dir) and is erased with `DELETE /v2/account` in [tearDown], whatever the outcome.
 *
 * It checks the WIRE as the server stores and serves it, not only delivery:
 *  1. a current client's bundle comes back from the server with its signed `pqPreKey`;
 *  2. client → current client: the first envelope carries `pqPreKeyId` + a 1120-byte
 *     `pqCiphertext`, and the responder opens it (and answers);
 *  3. an OLD client (bundle published without `pqPreKey`, the exact body pre-PQ builds send) gets
 *     the byte-identical classical reply from the server, `pqPreKey: null` on fetch, and a classical
 *     first message it opens.
 */
class V2PostQuantumLiveServerTest {

    private val live = System.getenv("OSHI_PQ_LIVE") == "1"
    private val dir: File = Files.createTempDirectory("oshi-pq-live").toFile()
    private val clients = mutableListOf<Client>()

    @After
    fun tearDown() {
        for (c in clients) {
            val r = V2AccountClient(c.http).deleteAccount()
            println("PQ-LIVE cleanup ${c.address.take(10)}… -> ${r.getOrNull() ?: r.exceptionOrNull()}")
        }
        dir.deleteRecursively()
    }

    private inner class Client(name: String) {
        val home = File(dir, name).apply { mkdirs() }
        val vault = KeyVault.open(File(home, KeyVault.FILE_NAME), InMemorySecretStore())
        val identity: DesktopIdentity = IdentityStore.loadOrCreate(vault)
        val prekeys = PrekeyStore(vault)
        val sessions = SessionStore(vault)
        val http = V2Http(DesktopV2Signer(identity), V2Http.defaultBaseUrl(), ohttp = { null }, cover = { false })
        val keys = V2KeysClient(http, identity, prekeys)
        val messages = V2MessagesClient(http)
        val config = V2ConfigGate(baseUrl = http.baseUrl)
        val state = RouterState(File(home, RouterState.FILE_NAME))
        val router = V2Router(identity, config, keys, messages, sessions, prekeys, state, log = { println("[$name] $it") })
        val inbox = mutableListOf<V2Inbound>()
        init { router.onMessage = { inbox.add(it) }; config.refresh(identity.userKey); clients.add(this) }
        val address: String get() = identity.userKey

        /** What a pre-PQ build sends: the same bundle body with no `pqPreKey` and the old caps. */
        fun publishAsOldClient(): Pair<Int, String> {
            val spk = prekeys.currentSignedPreKey()
            val b64 = { b: ByteArray -> Base64.getEncoder().encodeToString(b) }
            val body = JSONObject()
                .put("userKey", address).put("identityKey", address).put("signingKey", b64(identity.signingPub))
                .put("signedPreKey", JSONObject().put("keyId", spk.keyId).put("key", b64(spk.pair.pub)).put("signature", b64(identity.sign(spk.pair.pub))))
                .put("oneTimePreKeys", JSONArray().apply {
                    for ((id, pub) in prekeys.generateOneTimePreKeys(5)) put(JSONObject().put("keyId", id).put("key", b64(pub)))
                })
                .put("caps", V2ConfigGate.MY_CAPS and V2PostQuantum.CAP_PQ_X3DH.inv())
            val r = http.postJson("/v2/keys/publish", body.toString().toByteArray())
            return r.code to r.body
        }
    }

    /** The raw `x3dh` of the first envelope waiting for [to], as the server stores it (pull without ack). */
    private fun peekFirstX3dh(to: Client): JSONObject? {
        val r = to.http.get("/v2/messages/${DesktopV2Signer.encodeIdentity(to.address)}", query = "after=0")
        assertTrue("pull ${r.code}: ${r.body.take(200)}", r.code in 200..299)
        val arr = JSONObject(r.body).optJSONArray("messages") ?: JSONArray()
        for (i in 0 until arr.length()) arr.getJSONObject(i).optJSONObject("x3dh")?.let { return it }
        println("PQ-LIVE pull body (no x3dh found): ${r.body.take(400)}")
        return null
    }

    @Test
    fun `hybrid session on the real server, then a classical old client`() {
        assumeTrue("set OSHI_PQ_LIVE=1 to run against the real server", live)
        assertTrue(V2PostQuantum.ENABLED)

        val alice = Client("alice"); val bob = Client("bob")
        assertTrue("bob publishes", bob.router.publishBundleIfNeeded())
        assertTrue("alice publishes", alice.router.publishBundleIfNeeded())

        // 1. The server stores and serves the signed PQ pre-key (fetch pops one of bob's OPKs: throwaway).
        val fetched = alice.keys.fetchBundle(bob.address)
        assertNotNull("bundle fetch", fetched); fetched!!
        assertNotNull("server must serve bob's verified pqPreKey", fetched.pqPreKey)
        assertEquals(bob.prekeys.currentPqPreKey().keyId, fetched.pqPreKey!!.keyId)
        println("PQ-LIVE 1 OK: bundle served with pqPreKey ${fetched.pqPreKey!!.keyId.take(8)}…, ${fetched.pqPreKey!!.publicKey.size} B")

        // 2. Hybrid first message through the real relay.
        assertTrue(alice.router.sendText(bob.address, "hello post-quantum (live)".toByteArray()))
        val x = peekFirstX3dh(bob)
        assertNotNull("first envelope carries x3dh", x); x!!
        assertEquals(bob.prekeys.currentPqPreKey().keyId, x.getString("pqPreKeyId"))
        assertEquals(V2PostQuantum.CIPHERTEXT_BYTES, Base64.getDecoder().decode(x.getString("pqCiphertext")).size)
        assertTrue(bob.router.poll() >= 1)
        assertEquals("hello post-quantum (live)", bob.inbox.single().text)
        assertTrue(bob.router.sendText(alice.address, "reply (live)".toByteArray()))
        assertTrue(alice.router.poll() >= 1)
        assertEquals("reply (live)", alice.inbox.single().text)
        println("PQ-LIVE 2 OK: hybrid first message (pqPreKeyId + 1120 B pqCiphertext) opened, reply opened")

        // 3. An old client: publishes the pre-PQ body; the server's reply is the old shape exactly.
        val carol = Client("carol")
        val (code, body) = carol.publishAsOldClient()
        assertEquals(200, code)
        val reply = JSONObject(body)
        assertEquals("byte-identical reply for a client that sends no pqPreKey", setOf("ok", "remaining"), reply.keySet())
        val raw = carol.http.get("/v2/keys/${DesktopV2Signer.encodeIdentity(carol.address)}")
        assertEquals(200, raw.code)
        val rawJson = JSONObject(raw.body)
        assertTrue("fetch carries the field", rawJson.has("pqPreKey"))
        assertTrue("…as null for an old bundle", rawJson.isNull("pqPreKey"))
        assertNull(alice.keys.fetchBundle(carol.address)!!.pqPreKey)
        assertTrue(alice.router.sendText(carol.address, "classic (live)".toByteArray()))
        val cx = peekFirstX3dh(carol)
        assertNotNull(cx); cx!!
        assertFalse("no PQ field toward an old client", cx.has("pqCiphertext"))
        assertFalse(cx.has("pqPreKeyId"))
        assertTrue(carol.router.poll() >= 1)
        assertEquals("classic (live)", carol.inbox.single().text)
        println("PQ-LIVE 3 OK: old-client publish reply ${reply}, fetch pqPreKey=null, classical first message opened")
    }
}
