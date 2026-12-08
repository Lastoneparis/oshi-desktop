package com.oshi.desktop.ui.components

/**
 * __ENTER_SENDS_2026_12_02__ What Enter does in a chat composer (owner: "when I type a message
 * and press Enter, I want the message to be sent, not to go to a new line").
 *
 *  - Enter / numpad Enter            → send (when the send button would; otherwise nothing —
 *                                      an empty composer never fills up with blank lines)
 *  - Cmd/Ctrl+Enter                  → send, same rule
 *  - Shift+Enter, Alt/Option+Enter   → a newline, inserted by the composer itself
 *  - while an IME is composing (CJK) → untouched: that Enter commits the candidate
 *  - while the `@` / `/` list is open → untouched: the list picks the highlighted row
 *  - key-up, or any other key        → untouched
 *
 * Pure, so the whole table is a unit test (ComposerEnterKeyTest).
 */
object ComposerEnterKey {

    enum class Action {
        /** Consume the key and send. */
        SEND,
        /** Consume the key and insert "\n" at the caret (replacing any selection). */
        NEWLINE,
        /** Consume the key and do nothing (plain Enter with nothing to send). */
        SWALLOW,
        /** Not ours: let the text field / IME / popup have it. */
        PASS_THROUGH,
    }

    fun decide(
        isEnter: Boolean,
        isKeyDown: Boolean,
        shift: Boolean,
        alt: Boolean,
        ctrl: Boolean,
        meta: Boolean,
        composing: Boolean,
        popupOpen: Boolean,
        canSend: Boolean,
    ): Action {
        if (!isEnter || !isKeyDown) return Action.PASS_THROUGH
        if (composing) return Action.PASS_THROUGH
        val command = ctrl || meta
        if (!command && (shift || alt)) return Action.NEWLINE
        if (popupOpen) return Action.PASS_THROUGH
        return if (canSend) Action.SEND else Action.SWALLOW
    }

    /**
     * True when [after] is [before] with exactly one line break typed into it. Used to drop the
     * stray "\n" some platform paths (a KEY_TYPED or an input-method commit of the Return key)
     * can still deliver after the key-down that sent the message was consumed.
     */
    fun isOnlyAnInsertedLineBreak(before: String, after: String): Boolean {
        if (after.length != before.length + 1) return false
        var i = 0
        while (i < before.length && before[i] == after[i]) i++
        val c = after[i]
        return (c == '\n' || c == '\r') && after.regionMatches(i + 1, before, i, before.length - i)
    }
}
