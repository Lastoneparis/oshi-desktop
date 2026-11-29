package com.oshi.desktop.store

import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/**
 * __SWITCH_TO_PHONE_ACCOUNT_2026_11_29__ "Use my phone's account on this computer" for someone
 * who already has a desktop account.
 *
 * A user report (29/11): "I've used the PC version for a few weeks — could I connect directly
 * without recreating an account?". Importing the phone's recovery key existed since 22/09, but
 * ONLY on the very first launch, before an identity exists ([IdentityStore.importRecoveryKey]
 * refuses a vault that already holds one, on purpose). Anyone who clicked "Create new" once had
 * a single way back to that screen: Delete account — which erases the desktop account on the
 * server and cannot be undone. That is far too high a price for "I want my phone's account here".
 *
 * So the switch never deletes anything. Settings writes [REQUEST_FILE] and the app quits; the
 * next launch, while it holds the profile's single-instance lock and before ANY store is opened,
 * MOVES the whole data directory aside to a dated sibling ([archive]) and starts on an empty one,
 * where the existing import screen does the rest. The old desktop account — keys, chats,
 * contacts, media — sits intact in that sibling and opens again with `--home <that folder>`.
 * If the person closes the import screen without importing, [undo] puts it straight back.
 *
 * The OS key store is untouched: since 1.5.0 every vault names its own key entry
 * (`keyAccount` in `keyvault.json`), so the archived vault keeps opening, and the fresh one
 * mints a new entry instead of reusing the old one.
 */
object AccountSwitch {
    /** Written in the data directory by Settings; consumed at the next launch. Holds no secret. */
    const val REQUEST_FILE = "switch-to-phone-account.request"

    /** Written in the NEW data directory: where the previous profile went (for [undo]). */
    const val ARCHIVE_POINTER = "previous-profile.path"

    private val STAMP = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss")

    fun request(home: File) {
        File(home, REQUEST_FILE).writeText(System.currentTimeMillis().toString(), Charsets.UTF_8)
    }

    fun isRequested(home: File): Boolean = File(home, REQUEST_FILE).isFile

    fun cancelRequest(home: File) {
        runCatching { File(home, REQUEST_FILE).delete() }
    }

    /** The dated sibling the profile is moved to. Never an existing path. */
    internal fun archiveDirFor(home: File, now: LocalDateTime = LocalDateTime.now()): File {
        val parent = home.absoluteFile.parentFile ?: throw IllegalStateException("data directory has no parent: $home")
        val base = "${home.name}-before-phone-account-${STAMP.format(now)}"
        var candidate = File(parent, base)
        var n = 2
        while (candidate.exists()) candidate = File(parent, "$base-${n++}")
        return candidate
    }

    /**
     * Move [home] to a new sibling and recreate it empty. The caller must hold no open file in
     * [home] (release the [HomeLock] first: on Windows an open file blocks a directory move).
     * The request marker goes along with the archive and is removed there, so a crash right
     * after the move cannot archive the fresh profile on the following launch.
     *
     * @return the archive directory.
     */
    fun archive(home: File, now: LocalDateTime = LocalDateTime.now()): File {
        val target = archiveDirFor(home, now)
        Files.move(home.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE)
        runCatching { File(target, REQUEST_FILE).delete() }
        DesktopPaths.ensurePrivateDir(home)
        File(home, ARCHIVE_POINTER).writeText(target.absolutePath, Charsets.UTF_8)
        return target
    }

    /** The archive recorded by [archive] in this (fresh) profile, if it still exists. */
    fun pendingArchive(home: File): File? {
        val pointer = File(home, ARCHIVE_POINTER)
        if (!pointer.isFile) return null
        val dir = File(pointer.readText(Charsets.UTF_8).trim())
        return dir.takeIf { it.isDirectory && File(it, KeyVault.FILE_NAME).isFile }
    }

    /** The import finished: the pointer is no longer needed (the archive itself is kept). */
    fun forgetArchive(home: File) {
        runCatching { File(home, ARCHIVE_POINTER).delete() }
    }

    /**
     * Put the previous profile back: only when [home] holds no vault of its own (nothing was
     * imported or created there), so this can never discard an account. The caller must hold
     * no open file in [home].
     *
     * @return true when the previous profile is back in place.
     */
    fun undo(home: File): Boolean {
        val archive = pendingArchive(home) ?: return false
        if (File(home, KeyVault.FILE_NAME).exists()) return false
        // The fresh profile holds only small preference files written before the vault opened.
        if (!home.deleteRecursively()) return false
        Files.move(archive.toPath(), home.toPath(), StandardCopyOption.ATOMIC_MOVE)
        return true
    }
}
