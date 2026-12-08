package com.oshi.desktop

import com.oshi.messenger.network.v2.OSHICryptoV2
import com.oshi.messenger.network.v2.OSHIRatchetV2
import com.oshi.messenger.network.v2.V2PostQuantum
import com.oshi.messenger.network.v2.V2Session

import com.oshi.messenger.network.encryption.PostQuantumKEM
import com.oshi.messenger.network.v2.OSHICryptoV2.X25519Pair
import org.bouncycastle.crypto.params.Ed25519PrivateKeyParameters
import org.bouncycastle.crypto.params.Ed25519PublicKeyParameters
import org.bouncycastle.crypto.signers.Ed25519Signer
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.MessageDigest
import java.util.Base64

/**
 * __V2_PQ_VECTORS_2026_12_05__ Byte-exact cross-platform vectors for the V2 post-quantum X3DH
 * (spec ServerVPS/v2/PQ_X3DH.md). The SAME file is checked by Android (this test), desktop
 * (`V2PqVectorDesktopTest`) and iOS (`V2PostQuantumVectorTests`):
 * canonical copy `ServerVPS/v2/vectors/v2_pq_x3dh_v1.json`.
 *
 * Every input is fixed; the only random parts (the X-Wing encapsulation and Alice's first ratchet
 * key) were drawn once and are frozen in the file, so each platform checks, byte for byte:
 * the PQ pre-key public half from its seed, the domain-separated signed bytes, the signature,
 * the X3DH DH list, the classical and hybrid roots, the decapsulated secret, and that a real
 * first message opens as the responder.
 *
 * The generator lives in the Android `V2PqVectorTest`; this is the desktop half of the check, run
 * against the shared sources the desktop compiles from the Android tree.
 */
class V2PqVectorDesktopTest {

    private fun b64(b: ByteArray) = Base64.getEncoder().encodeToString(b)
    private fun unb64(s: String) = Base64.getDecoder().decode(s)
    private fun pair(priv: ByteArray) = X25519Pair(priv, OSHICryptoV2.x25519PubFromPriv(priv))
    private fun sha256(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b)
    private fun fixed(tag: Int) = ByteArray(32) { (tag * 16 + it).toByte() }

    private fun vectors(): JSONObject =
        JSONObject(javaClass.classLoader!!.getResource("v2_pq_x3dh_v1.json")!!.readText())

    @Test fun `the shared vectors hold on Android`() {
        val v = vectors()
        assertEquals("OSHI_X3DH_XWING_V1", v.getString("hybridInfo"))
        assertEquals(V2PostQuantum.ALGORITHM, v.getString("alg"))
        val bob = v.getJSONObject("bob"); val alice = v.getJSONObject("alice")

        val bIk = pair(unb64(bob.getString("ikPriv"))); assertArrayEquals(unb64(bob.getString("ikPub")), bIk.pub)
        val bSpk = pair(unb64(bob.getString("spkPriv"))); assertArrayEquals(unb64(bob.getString("spkPub")), bSpk.pub)
        val bOpk = pair(unb64(bob.getString("opkPriv"))); assertArrayEquals(unb64(bob.getString("opkPub")), bOpk.pub)
        val aIk = pair(unb64(alice.getString("ikPriv"))); assertArrayEquals(unb64(alice.getString("ikPub")), aIk.pub)
        val aEk = pair(unb64(alice.getString("ekPriv"))); assertArrayEquals(unb64(alice.getString("ekPub")), aEk.pub)

        // PQ pre-key: seed → public, signed bytes, signature.
        val pqId = bob.getString("pqKeyId")
        val own = V2PostQuantum.OwnPqPreKey(pqId, unb64(bob.getString("pqSeed")))
        assertArrayEquals(unb64(bob.getString("pqPub")), own.publicKey)
        assertArrayEquals(unb64(bob.getString("pqPubSha256")), sha256(own.publicKey))
        val signed = V2PostQuantum.signedBytes(pqId, own.publicKey)
        assertArrayEquals(unb64(bob.getString("pqSignedBytesSha256")), sha256(signed))
        assertEquals(bob.getString("pqSignedBytesPrefixUtf8"), String(signed.copyOf(signed.indexOf(0.toByte()))) )
        val sigPub = unb64(bob.getString("signingPub"))
        val sig = unb64(bob.getString("pqSignature"))
        assertNotNull("signature must verify", V2PostQuantum.verifiedPeerKey(pqId, own.publicKey, sig) { m, s -> edVerify(sigPub, m, s) })
        // Ed25519 is deterministic in BouncyCastle: the frozen signature is reproduced exactly.
        assertArrayEquals(sig, edSign(unb64(bob.getString("signingSeed")), signed))

        val cases = v.getJSONArray("cases")
        assertEquals(3, cases.length())
        for (i in 0 until cases.length()) {
            val c = cases.getJSONObject(i)
            val withOpk = c.getBoolean("withOpk")
            val dhs = OSHICryptoV2.x3dhInitiatorDHs(aIk, aEk, bIk.pub, bSpk.pub, if (withOpk) bOpk.pub else null)
            val rdhs = OSHICryptoV2.x3dhResponderDHs(bIk, bSpk, if (withOpk) bOpk else null, aIk.pub, aEk.pub)
            val want = c.getJSONArray("dhs")
            assertEquals(want.length(), dhs.size)
            for (k in dhs.indices) { assertArrayEquals(unb64(want.getString(k)), dhs[k]); assertArrayEquals(dhs[k], rdhs[k]) }
            assertArrayEquals(unb64(c.getString("skClassical")), OSHICryptoV2.x3dhDeriveSK(dhs))

            val x = c.getJSONObject("x3dh")
            val header = V2Session.X3DHHeader(
                identityKey = unb64(x.getString("identityKey")), ephemeralKey = unb64(x.getString("ephemeralKey")),
                signedPreKeyId = x.getString("signedPreKeyId"),
                oneTimePreKeyId = if (x.has("oneTimePreKeyId")) x.getString("oneTimePreKeyId") else null,
                pqPreKeyId = V2Session.optPqPreKeyId(x), pqCiphertext = V2Session.optPqCiphertext(x),
            )
            if (c.getBoolean("hybrid")) {
                val ss = PostQuantumKEM.decapsulate(header.pqCiphertext!!, own.seed)
                assertArrayEquals(unb64(c.getString("pqSharedSecret")), ss)
                assertArrayEquals(unb64(c.getString("skHybrid")), V2PostQuantum.deriveHybridSK(dhs, ss))
            } else {
                assertTrue(!header.isHybrid)
            }
            val bobState = V2Session.responder(bIk, bSpk, if (withOpk) bOpk else null, header, own)
            assertArrayEquals(unb64(c.getString(if (c.getBoolean("hybrid")) "skHybrid" else "skClassical")), bobState.rk)
            val m = c.getJSONObject("message")
            val pt = OSHIRatchetV2.decrypt(bobState, OSHICryptoV2.decodeHeader(unb64(m.getString("header"))), unb64(m.getString("ciphertext")), ByteArray(0))
            assertEquals(m.getString("plaintext"), String(pt, Charsets.UTF_8))

            if (c.getBoolean("hybrid")) {
                // The downgrade the mode-binding exists for: same message, ciphertext stripped.
                val stripped = V2Session.responder(bIk, bSpk, if (withOpk) bOpk else null, header.copy(pqPreKeyId = null, pqCiphertext = null), own)
                assertThrows(Exception::class.java) {
                    OSHIRatchetV2.decrypt(stripped, OSHICryptoV2.decodeHeader(unb64(m.getString("header"))), unb64(m.getString("ciphertext")), ByteArray(0))
                }
            }
        }
    }

    private fun edVerify(pub: ByteArray, m: ByteArray, s: ByteArray): Boolean =
        Ed25519Signer().apply { init(false, Ed25519PublicKeyParameters(pub, 0)); update(m, 0, m.size) }.verifySignature(s)

    private fun edSign(seed: ByteArray, m: ByteArray): ByteArray =
        Ed25519Signer().apply { init(true, Ed25519PrivateKeyParameters(seed, 0)); update(m, 0, m.size) }.generateSignature()
}
