package com.oshi.desktop.mesh

/**
 * __MESH_IDENTITY_BINDING_2026_12_07__ Which nearby connection is allowed to
 * speak for which public key.
 *
 * ── THE HOLE THIS CLOSES ────────────────────────────────────────────────────
 * Reported by an external researcher against the public repo (iOS) and
 * confirmed on Android `release/1.7.7`: the mesh bound a public key to a
 * connection the moment an `IDENTITY_EXCHANGE` frame CLAIMED it
 * (`CrossPlatformMesh.handleIdentityExchange` wrote `tcpConnections`,
 * `outputStreams` and `routingTable` before any proof; Nearby
 * `MeshNetworkManager.handleIdentityExchange` copied the claimed key onto the
 * endpoint). The DH proof-of-possession challenge ([MeshPeerAuth]) existed but
 * was advisory: nothing on the send path consulted its result. One device in
 * radio range could announce a contact's key and receive — or black-hole, and
 * on the Nearby lane even fake the delivery ACK for — everything nearby
 * addressed to that contact. Bodies stayed Double-Ratchet encrypted; this was
 * an availability / routing-MITM-position bug.
 *
 * ── THE RULES (shared with iOS `sec/mesh-identity-binding-ios`) ─────────────
 *  R1  A key announced on a connection is PENDING until that same connection
 *      answers the existing DH challenge for that key. A pending claim is never
 *      a send target and never overwrites an existing binding.
 *  R2  A verified binding moves to another connection only on fresh proof on
 *      the new one. Display names never bind anything.
 *  R3  Send paths select only bound connections ([target]); anything else falls
 *      back to the internet relay / the offline hold, exactly as "no peer".
 *  R4  Legacy builds that cannot answer (iOS ≤ 1.0.43, desktop ≤ 1.6.9, every
 *      Android on the Nearby lane before this change) get a binding flagged
 *      [Trust.LEGACY_UNVERIFIED] after [legacyGraceMs] — ONLY when the key has
 *      never been verified on this device ([everVerified]) and nothing is bound
 *      to it. A wrong answer is never legacy. Legacy bindings never confirm
 *      delivery (callers ignore their ACKs) and are displaced by any proof.
 *  R5  Relayed frames never create bindings (callers check `hopCount`).
 *  +   Control frames (identity / challenge / response) are rate-limited per
 *      connection ([allowControlFrame]) and a connection may claim at most
 *      [MAX_CLAIMS_PER_CONNECTION] distinct keys over its life.
 *
 * DESKTOP COPY of Android `OSHI-Android/.../network/mesh/MeshIdentityBindings.kt`
 * (same rules, same constants; the two must change together). Desktop ≤ 1.6.9
 * never answered the challenge, so phones treat it under R4 until it updates.
 *
 * Pure (generic over the connection handle) so the rule set runs as a unit test.
 * Thread-safe: every method holds the instance lock.
 */
class MeshIdentityBindings<C : Any>(
    private val normalize: (String) -> String,
    /** Has this (normalized) key ever proven possession on this device, on any lane? */
    private val everVerified: (String) -> Boolean,
    /** Remember that this (normalized) key proved possession. */
    private val recordVerified: (String) -> Unit,
    private val newNonce: () -> ByteArray,
    /**
     * __MESH_LINK_BINDING_2026_12_07__ Has this (normalized) key ever produced a valid
     * endpoint-bound proof ("tag2") on this device? Then a later link for it without one
     * is VERIFIED_UNBOUND at best.
     */
    private val everEndpointBound: (String) -> Boolean = { false },
    private val recordEndpointBound: (String) -> Unit = {},
    private val legacyGraceMs: Long = LEGACY_GRACE_MS,
    private val controlFrameBudget: Int = CONTROL_FRAME_BUDGET,
    private val controlFrameWindowMs: Long = CONTROL_FRAME_WINDOW_MS,
) {
    /**
     * VERIFIED_UNBOUND (__MESH_LINK_BINDING_2026_12_07__): the key's holder answered the
     * challenge, but the answer is not tied to THIS socket — its "tag2" failed (NAT, VPN,
     * or a relay forwarding the real peer's answer), or it carried none for a key that
     * has produced one before. Still a proof of possession; never displaces a VERIFIED
     * link and is a send target only when no VERIFIED link exists.
     */
    enum class Trust { VERIFIED, VERIFIED_UNBOUND, LEGACY_UNVERIFIED }

    /** What the response's optional "tag2" said, as checked by the caller. */
    enum class Tag2 { ABSENT, VALID, INVALID }

    data class Binding<C>(
        /** The key as the peer spelled it (what the maps and the UI use). */
        val key: String,
        val conn: C,
        val trust: Trust,
        val displayName: String,
        val platform: String,
        /** True only when this link proved the key WITH a valid endpoint binding ("tag2"). */
        val endpointBound: Boolean = false,
    ) {
        /** Proved possession on some path (VERIFIED or VERIFIED_UNBOUND). */
        val verified: Boolean get() = trust == Trust.VERIFIED || trust == Trust.VERIFIED_UNBOUND
    }

    sealed class ClaimResult {
        /** New pending claim: send a challenge carrying [nonce] on this connection. */
        class Challenge(val nonce: ByteArray) : ClaimResult()
        /** Same claim already pending on this connection; its challenge is in flight. */
        object AlreadyPending : ClaimResult()
        /** This connection is already bound to this key. */
        object AlreadyBound : ClaimResult()
        class Ignored(val reason: String) : ClaimResult()
    }

    sealed class ProofResult<out T> {
        /** [displaced] is the connection that held the key before, if any (never [Binding.conn]). */
        class Verified<T>(val binding: Binding<T>, val displaced: T?, val displacedTrust: Trust?) : ProofResult<T>()
        class Rejected(val reason: String) : ProofResult<Nothing>()
    }

    sealed class Expiry<out T> {
        /** Unanswered past the grace and eligible: now a flagged, unverified binding. */
        class Legacy<T>(val binding: Binding<T>) : Expiry<T>()
        /** Unanswered (or answered wrongly) and NOT eligible for legacy: the caller should drop the connection. */
        class Unproven<T>(val conn: T, val key: String, val reason: String) : Expiry<T>()
    }

    private class Pending(
        val key: String,
        val norm: String,
        val nonce: ByteArray,
        val since: Long,
        val displayName: String,
        val platform: String,
    ) {
        var failed = false
    }

    private class ConnState {
        var pending: Pending? = null
        var boundNorm: String? = null
        val claimedNorms = HashSet<String>()
        var windowStart = 0L
        var framesInWindow = 0
    }

    private val conns = java.util.IdentityHashMap<C, ConnState>()
    private val bound = HashMap<String, Binding<C>>()

    // ─────────────────────────────── claims ────────────────────────────────

    /**
     * [conn] says it is [key] (an `IDENTITY_EXCHANGE`, or the key we dialled
     * from a discovery sighting). Never binds anything by itself (R1).
     */
    @Synchronized
    fun claim(conn: C, key: String, displayName: String, platform: String, now: Long): ClaimResult {
        if (key.isBlank()) return ClaimResult.Ignored("empty key")
        val norm = normalize(key)
        val st = conns.getOrPut(conn) { ConnState() }
        st.boundNorm?.let { b ->
            return if (b == norm) ClaimResult.AlreadyBound
            else ClaimResult.Ignored("connection already bound to another key")
        }
        val p = st.pending
        if (p != null && p.norm == norm) return ClaimResult.AlreadyPending
        if (norm !in st.claimedNorms && st.claimedNorms.size >= MAX_CLAIMS_PER_CONNECTION) {
            return ClaimResult.Ignored("too many distinct keys claimed on one connection")
        }
        st.claimedNorms.add(norm)
        val nonce = newNonce()
        st.pending = Pending(key, norm, nonce, now, displayName, platform)
        return ClaimResult.Challenge(nonce)
    }

    /**
     * [conn] answered a challenge as [senderKey]. [tagValid] recomputes the HMAC
     * for the key as claimed; it is only called once the claim and nonce match.
     */
    @Synchronized
    fun prove(
        conn: C,
        senderKey: String,
        nonce: ByteArray,
        tagValid: (claimedKey: String) -> Boolean,
        /** __MESH_LINK_BINDING_2026_12_07__ Part B; non-IP lanes leave it ABSENT. */
        tag2: (claimedKey: String) -> Tag2 = { Tag2.ABSENT },
    ): ProofResult<C> {
        val st = conns[conn] ?: return ProofResult.Rejected("no claim on this connection")
        val p = st.pending ?: return ProofResult.Rejected("no pending claim on this connection")
        if (normalize(senderKey) != p.norm) {
            return ProofResult.Rejected("response for a key this connection did not claim")
        }
        if (!java.security.MessageDigest.isEqual(nonce, p.nonce)) {
            return ProofResult.Rejected("nonce mismatch")
        }
        val ok = try { tagValid(p.key) } catch (_: Exception) { false }
        if (!ok) {
            p.failed = true
            return ProofResult.Rejected("tag mismatch")
        }
        st.pending = null
        recordVerified(p.norm)
        val t2 = try { tag2(p.key) } catch (_: Exception) { Tag2.INVALID }
        val previous = bound[p.norm]
        val trust = when {
            t2 == Tag2.VALID -> { recordEndpointBound(p.norm); Trust.VERIFIED }
            t2 == Tag2.INVALID || everEndpointBound(p.norm) -> Trust.VERIFIED_UNBOUND
            else -> Trust.VERIFIED
        }
        // An unbound proof never displaces a link that proved itself (bound or not).
        if (trust == Trust.VERIFIED_UNBOUND && previous != null && previous.conn !== conn &&
            previous.trust != Trust.LEGACY_UNVERIFIED
        ) {
            return ProofResult.Rejected(
                "VERIFIED-UNBOUND (tag2 ${t2.name.lowercase()}): the key is already held by a proven link — kept that one"
            )
        }
        // Nor may a plain proof (no tag2 from an old client) take an ENDPOINT-BOUND link's place.
        if (trust == Trust.VERIFIED && !(t2 == Tag2.VALID) && previous != null && previous.conn !== conn &&
            previous.endpointBound
        ) {
            return ProofResult.Rejected("proof without tag2 cannot displace an endpoint-bound link")
        }
        st.boundNorm = p.norm
        val displaced = previous?.conn?.takeIf { it !== conn }
        if (displaced != null) conns[displaced]?.boundNorm = null
        val binding = Binding(p.key, conn, trust, p.displayName, p.platform, endpointBound = t2 == Tag2.VALID)
        bound[p.norm] = binding
        return ProofResult.Verified(binding, displaced, previous?.trust?.takeIf { displaced != null })
    }

    /**
     * Settle every claim older than [legacyGraceMs]: legacy binding when R4
     * allows it, otherwise [Expiry.Unproven].
     */
    @Synchronized
    fun expire(now: Long): List<Expiry<C>> {
        val out = ArrayList<Expiry<C>>()
        for ((conn, st) in conns) {
            val p = st.pending ?: continue
            if (now - p.since < legacyGraceMs) continue
            st.pending = null
            when {
                p.failed -> out += Expiry.Unproven(conn, p.key, "wrong answer to the challenge")
                everVerified(p.norm) -> out += Expiry.Unproven(conn, p.key, "key has proven itself before; no unverified binding")
                bound[p.norm] != null -> out += Expiry.Unproven(conn, p.key, "key already bound elsewhere")
                else -> {
                    st.boundNorm = p.norm
                    val b = Binding(p.key, conn, Trust.LEGACY_UNVERIFIED, p.displayName, p.platform)
                    bound[p.norm] = b
                    out += Expiry.Legacy(b)
                }
            }
        }
        return out
    }

    /** The connection is gone. Returns the binding it held, if any. */
    @Synchronized
    fun removeConnection(conn: C): Binding<C>? {
        val st = conns.remove(conn) ?: return null
        val norm = st.boundNorm ?: return null
        val b = bound[norm]
        return if (b != null && b.conn === conn) { bound.remove(norm); b } else null
    }

    @Synchronized
    fun clear() {
        conns.clear()
        bound.clear()
    }

    // ─────────────────────────────── queries ───────────────────────────────

    /** The ONLY send target for [key] (R3): a verified or flagged-legacy binding. */
    @Synchronized
    fun target(key: String): Binding<C>? = if (key.isBlank()) null else bound[normalize(key)]

    @Synchronized
    fun boundTo(conn: C): Binding<C>? {
        val norm = conns[conn]?.boundNorm ?: return null
        return bound[norm]?.takeIf { it.conn === conn }
    }

    @Synchronized
    fun isVerified(key: String): Boolean = target(key)?.verified == true

    /** The key [conn] is bound to, else the one it currently claims. */
    @Synchronized
    fun claimedKeyOn(conn: C): String? {
        val st = conns[conn] ?: return null
        boundTo(conn)?.let { return it.key }
        return st.pending?.key
    }

    /** Connections with a live (unexpired) pending claim for [key]. */
    @Synchronized
    fun pendingConnections(key: String): List<C> {
        val norm = normalize(key)
        return conns.entries.filter { it.value.pending?.norm == norm }.map { it.key }
    }

    @Synchronized
    fun bindings(): List<Binding<C>> = bound.values.toList()

    @Synchronized
    fun hasPending(): Boolean = conns.values.any { it.pending != null }

    /**
     * Per-connection budget for identity / challenge / response frames. False
     * means drop the frame: a legitimate peer sends a handful per connection.
     */
    @Synchronized
    fun allowControlFrame(conn: C, now: Long): Boolean {
        val st = conns.getOrPut(conn) { ConnState() }
        if (now - st.windowStart >= controlFrameWindowMs || now < st.windowStart) {
            st.windowStart = now
            st.framesInWindow = 0
        }
        st.framesInWindow++
        return st.framesInWindow <= controlFrameBudget
    }

    companion object {
        /**
         * How long a claim may stay unanswered before R4 settles it. A current
         * peer answers in well under a second (DH + HMAC on a LAN/BT link); this
         * is only how long a LEGACY peer waits for its unverified binding.
         */
        const val LEGACY_GRACE_MS = 6_000L
        const val CONTROL_FRAME_BUDGET = 12
        const val CONTROL_FRAME_WINDOW_MS = 10_000L
        /** The key we dialled from discovery, then the key the peer announced. */
        const val MAX_CLAIMS_PER_CONNECTION = 2
    }
}
