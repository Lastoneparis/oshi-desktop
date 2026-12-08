package com.oshi.desktop.ui.state

import com.oshi.desktop.DesktopIdentity
import com.oshi.desktop.DesktopV2Signer
import com.oshi.desktop.call.CallLane
import com.oshi.desktop.call.CallSignalClient
import com.oshi.desktop.call.CallState
import com.oshi.desktop.call.CallStateMachine
import com.oshi.desktop.call.CallTimeouts
import com.oshi.desktop.call.FakeCallServer
import com.oshi.desktop.store.ContactStore
import com.oshi.desktop.ui.state.CallScreenModel.Phase
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.UUID
import java.util.concurrent.Executor

/**
 * The window's call screen, driven by REAL lanes over a real socket (`FakeCallServer`, the
 * shipped call server's routes) — nothing mocked but the loudspeaker. Every test starts with
 * the event that would reach the window and asserts what it would draw and ring.
 */
class CallScreenModelTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val server = FakeCallServer()
    private var now = System.currentTimeMillis()
    /** __N3_CALL_TIMER_2026_12_02__ the monotonic clock; null = follows [now]. */
    private var mono: Long? = null
    private val direct = Executor { it.run() }

    @After
    fun tearDown() = server.close()

    private class FakeRinger : CallRinger {
        val log = ArrayList<String>()
        var ringing: String? = null
        override fun startIncoming() { log += "incoming"; ringing = "incoming" }
        override fun startRingback() { log += "ringback"; ringing = "ringback" }
        override fun stop() { ringing = null }
    }

    private inner class Party(contacts: ContactStore? = null) {
        val identity: DesktopIdentity = DesktopIdentity.generate()
        val address: String get() = identity.userKey
        val deviceId = "dev-" + UUID.randomUUID().toString().take(8)
        val machine = CallStateMachine(identity.userKey, contacts, deviceId)
        val lane = CallLane(
            myAddress = identity.userKey,
            myPrivateKey = identity.identity.priv,
            transport = CallSignalClient(server.baseUrl, DesktopV2Signer(identity)),
            deviceId = deviceId,
            machine = machine,
        ).also { it.siblingPushUrl = null } // answer/decline must not POST to production push
        val ringer = FakeRinger()
        val summaries = ArrayList<Triple<String, String, Boolean>>()
        val rated = ArrayList<String>()
        val missed = ArrayList<String>()
        val live = ArrayList<Boolean>()
        val model = CallScreenModel(
            lane = lane,
            labelFor = { if (it == address) "me" else "Alice Martin" },
            ringer = ringer,
            recordSummary = { peer, content, outgoing -> summaries += Triple(peer, content, outgoing) },
            afterCall = { callId, _, _, _ -> rated += callId },
            worker = direct,
            clock = { now },
            monoClock = { mono ?: now },
            onMissedCall = { peer, _ -> missed += peer },
            onCallLive = { live += it },
        ).also { m -> lane.onEvent = m::onEvent }

        fun poll() = lane.pollOnce(now)
        val screen get() = model.screen
    }

    @Test
    fun incomingAnswerConnectedHangUp() {
        val a = Party(); val b = Party()
        a.lane.call(b.address, now)

        now += 10; b.poll()
        assertEquals(Phase.INCOMING, b.screen!!.phase)
        assertEquals("Alice Martin", b.screen!!.label)
        assertEquals("AM", b.screen!!.initials)
        assertEquals("the phone must ring", "incoming", b.ringer.ringing)

        now += 10; b.model.answer()
        assertNull("answering stops the ring", b.ringer.ringing)
        assertEquals(Phase.CONNECTED, b.screen!!.phase)
        assertEquals(CallState.IN_CALL, b.lane.state)
        now += 10; a.poll()
        assertEquals(CallState.IN_CALL, a.lane.state)

        now += 65_000 // past the 3 s post-connect grace; a 65 s call
        a.lane.hangUp(nowMs = now)
        now += 10; b.poll()
        assertEquals(Phase.ENDED, b.screen!!.phase)
        assertEquals("call.ended.hungup", b.screen!!.endedKey)
        assertEquals("📱CALL_SUMMARY📱📞↙️call.incoming|1:05", b.summaries.single().second)
        assertEquals("a connected call reaches the rating policy", 1, b.rated.size)

        now += CallScreenModel.ENDED_SHOW_MS; b.model.tick(now)
        assertNull("the ended screen retires by itself", b.screen)
    }

    /**
     * __N3_CALL_TIMER_2026_12_02__ The timer is anchored at CONNECT (not at the ring) and runs on
     * the monotonic clock: a wall-clock step back of an hour during the call changes nothing.
     */
    @Test
    fun theTimerStartsAtConnectAndIgnoresWallClockSteps() {
        val a = Party(); val b = Party()
        mono = 1_000_000L
        a.lane.call(b.address, now)
        now += 10; b.poll()
        now += 20_000; mono = mono!! + 20_000 // rang for 20 s
        b.model.answer()
        assertEquals(Phase.CONNECTED, b.screen!!.phase)
        assertEquals("ringing time is not call time", 0L, b.screen!!.liveDurationSeconds(now, mono!!))
        now += 10; a.poll()
        now += 65_000; mono = mono!! + 65_000 // 65 s really passed
        assertEquals(65L, b.screen!!.liveDurationSeconds(now, mono!!))
        assertEquals("a wall-clock step back of 1 h is ignored", 65L, b.screen!!.liveDurationSeconds(now - 3_600_000, mono!!))
        a.lane.hangUp(nowMs = now)
        now += 10; mono = mono!! + 10; b.poll()
        assertEquals("📱CALL_SUMMARY📱📞↙️call.incoming|1:05", b.summaries.single().second)
    }

    @Test
    fun theTimerRepaintLandsOnTheNextWholeSecond() {
        assertEquals(1_015L, CallTimer.msToNextSecond(0))
        assertEquals(16L, CallTimer.msToNextSecond(999))
        assertEquals(515L, CallTimer.msToNextSecond(64_500))
        assertEquals(1_015L, CallTimer.msToNextSecond(-5))
    }

    @Test
    fun incomingDecline() {
        val a = Party(); val b = Party()
        a.lane.call(b.address, now)
        now += 10; b.poll()
        b.model.decline()
        assertNull(b.ringer.ringing)
        assertEquals(Phase.ENDED, b.screen!!.phase)
        assertEquals("call.ended.declined", b.screen!!.endedKey)
        assertEquals("📱CALL_SUMMARY📱📞↙️call.declined", b.summaries.single().second)
        assertTrue("a declined call is not rated", b.rated.isEmpty())

        now += 10; a.poll()
        assertEquals(CallState.ENDED, a.lane.state)
        assertEquals("call.ended.declined", a.screen!!.endedKey)
    }

    @Test
    fun remoteCancelStopsTheRingAndIsMissed() {
        val a = Party(); val b = Party()
        a.lane.call(b.address, now)
        now += 10; b.poll()
        assertEquals("incoming", b.ringer.ringing)

        now += CallTimeouts.END_GRACE_AFTER_DIAL_MS + 1_000
        a.lane.hangUp(nowMs = now)
        now += 10; b.poll()
        assertNull("the caller cancelled — the ring must stop", b.ringer.ringing)
        assertEquals("call.missed", b.screen!!.endedKey)
        assertEquals("📱MISSED_CALL📱❌call.missed", b.summaries.single().second)
    }

    @Test
    fun unansweredRingTimesOutAsMissed() {
        val a = Party(); val b = Party()
        a.lane.call(b.address, now)
        now += 10; b.poll()
        now += CallTimeouts.CALLEE_RING_MS + 1
        b.lane.tick(now)
        assertNull(b.ringer.ringing)
        assertEquals(Phase.ENDED, b.screen!!.phase)
        assertEquals("call.missed", b.screen!!.endedKey)
        assertEquals("📱MISSED_CALL📱❌call.missed", b.summaries.single().second)
    }

    @Test
    fun blockedCallerNeverRings() {
        val contacts = ContactStore(File(tmp.newFolder(), "contacts.json"))
        val a = Party()
        contacts.seen(a.address, now)
        contacts.block(a.address)
        val b = Party(contacts)

        a.lane.call(b.address, now)
        now += 10; b.poll()
        assertNull("no screen for a blocked caller", b.screen)
        assertTrue("and no ring, ever", b.ringer.log.isEmpty())
        assertTrue("and no history row", b.summaries.isEmpty())
        assertEquals(CallState.IDLE, b.lane.state)
        // __BLOCKED_BY_PEER_2026_09_24__ owner decision: NO missed-call trace of a blocked contact.
        now += CallTimeouts.CALLER_NO_ANSWER_MS + 1_000; b.lane.tick(now); b.poll()
        assertTrue("no missed-call notification", b.missed.isEmpty())
        assertTrue("no call-log entry", b.lane.calls().isEmpty())
        assertTrue("still no history row", b.summaries.isEmpty())
    }

    /**
     * __BLOCKED_BY_PEER_2026_09_24__ A peer that told us it blocks us is never dialled: the
     * screen ends at once on "Contact unavailable", and nothing reaches the call server (so no
     * VoIP push can wake the blocker's phone into a CallKit report).
     */
    @Test
    fun aPeerThatBlocksUsIsShownUnavailableAndNeverDialled() {
        val a = Party(); val b = Party()
        a.machine.isBlockedBy = { it == b.address }
        a.model.call(b.address)
        assertEquals(Phase.ENDED, a.screen!!.phase)
        assertEquals("call.error.unavailable", a.screen!!.endedKey)
        assertNull("no technical reason shown", a.screen!!.problem)
        assertNull(a.ringer.ringing)
        assertTrue("nothing was posted to the call server", server.postedBodies.isEmpty())
        now += 10; b.poll()
        assertNull(b.screen)
        assertTrue(b.ringer.log.isEmpty())
    }

    @Test
    fun outgoingCancel() {
        val a = Party(); val b = Party()
        a.model.call(b.address)
        assertEquals(Phase.OUTGOING, a.screen!!.phase)
        assertTrue("ringback started", a.screen!!.ringingBack)
        assertEquals("ringback", a.ringer.ringing)
        assertNotNull(a.screen!!.callId)

        now += 1_000; a.model.hangUp()
        assertNull(a.ringer.ringing)
        assertEquals(Phase.ENDED, a.screen!!.phase)
        assertEquals("📱CALL_SUMMARY📱📞↗️call.no.answer", a.summaries.single().second)
        assertTrue(a.summaries.single().third)
    }

    @Test
    fun aSecondCallWhileInACallIsDeclinedAndNeverRings() {
        val a = Party(); val b = Party(); val c = Party()
        a.lane.call(b.address, now)
        now += 10; b.poll(); b.model.answer()
        now += 10; a.poll()
        assertEquals(Phase.CONNECTED, b.screen!!.phase)
        val ringsBefore = b.ringer.log.size

        now += 10; c.lane.call(b.address, now)
        now += 10; b.poll()
        assertEquals("the call on screen is still A's", Phase.CONNECTED, b.screen!!.phase)
        assertEquals(a.address, b.screen!!.peer)
        assertEquals("no second ring over a live call", ringsBefore, b.ringer.log.size)

        // iOS declines a caller it cannot take (RACE 4): C's call ends as declined.
        now += 10; c.poll()
        assertEquals(CallState.ENDED, c.lane.state)
        assertEquals("call.ended.declined", c.screen!!.endedKey)
    }

    @Test
    fun muteIsRememberedAcrossTheMediaLeg() {
        val a = Party(); val b = Party()
        a.lane.call(b.address, now)
        now += 10; b.poll(); b.model.answer()
        b.model.toggleMute()
        assertTrue(b.screen!!.muted)
        assertTrue(b.lane.muted)
        b.model.toggleMute()
        assertTrue(!b.lane.muted)
    }

    // ------------------------------------------------ __CALL_PARITY_2026_09_23__

    @Test
    fun aMissedCallNotifiesOnceAndADeclinedOrAnsweredOneNever() {
        // Timed out: missed.
        run {
            val a = Party(); val b = Party()
            a.lane.call(b.address, now)
            now += 10; b.poll()
            now += CallTimeouts.CALLEE_RING_MS + 1
            b.lane.tick(now)
            assertEquals(listOf(a.address), b.missed)
            assertTrue("the caller has no missed call", a.missed.isEmpty())
        }
        // Caller cancelled while it rang: missed.
        run {
            val a = Party(); val b = Party()
            a.lane.call(b.address, now)
            now += 10; b.poll()
            now += CallTimeouts.END_GRACE_AFTER_DIAL_MS + 1_000
            a.lane.hangUp(nowMs = now)
            now += 10; b.poll()
            assertEquals(listOf(a.address), b.missed)
        }
        // Declined here: not missed.
        run {
            val a = Party(); val b = Party()
            a.lane.call(b.address, now)
            now += 10; b.poll()
            b.model.decline()
            assertTrue(b.missed.isEmpty())
        }
    }

    @Test
    fun theCallIsLiveExactlyWhileConnectedAndMinimizeRoundTrips() {
        val a = Party(); val b = Party()
        a.lane.call(b.address, now)
        now += 10; b.poll()
        assertTrue("ringing is not live", b.live.isEmpty())
        now += 10; b.model.answer()
        now += 10; a.poll(); b.poll()
        assertEquals(Phase.CONNECTED, b.screen!!.phase)
        assertEquals(listOf(true), b.live)

        b.model.setMinimized(true)
        assertTrue(b.screen!!.minimized)
        b.model.setMinimized(false)
        assertTrue(!b.screen!!.minimized)

        now += 65_000; b.model.hangUp()
        assertEquals(listOf(true, false), b.live)
        b.model.setMinimized(true)
        assertTrue("an ended call never minimizes", !b.screen!!.minimized)
        assertTrue(b.missed.isEmpty())
    }
}
