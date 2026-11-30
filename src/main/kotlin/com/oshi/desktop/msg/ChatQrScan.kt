package com.oshi.desktop.msg

/**
 * __CHAT_QR_SCAN_2026_11_30__ (Lastoneparis/OSHI#7) What the in-chat QR scanner does with
 * what it read — the decision, with no window, no camera and no network.
 *
 * Two modes, the same on every platform:
 *
 *  * **Default** — every code read goes INTO THE MESSAGE BOX ([appendToDraft]); the user
 *    reads it and presses Send. An OSHI contact or invite QR is just text here.
 *  * **Auto-send** (a remembered switch) — each code read is sent at once as an ordinary
 *    text message to the open conversation, through the normal send path. Three things are
 *    NOT sent and go to the box instead, so nothing read is ever lost:
 *      - a payload longer than [MAX_AUTO_SEND_CHARS];
 *      - a payload that IS a control payload ([ControlPrefix]) — the send path refuses those
 *        and would drop it;
 *      - (an empty payload has nothing to put anywhere and is simply skipped.)
 *    And the same payload is never sent twice IN A ROW, across scans: a camera sees the same
 *    code in frame after frame, a user pastes the same screenshot twice. A different code in
 *    between resets that, so A, B, A sends three messages.
 */
object ChatQrScan {

    /**
     * Longest payload auto-send will put on the wire unread. A QR code tops out at 7 089
     * digits / 4 296 alphanumerics / 2 953 bytes, so a real code is under this; the cap is
     * the "this is not a short code, look at it first" line rather than a protocol limit.
     */
    const val MAX_AUTO_SEND_CHARS = 4096

    data class Plan(
        /** Send these, in order, as separate text messages. */
        val send: List<String>,
        /** Put these in the message box for the user to review. */
        val toBox: List<String>,
        /** Read again right after being sent: dropped. */
        val repeats: Int,
        /** What [send]'s last entry leaves as "the last one sent" (unchanged if none). */
        val lastSent: String?,
    )

    /**
     * Decide for one batch of codes (one image, or one camera read).
     *
     * [lastSent] is the last payload auto-send put on the wire in this conversation; the
     * returned [Plan.lastSent] is what to remember for the next batch.
     */
    fun plan(payloads: List<String>, autoSend: Boolean, lastSent: String?): Plan {
        val cleaned = payloads.map { normalize(it) }.filter { it.isNotEmpty() }.distinct()
        if (!autoSend) return Plan(emptyList(), cleaned, 0, lastSent)
        val send = ArrayList<String>()
        val box = ArrayList<String>()
        var repeats = 0
        var last = lastSent
        for (p in cleaned) {
            when {
                p.length > MAX_AUTO_SEND_CHARS || ControlPrefix.isControl(p) -> box += p
                p == last -> repeats++
                else -> { send += p; last = p }
            }
        }
        return Plan(send, box, repeats, last)
    }

    /**
     * The box after adding [texts]: each on its own line, after what is already typed. Text
     * already in the box is kept exactly; a trailing newline is not doubled.
     */
    fun appendToDraft(draft: String, texts: List<String>): String {
        val add = texts.filter { it.isNotEmpty() }
        if (add.isEmpty()) return draft
        val joined = add.joinToString("\n")
        return when {
            draft.isBlank() -> joined
            draft.endsWith("\n") -> draft + joined
            else -> draft + "\n" + joined
        }
    }

    /**
     * A decoded QR text as a message body: line endings made `\n` (a code written on Windows
     * carries `\r\n`), outer whitespace trimmed. The inside is never touched — a URL, a Wi-Fi
     * string or an OSHI address must arrive byte for byte.
     */
    fun normalize(payload: String): String = payload.replace("\r\n", "\n").replace('\r', '\n').trim()
}
