package com.oshi.messenger.network.v2

import com.oshi.messenger.network.encryption.PostQuantumKEM

/**
 * __V2_PQ_HYBRID_2026_11_30__ Post-quantum X3DH for the V2 relay — the path that carries almost every
 * OSHI message (phone↔phone over the internet, phone↔desktop, desktop↔desktop).
 *
 * WHY. Until this file, the V2 session root was agreed with X25519 alone. The relay STORES that
 * ciphertext, so anyone who archives it today could read it the day a large quantum computer runs
 * Shor ("harvest now, decrypt later"). The X-Wing hybrid that already existed covered only the old
 * mesh/LoRa lane (`DoubleRatchet.kt`), never V2.
 *
 * WHAT. The same shape as Signal's PQXDH, with the KEM OSHI already ships and has verified against
 * CryptoKit (X-Wing = ML-KEM-768 + X25519, [PostQuantumKEM]):
 *
 * ```
 *   bundle  += pqPreKey { keyId, key = X-Wing pub (1216 B), signature = Ed25519(signedBytes) }
 *   Alice   : (ct, ss) = X-Wing.Encaps(pqPreKey)
 *             SK = HKDF(F ‖ DH1 ‖ DH2 ‖ DH3 [‖ DH4] ‖ ss, salt = 0³², info = "OSHI_X3DH_XWING_V1")
 *   msg #1  : x3dh += { pqPreKeyId, pqCiphertext (1120 B) }
 *   Bob     : ss = X-Wing.Decaps(ct, seed[pqPreKeyId]) → same SK
 * ```
 *
 * The ratchet after that is unchanged. Every later root key is chained from SK through
 * `kdfRK(rk, dh)`, so a passive attacker who later breaks every X25519 exchange still lacks the
 * root — which is the whole guarantee PQXDH gives.
 *
 * SAFETY RULES, each one the reason a line below exists:
 *  1. **Hybrid, never PQ alone.** All classical DH outputs stay in the KDF; a broken ML-KEM leaves
 *     the session exactly as strong as before.
 *  2. **Only when the RESPONDER advertised it.** A sender goes hybrid only when the peer's own
 *     signed bundle carries a `pqPreKey`. A bundle is published by the very install that holds its
 *     privates, so a peer that never shipped this code (iOS today, older Android/desktop) is never
 *     sent a header it cannot read — it keeps receiving byte-identical classical first messages.
 *  3. **The mode is bound into the key.** A different HKDF `info` for hybrid: stripping the
 *     ciphertext from a hybrid first message makes the responder derive a DIFFERENT root and the
 *     AEAD fails — a downgrade is an error, never a quieter weaker session.
 *  4. **Fail closed on the responder.** A header that names a PQ pre-key we do not hold throws
 *     [MissingPqPreKey] (a `V2X3DHException`-class "transient: refetch my bundle" failure for the
 *     router), and a decapsulation error is never retried as classical.
 *  5. **One implementation.** This file is compiled verbatim by the desktop (build.gradle.kts
 *     `kotlin.include`), like `OSHICryptoV2.kt`, so the two can never derive different bytes.
 */
object V2PostQuantum {

    /**
     * Kill switch. `false` ⇒ we stop ADVERTISING a PQ pre-key and stop INITIATING hybrid sessions;
     * every new session is classical exactly as before. We still ANSWER hybrid first messages that
     * peers built from a bundle we published earlier (the seeds are kept), so turning this off never
     * makes an in-flight message unreadable.
     */
    const val ENABLED = true

    /**
     * Bundle capability bit: "answers post-quantum X3DH". Not what a sender keys on — that is the
     * presence of a verified `pqPreKey` — but changing `MY_CAPS` is what makes an install that
     * already published republish its bundle once (caps drift), so the PQ pre-key is announced on
     * the first launch of this build instead of at the next refill.
     */
    const val CAP_PQ_X3DH: Int = 1 shl 5

    const val ALGORITHM: String = PostQuantumKEM.ALGORITHM_IDENTIFIER

    /** Byte sizes, checked before anything reaches the KEM. */
    const val PUBLIC_KEY_BYTES = PostQuantumKEM.PUBLIC_KEY_BYTE_COUNT
    const val CIPHERTEXT_BYTES = PostQuantumKEM.CIPHERTEXT_BYTE_COUNT
    const val SEED_BYTES = PostQuantumKEM.SEED_BYTE_COUNT

    private val SIG_CONTEXT = "OSHI-V2-PQPK-v1|$ALGORITHM|".toByteArray(Charsets.UTF_8)
    private val HYBRID_INFO = "OSHI_X3DH_XWING_V1".toByteArray(Charsets.UTF_8)
    private val X3DH_F = ByteArray(32) { 0xFF.toByte() }
    private val ZERO32 = ByteArray(32)

    /** A peer's PQ pre-key AFTER its signature verified. */
    data class PqPreKey(val keyId: String, val publicKey: ByteArray) {
        override fun equals(other: Any?): Boolean =
            other is PqPreKey && keyId == other.keyId && publicKey.contentEquals(other.publicKey)
        override fun hashCode(): Int = keyId.hashCode() * 31 + publicKey.contentHashCode()
    }

    /** Our own PQ pre-key: the 32-byte seed is the private half, the public half re-derives from it. */
    data class OwnPqPreKey(val keyId: String, val seed: ByteArray) {
        val publicKey: ByteArray by lazy { PostQuantumKEM.publicKey(seed) }
        override fun equals(other: Any?): Boolean =
            other is OwnPqPreKey && keyId == other.keyId && seed.contentEquals(other.seed)
        override fun hashCode(): Int = keyId.hashCode() * 31 + seed.contentHashCode()
    }

    /** The responder does not hold the PQ pre-key the initiator encapsulated to (rotated, or not ours). */
    class MissingPqPreKey(message: String) : Exception(message)

    fun newOwnPreKey(keyId: String): OwnPqPreKey = OwnPqPreKey(keyId, PostQuantumKEM.generateKeyPair().seed)

    /**
     * What the identity's Ed25519 key signs for a PQ pre-key. Domain-separated (a signature over a
     * raw X25519 signed pre-key can never be replayed as one over a PQ key, or the reverse) and it
     * covers the key id, so a server cannot pair one generation's id with another's key.
     */
    fun signedBytes(keyId: String, publicKey: ByteArray): ByteArray =
        SIG_CONTEXT + keyId.toByteArray(Charsets.UTF_8) + byteArrayOf(0) + publicKey

    /**
     * Read a bundle's `pqPreKey` fields into a [PqPreKey], or `null` when absent, malformed, or the
     * signature does not verify. `null` means "talk to this bundle classically" — never an error,
     * because a bundle without (a usable) PQ pre-key is exactly what every older peer publishes.
     */
    fun verifiedPeerKey(
        keyId: String?, publicKey: ByteArray?, signature: ByteArray?,
        verify: (message: ByteArray, signature: ByteArray) -> Boolean,
    ): PqPreKey? {
        if (keyId.isNullOrEmpty() || publicKey == null || signature == null) return null
        if (publicKey.size != PUBLIC_KEY_BYTES) return null
        val ok = try { verify(signedBytes(keyId, publicKey), signature) } catch (_: Exception) { false }
        return if (ok) PqPreKey(keyId, publicKey) else null
    }

    /** SK = HKDF(F ‖ DH… ‖ ss) under the hybrid label. The classical list is the one X3DH uses. */
    fun deriveHybridSK(dhs: List<ByteArray>, pqSharedSecret: ByteArray): ByteArray {
        require(pqSharedSecret.size == PostQuantumKEM.SHARED_SECRET_BYTE_COUNT) { "pq secret of ${pqSharedSecret.size} bytes" }
        var ikm = X3DH_F
        for (d in dhs) ikm += d
        ikm += pqSharedSecret
        return OSHICryptoV2.hkdf(ikm, ZERO32, HYBRID_INFO, 32)
    }
}
