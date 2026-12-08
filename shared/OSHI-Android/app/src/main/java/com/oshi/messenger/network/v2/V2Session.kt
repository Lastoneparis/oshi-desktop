package com.oshi.messenger.network.v2

import com.oshi.messenger.network.encryption.PostQuantumKEM
import com.oshi.messenger.network.v2.OSHICryptoV2.X25519Pair

/**
 * Ties X3DH to the Double Ratchet to establish a 1:1 session, matching iOS
 * V2MessageRouter. Built on the vector-verified [OSHICryptoV2] + the round-trip-
 * verified [OSHIRatchetV2], so an Android session interoperates with iOS.
 *
 * Initiator (we started the conversation): fetch the peer bundle, X3DH as Alice,
 * ratchet-init-Alice, and carry the X3DH header on message #1 only.
 * Responder (we received an X3DH first message): recompute the same SK from our
 * signed/one-time prekey privates, ratchet-init-Bob.
 */
object V2Session {

    /** Rides message #1 only (V2ClientModels.swift:46-73). */
    data class X3DHHeader(
        val identityKey: ByteArray,   // initiator X25519 identity pub
        val ephemeralKey: ByteArray,  // initiator ephemeral pub
        val signedPreKeyId: String,
        val oneTimePreKeyId: String?,
        // __V2_PQ_HYBRID_2026_11_30__ Both null on a classical first message — which is every
        // first message to a peer whose bundle has no PQ pre-key, and the only kind iOS sends.
        val pqPreKeyId: String? = null,
        val pqCiphertext: ByteArray? = null,  // X-Wing ciphertext (1120 B)
    ) {
        val isHybrid: Boolean get() = pqCiphertext != null
    }

    /**
     * __V2_PQ_HYBRID_2026_11_30__ The two optional PQ fields of a wire / persisted `x3dh` object,
     * read the same way by every codec (Android envelope + session store, desktop wire + session
     * store). Absent, JSON null, empty or undecodable ⇒ null — a reader never drops a whole pull
     * over them; a hybrid header with a damaged ciphertext simply fails to authenticate.
     */
    fun optPqPreKeyId(o: org.json.JSONObject): String? =
        if (o.has("pqPreKeyId") && !o.isNull("pqPreKeyId")) o.optString("pqPreKeyId").takeIf { it.isNotEmpty() } else null

    fun optPqCiphertext(o: org.json.JSONObject): ByteArray? {
        if (!o.has("pqCiphertext") || o.isNull("pqCiphertext")) return null
        val s = o.optString("pqCiphertext").takeIf { it.isNotEmpty() } ?: return null
        return try { java.util.Base64.getDecoder().decode(s) } catch (_: IllegalArgumentException) { null }
    }

    data class InitiatorInit(val state: OSHIRatchetV2.State, val x3dh: X3DHHeader)

    /**
     * Alice side, from a fetched (already signature-verified + TOFU'd) bundle.
     *
     * __V2_PQ_HYBRID_2026_11_30__ Hybrid when the bundle carries a verified PQ pre-key and
     * [allowPq] (the kill switch) is on; byte-for-byte the classical X3DH otherwise.
     */
    fun initiator(
        myIdentity: X25519Pair,
        bundle: FetchedBundle,
        allowPq: Boolean = V2PostQuantum.ENABLED,
    ): InitiatorInit {
        val ek = OSHICryptoV2.generateX25519()
        val dhs = OSHICryptoV2.x3dhInitiatorDHs(
            ik = myIdentity, ek = ek,
            theirIkPub = bundle.identityKey,
            theirSpkPub = bundle.signedPreKey,
            theirOpkPub = bundle.oneTimePreKey,
        )
        val pq = bundle.pqPreKey?.takeIf { allowPq }
        val header: X3DHHeader
        val sk: ByteArray
        if (pq != null) {
            val enc = PostQuantumKEM.encapsulate(pq.publicKey)
            sk = V2PostQuantum.deriveHybridSK(dhs, enc.sharedSecret)
            header = X3DHHeader(myIdentity.pub, ek.pub, bundle.signedPreKeyId, bundle.oneTimePreKeyId,
                pqPreKeyId = pq.keyId, pqCiphertext = enc.ciphertext)
        } else {
            sk = OSHICryptoV2.x3dhDeriveSK(dhs)
            header = X3DHHeader(myIdentity.pub, ek.pub, bundle.signedPreKeyId, bundle.oneTimePreKeyId)
        }
        val state = OSHIRatchetV2.initAlice(sk, bundle.signedPreKey)
        return InitiatorInit(state, header)
    }

    /**
     * Bob side. `myOpk` must match the initiator's `oneTimePreKeyId` (null if they
     * had none / the pool was drained). Caller must only consume (burn) the OPK
     * AFTER the first message AEAD-verifies (iOS OPK-burn discipline).
     *
     * __V2_PQ_HYBRID_2026_11_30__ [myPq] is our PQ pre-key named by `x3dh.pqPreKeyId` (null when we
     * hold none by that id). A hybrid header with no matching pre-key throws
     * [V2PostQuantum.MissingPqPreKey]; a failed decapsulation throws — it is never retried classically.
     */
    fun responder(
        myIdentity: X25519Pair, mySpk: X25519Pair, myOpk: X25519Pair?, x3dh: X3DHHeader,
        myPq: V2PostQuantum.OwnPqPreKey? = null,
    ): OSHIRatchetV2.State {
        val dhs = OSHICryptoV2.x3dhResponderDHs(
            ik = myIdentity, spk = mySpk, opk = myOpk,
            theirIkPub = x3dh.identityKey,
            theirEkPub = x3dh.ephemeralKey,
        )
        val ct = x3dh.pqCiphertext
        val sk = if (ct != null) {
            val own = myPq?.takeIf { it.keyId == x3dh.pqPreKeyId }
                ?: throw V2PostQuantum.MissingPqPreKey("no PQ pre-key ${x3dh.pqPreKeyId?.take(8)}…")
            V2PostQuantum.deriveHybridSK(dhs, PostQuantumKEM.decapsulate(ct, own.seed))
        } else {
            OSHICryptoV2.x3dhDeriveSK(dhs)
        }
        return OSHIRatchetV2.initBob(sk, mySpk)
    }
}
