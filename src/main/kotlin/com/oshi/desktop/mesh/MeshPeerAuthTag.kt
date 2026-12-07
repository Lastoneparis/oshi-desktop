package com.oshi.desktop.mesh

import java.security.MessageDigest
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * __MESH_IDENTITY_BINDING_2026_12_07__ The phones' mesh proof of possession
 * (Android `MeshPeerAuth.kt`, iOS `MeshPeerAuth.swift`), byte for byte:
 *
 *   tag = HMAC-SHA256(key = raw X25519 DH(responder_private, challenger_public), data = nonce)
 *
 * The DH secret is used directly as the HMAC key (no HKDF) — that is what both
 * phones do, and the cross-platform vector in `MeshPeerAuthTagTest` pins it.
 */
object MeshPeerAuthTag {
    const val NONCE_LENGTH = 32

    fun tag(sharedSecret: ByteArray, nonce: ByteArray): ByteArray =
        Mac.getInstance("HmacSHA256").run {
            init(SecretKeySpec(sharedSecret, "HmacSHA256"))
            doFinal(nonce)
        }

    fun verify(receivedTag: ByteArray, sharedSecret: ByteArray, nonce: ByteArray): Boolean =
        MessageDigest.isEqual(receivedTag, tag(sharedSecret, nonce))
}

/**
 * __MESH_LINK_BINDING_2026_12_07__ Relay-attack hardening (spec v1, shared with iOS and
 * Android; vectors in `~/oshi-wt/MESH_LINK_BINDING_VECTORS.json`, pinned in
 * `MeshLinkAuthTest`).
 *
 * THE HOLE: the PEER_CHALLENGE proof says "the holder of key B answered", not "answered
 * ON THIS LINK". A device M in range of both A and B forwards A's challenge to the real B
 * and B's answer back to A, and A then treats M's socket as a verified link to B — so M
 * can swallow A's messages and, worse, answer them with a MESH_ACK that cancels A's
 * internet copy. Two additive fields close it:
 *
 *  - Part A, "am" on every MESH_ACK: an end-to-end MAC under the static-static DH of the
 *    acker and the original sender. A relay can forward it or drop it, never forge it, so
 *    an ACK counts as delivery only when it verifies — on any lane, at any hop count.
 *  - Part B, "tag2" on PEER_CHALLENGE_RESPONSE (IP lanes only): the same MAC over the
 *    responder's view of the socket's endpoints. Through a relay the two ends see
 *    different sockets, so tag2 fails and the link is only "verified-unbound".
 *
 * K is the raw X25519 secret the existing [MeshPeerAuthTag] already uses (no HKDF).
 * Keys inside the MAC input are [canonicalKey]: padded standard base64 of the 32 bytes.
 */
object MeshLinkAuth {
    const val ACK_LABEL = "OSHI-ACK1"
    const val TAG2_LABEL = "OSHI-PC2"

    private fun hmac(k: ByteArray, s: String): ByteArray =
        Mac.getInstance("HmacSHA256").run {
            init(SecretKeySpec(k, "HmacSHA256"))
            doFinal(s.toByteArray(Charsets.UTF_8))
        }

    private fun b64(b: ByteArray): String = java.util.Base64.getEncoder().encodeToString(b)

    private fun unb64(s: String): ByteArray? = runCatching { java.util.Base64.getDecoder().decode(s.trim()) }.getOrNull()

    /** Padded standard base64 of the raw key, whatever spelling (url-safe, unpadded) came in. */
    fun canonicalKey(key: String): String {
        val std = MeshProtocol.normalizeKey(key)
        if (std.isEmpty()) return std
        val raw = runCatching { java.util.Base64.getDecoder().decode(std + "=".repeat((4 - std.length % 4) % 4)) }.getOrNull()
        return if (raw != null && raw.size == 32) b64(raw) else std + "=".repeat((4 - std.length % 4) % 4)
    }

    fun ackInput(messageId: String, ackerKey: String, originalSenderKey: String): String =
        "$ACK_LABEL|$messageId|${canonicalKey(ackerKey)}|${canonicalKey(originalSenderKey)}"

    /** The "am" field, base64. */
    fun ackMac(k: ByteArray, messageId: String, ackerKey: String, originalSenderKey: String): String =
        b64(hmac(k, ackInput(messageId, ackerKey, originalSenderKey)))

    /** Constant-time. A missing / undecodable "am" is simply false. */
    fun verifyAckMac(am: String?, k: ByteArray, messageId: String, ackerKey: String, originalSenderKey: String): Boolean {
        val got = am?.let(::unb64) ?: return false
        return MessageDigest.isEqual(got, hmac(k, ackInput(messageId, ackerKey, originalSenderKey)))
    }

    fun tag2Input(nonceB64: String, challengerKey: String, responderKey: String, respLocal: String, respRemote: String): String =
        "$TAG2_LABEL|$nonceB64|${canonicalKey(challengerKey)}|${canonicalKey(responderKey)}|$respLocal|$respRemote"

    /** Responder side: [respLocal]/[respRemote] are ITS socket's local and remote endpoints. */
    fun tag2(k: ByteArray, nonce: ByteArray, challengerKey: String, responderKey: String, respLocal: String, respRemote: String): String =
        b64(hmac(k, tag2Input(b64(nonce), challengerKey, responderKey, respLocal, respRemote)))

    /**
     * Challenger side, with its view SWAPPED: the responder's local end is the challenger's
     * remote end and vice versa.
     */
    fun verifyTag2(
        tag2: String, k: ByteArray, nonce: ByteArray, challengerKey: String, responderKey: String,
        challengerLocal: String, challengerRemote: String,
    ): Boolean {
        val got = unb64(tag2) ?: return false
        return MessageDigest.isEqual(
            got, hmac(k, tag2Input(b64(nonce), challengerKey, responderKey, challengerRemote, challengerLocal)),
        )
    }

    /** "ip:port" of a socket end, or null when the socket has no IP end (never on TCP). */
    fun endpoint(addr: java.net.InetAddress?, port: Int): String? =
        addr?.let { "${normalizeIp(it.address)}:$port" }

    /**
     * IPv4 dotted; IPv4-mapped IPv6 → IPv4; IPv6 lower-case, no brackets, no %scope,
     * RFC 5952 compressed. Java's `Inet6Address.getHostAddress()` is NOT compressed
     * (`fe80:0:0:0:0:0:0:1%en0`) while iOS `inet_ntop` and Android are, so the text is
     * rebuilt from the bytes.
     */
    fun normalizeIp(raw: ByteArray): String {
        if (raw.size == 4) return raw.joinToString(".") { (it.toInt() and 0xff).toString() }
        require(raw.size == 16) { "not an IP address" }
        val mapped = (0 until 10).all { raw[it] == 0.toByte() } && raw[10] == 0xff.toByte() && raw[11] == 0xff.toByte()
        if (mapped) return normalizeIp(raw.copyOfRange(12, 16))
        val g = IntArray(8) { ((raw[it * 2].toInt() and 0xff) shl 8) or (raw[it * 2 + 1].toInt() and 0xff) }
        // Longest run of zero groups, length ≥ 2, first one on a tie (RFC 5952 §4.2).
        var bestStart = -1; var bestLen = 0; var i = 0
        while (i < 8) {
            if (g[i] == 0) {
                var j = i
                while (j < 8 && g[j] == 0) j++
                if (j - i > bestLen) { bestStart = i; bestLen = j - i }
                i = j
            } else i++
        }
        if (bestLen < 2) return g.joinToString(":") { Integer.toHexString(it) }
        val head = (0 until bestStart).joinToString(":") { Integer.toHexString(g[it]) }
        val tail = (bestStart + bestLen until 8).joinToString(":") { Integer.toHexString(g[it]) }
        return "$head::$tail"
    }

    /** Textual form → normalized; accepts brackets, a %scope and either IPv6 spelling. */
    fun normalizeHost(host: String): String {
        val h = host.trim().removePrefix("[").removeSuffix("]").substringBefore('%')
        return normalizeIp(java.net.InetAddress.getByName(h).address)
    }
}
