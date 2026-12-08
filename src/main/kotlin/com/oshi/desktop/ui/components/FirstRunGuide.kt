package com.oshi.desktop.ui.components

import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import com.oshi.desktop.store.GuidePreferences
import com.oshi.desktop.ui.state.Lesson
import java.io.File

/**
 * __FIRST_RUN_GUIDE_2026_12_02__ "How to use OSHI" — since __INTERACTIVE_TOUR_DESKTOP_2026_12_04__
 * no longer five pages to read but "What do you want to learn?" ([TourLessonPickerDialog]),
 * whose "Show me" points at the real controls of this window ([Tour], [TourLayer]).
 *
 * WHEN is unchanged: shown ONCE, by itself, the first time the main window opens on a new
 * profile (after the identity was created or restored); an existing profile that updates never
 * gets it ([GuidePreferences.decide]). Skippable, and reopened from Settings › Help and from the
 * app menu. The lessons finished at least once are kept in the same file (the ticks).
 */
object FirstRunGuide {
    /** Snapshot state: the window composes the lesson list while this is true. */
    val open: MutableState<Boolean> = mutableStateOf(false)

    /** The lessons finished at least once (snapshot state: the ticks redraw when one is done). */
    val completedLessons: MutableState<Set<Lesson>> = mutableStateOf(emptySet())

    @Volatile private var store: GuidePreferences? = null

    /** At launch, before the vault opens (so "fresh profile" can still be told apart). */
    fun attach(home: File) {
        val prefs = GuidePreferences(File(home, GuidePreferences.FILE_NAME))
        store = prefs
        val stored = prefs.load()
        val seen = GuidePreferences.decide(
            stored,
            profileIsFresh = !File(home, com.oshi.desktop.store.KeyVault.FILE_NAME).exists(),
        )
        if (stored == null) runCatching { prefs.save(seen) }
        pendingFirstRun = !seen
        completedLessons.value = prefs.completedLessons().mapNotNull { n -> Lesson.entries.firstOrNull { it.name == n } }.toSet()
    }

    /** True until the guide has been shown once on this new profile. */
    @Volatile var pendingFirstRun: Boolean = false
        private set

    /** The main window is up: show it now if it was never shown. */
    fun showIfFirstRun() {
        if (pendingFirstRun) open.value = true
    }

    /** Settings › Help, the app menu. A lesson in progress is left first. */
    fun show() {
        Tour.close()
        open.value = true
    }

    /** Skipped, closed, or a lesson started: never shown by itself again. */
    fun dismiss() {
        open.value = false
        if (pendingFirstRun) {
            pendingFirstRun = false
            runCatching { store?.save(true) }
        }
    }

    /** A lesson's last card was confirmed: it gets its tick. */
    fun markLessonCompleted(lesson: Lesson) {
        completedLessons.value = completedLessons.value + lesson
        runCatching { store?.markLessonCompleted(lesson.name) }
    }
}
