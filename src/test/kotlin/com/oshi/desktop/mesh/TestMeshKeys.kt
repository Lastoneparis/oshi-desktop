package com.oshi.desktop.mesh

import com.oshi.messenger.network.v2.OSHICryptoV2
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap

/**
 * __MESH_IDENTITY_BINDING_2026_12_07__ Real X25519 identities for loopback mesh tests.
 * A node now binds a peer only after that peer answers the DH challenge, so a test node
 * needs a key it actually holds the private half of — exactly like a real install.
 */
internal object TestMeshKeys {
    private val pairs = ConcurrentHashMap<String, OSHICryptoV2.X25519Pair>()

    fun newKey(): String {
        val p = OSHICryptoV2.generateX25519()
        val k = Base64.getEncoder().encodeToString(p.pub)
        pairs[k] = p
        return k
    }

    fun privateOf(key: String): ByteArray = pairs[key]!!.priv

    /** The DH a [MeshNode] holding [key] would compute. */
    fun dhFor(key: String): (String) -> ByteArray? = { peer ->
        val mine = pairs[key]
        val std = MeshProtocol.normalizeKey(peer)
        val raw = runCatching { Base64.getDecoder().decode(std + "=".repeat((4 - std.length % 4) % 4)) }.getOrNull()
        if (mine == null || raw == null || raw.size != 32) null else OSHICryptoV2.dh(mine.priv, raw)
    }

    fun node(key: String, name: String, graceMs: Long = MeshIdentityBindings.LEGACY_GRACE_MS) =
        MeshNode(key, name, log = {}, sharedSecret = dhFor(key), legacyGraceMs = graceMs)
}
