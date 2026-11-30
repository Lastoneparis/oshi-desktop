package com.oshi.desktop.net

import com.oshi.desktop.DesktopIdentity
import com.oshi.desktop.DesktopV2Signer
import com.oshi.desktop.app.OshiClient
import com.oshi.desktop.store.IdentityStore
import com.oshi.desktop.store.InMemorySecretStore
import com.oshi.desktop.store.KeyVault
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume
import org.junit.Test
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.net.ServerSocket
import java.nio.file.Files

/**
 * __UNBOUND_ACCOUNT_2026_11_30__ Production 30/11 (Windows, 1.6.8, after "Use your phone's
 * account"): the server held NO account bundle and NO auth binding for the account; every
 * `GET /v2/devices` answered `401 {reason:"unbound-grace"}`; the PC polled happily but never
 * published, so nothing could be sent to it or from it, for hours and across restarts.
 *
 * Each scenario runs the REAL server (`ServerPatches/devsync_device_auth/v2/v2_server.js`, all
 * state in memory) and wipes it by restarting node on the SAME port — the bundle, the binding and
 * the device registry are gone, exactly the production state — while the client keeps its own
 * persisted "I published already" state. The client is driven through [OshiClient.pollBody], the
 * real poll tick with its hourly re-check gate, not by calling the router directly.
 *
 * Skips (never fails) when node or the server sources are absent.
 */
class UnboundAccountEndToEndTest {

    private val dirs = ArrayList<File>()
    private val clients = ArrayList<OshiClient>()
    private var node: Process? = null
    private var port = 0
    private lateinit var src: File
    private lateinit var nodeBin: String
    private val verbose = System.getenv("DEVMBOX_VERBOSE") != null

    @After
    fun tearDown() {
        clients.forEach { runCatching { it.close() } }
        node?.destroy()
        dirs.forEach { it.deleteRecursively() }
    }

    private fun dir(p: String) = Files.createTempDirectory(p).toFile().also { dirs += it }

    private fun findUp(rel: String): File? {
        var d: File? = File(System.getProperty("user.dir")).absoluteFile
        while (d != null) { File(d, rel).takeIf { it.exists() }?.let { return it }; d = d.parentFile }
        return null
    }

    /** Starts (or RE-starts, wiping every in-memory store) the server on [port]. */
    private fun startServer(flag: Boolean): String {
        if (port == 0) {
            val s = findUp("ServerPatches/devsync_device_auth/v2/v2_server.js")
                ?: findUp("ServerPatches/per_device_mailbox/v2/v2_server.js")
            val n = listOf("/opt/homebrew/bin/node", "/usr/local/bin/node", "/usr/bin/node").firstOrNull { File(it).canExecute() }
            Assume.assumeTrue("server sources / node not available", s != null && n != null)
            src = s!!; nodeBin = n!!
            port = ServerSocket(0).use { it.localPort }
        }
        node?.let { it.destroy(); it.waitFor() }
        val cfg = File(dir("unbound-server"), "cfg.json").apply { writeText(JSONObject().put("device_mailbox_enabled", flag).toString()) }
        val pb = ProcessBuilder(nodeBin, src.absolutePath).redirectErrorStream(true)
        pb.environment()["OSHI_V2_PORT"] = port.toString()
        pb.environment()["OSHI_V2_CONFIG_FILE"] = cfg.absolutePath
        val deadline = System.currentTimeMillis() + 15_000
        while (System.currentTimeMillis() < deadline) {
            val p = pb.start()
            node = p
            val out = BufferedReader(InputStreamReader(p.inputStream))
            while (true) {
                val line = out.readLine() ?: break
                if (verbose) println("[server] $line")
                if (line.contains("OSHI v2 server on")) {
                    Thread({ runCatching { while (true) { val l = out.readLine() ?: break; if (verbose) println("[server] $l") } } }, "node-out")
                        .apply { isDaemon = true; start() }
                    return "http://127.0.0.1:$port"
                }
            }
            // The previous process may still hold the port for a moment: try again.
            p.destroy(); Thread.sleep(200)
        }
        throw AssertionError("server did not start")
    }

    private val profiles = HashMap<OshiClient, Pair<File, InMemorySecretStore>>()

    private fun client(url: String, name: String, recovery: String? = null): OshiClient {
        val home = dir("unbound-$name")
        val secrets = InMemorySecretStore()
        if (recovery != null) {
            val vault = KeyVault.open(File(home, KeyVault.FILE_NAME), secrets, null)
            IdentityStore.importRecoveryKey(vault, recovery)
        }
        return open(url, name, home, secrets)
    }

    private fun open(url: String, name: String, home: File, secrets: InMemorySecretStore): OshiClient =
        OshiClient(home = home, secretStore = secrets, serverUrl = url, displayName = name,
            log = { if (verbose) println("[$name] $it") }).also { clients += it; profiles[it] = home to secrets }

    /** Quit and relaunch on the same profile (the user restarted the app). */
    private fun restart(c: OshiClient, url: String, name: String): OshiClient {
        val (home, secrets) = profiles.getValue(c)
        c.close(); clients -= c
        return open(url, name, home, secrets)
    }

    private fun liveAccountSpk(id: DesktopIdentity, url: String): String? {
        val r = V2Http(DesktopV2Signer(id), url).get("/v2/keys/${DesktopV2Signer.encodeIdentity(id.userKey)}")
        return if (r.isSuccess) JSONObject(r.body).getJSONObject("signedPreKey").getString("key") else null
    }

    private fun wipeServer(flag: Boolean, vararg cs: OshiClient): String {
        val url = startServer(flag)
        cs.forEach { it.config.invalidate() }
        return url
    }

    /** A recovery key for an identity that has never touched the server (the phone's). */
    private fun phoneRecoveryKey(): String {
        val v = KeyVault.open(File(dir("unbound-phone"), KeyVault.FILE_NAME), InMemorySecretStore())
        return IdentityStore.exportRecoveryKey(IdentityStore.loadOrCreate(v))
    }

    private fun ticks(c: OshiClient, n: Int) = repeat(n) { c.pollBody() }

    // ==================================================================

    /**
     * The coordinator's production reading: this install PUBLISHED (its PrekeyStore says so),
     * then the server lost the bundle AND the binding. Before the fix: `/count` 404 → "count
     * unavailable, do not mint", the hourly gate, and `/v2/devices` 401 → "can't reach the server".
     */
    @Test
    fun publishedOnce_serverWiped_republishesThenRegisters() {
        var url = startServer(flag = true)
        val desk = client(url, "desk", phoneRecoveryKey())
        ticks(desk, 2)
        assertNotNull("first publish (no bundle on the server: a shared identity may publish)", liveAccountSpk(desk.identity, url))
        assertEquals(DeviceMailbox.Status.REGISTERED, desk.deviceMailbox.snapshot().status)

        // Server loses everything; the user restarts the app (production 18:44: the persisted
        // "published" state survived the restart and nothing was ever re-published).
        url = wipeServer(flag = true, desk)
        assertNull(liveAccountSpk(desk.identity, url))
        val desk2 = restart(desk, url, "desk")
        // What the client used to read as "count unavailable — do not mint":
        val probe = V2KeysClient(V2Http(DesktopV2Signer(desk2.identity), url), desk2.identity,
            com.oshi.desktop.store.PrekeyStore(KeyVault.open(File(dir("unbound-probe"), KeyVault.FILE_NAME), InMemorySecretStore())))
        assertEquals(V2KeysClient.BUNDLE_MISSING, probe.remainingCountOrMissing())
        assertNull(probe.remainingCount())

        ticks(desk2, 3)
        assertNotNull("the client re-published the account bundle", liveAccountSpk(desk2.identity, url))
        val list = V2Http(DesktopV2Signer(desk2.identity), url).get("/v2/devices", withUserHeader = true)
        assertEquals("the account is bound again (device routes answer)", 200, list.code)
    }

    /** Same, for an install that never registered as a device (production: Devices showed the error). */
    @Test
    fun publishedWhileMailboxOff_serverWipedWithMailboxOn_unboundIsSeenThenPublishThenRegister() {
        var url = startServer(flag = false)
        val desk = client(url, "desk", phoneRecoveryKey())
        ticks(desk, 1)
        assertNotNull(liveAccountSpk(desk.identity, url))

        url = wipeServer(flag = true, desk)
        // Tick 1: the gate is still inside its hour; the device list answers 401 unbound-grace.
        desk.pollBody()
        val afterFirst = desk.deviceMailbox.snapshot()
        assertTrue("the 401 unbound is recognised, not reported as a network failure",
            afterFirst.status == DeviceMailbox.Status.UNBOUND || afterFirst.status == DeviceMailbox.Status.REGISTERED)
        // Next ticks: publish (binds), then register as the first device of the account.
        ticks(desk, 3)
        assertNotNull("re-published within the next ticks, not in an hour", liveAccountSpk(desk.identity, url))
        val s = desk.deviceMailbox.snapshot()
        assertEquals(DeviceMailbox.Status.REGISTERED, s.status)
        assertTrue("it is the only device: it holds the account bundle", s.holdsAccountBundle)
    }

    /**
     * The original hypothesis: right after the switch the phone's bundle was live (FOREIGN), so
     * the imported install stood back — and was pinned for an hour; then the bundle and binding
     * vanished. The cached FOREIGN verdict must not outlive the server saying "unbound".
     */
    @Test
    fun foreignFirst_thenServerUnbound_theImportedInstallTakesTheAccountAndRegisters() {
        var url = startServer(flag = false)
        val phone = client(url, "phone")
        ticks(phone, 1)
        val phoneSpk = liveAccountSpk(phone.identity, url)
        assertNotNull(phoneSpk)
        val desk = client(url, "desk", IdentityStore.exportRecoveryKey(phone.identity))
        ticks(desk, 2)
        assertEquals("a foreign live bundle: the imported install does not overwrite it", phoneSpk, liveAccountSpk(phone.identity, url))
        phone.close()

        url = wipeServer(flag = true, desk)
        ticks(desk, 4)
        val deskSpk = liveAccountSpk(desk.identity, url)
        assertNotNull("the imported install published the account bundle once the server said unbound", deskSpk)
        val s = desk.deviceMailbox.snapshot()
        assertEquals(DeviceMailbox.Status.REGISTERED, s.status)
        assertTrue(s.holdsAccountBundle)
    }
}
