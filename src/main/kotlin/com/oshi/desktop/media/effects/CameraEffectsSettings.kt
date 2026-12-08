package com.oshi.desktop.media.effects

import androidx.compose.runtime.mutableStateOf
import com.oshi.desktop.call.video.VideoSource
import com.oshi.desktop.store.CameraEffectsPreferences
import java.io.File

/**
 * __LIVE_CAMERA_EFFECTS_2026_12_02__ The one live look, shared by the composer's camera and
 * calls. Snapshot state for the UI; [current] / [forCalls] are read by capture threads once
 * per frame (a volatile read of an immutable value). Every change is saved.
 *
 * One [segmenter] for the process: a room learned in the camera panel is the same room in the
 * next call.
 */
object CameraEffectsSettings {
    private val state = mutableStateOf(CameraEffects())
    private val callsState = mutableStateOf(false)
    @Volatile private var snapshot = CameraEffects()
    @Volatile private var callsOn = false
    @Volatile private var store: CameraEffectsPreferences? = null

    /** The model when ONNX Runtime loads here, else "Learn my room". */
    val segmenter: SegmentationEngine = AutoSegmenter()

    /** Compose-observable. */
    val effects: CameraEffects get() = state.value
    val inCalls: Boolean get() = callsState.value

    /** Capture threads. */
    val current: CameraEffects get() = snapshot
    val forCalls: CameraEffects? get() = if (callsOn) snapshot else null

    fun attach(home: File) {
        val prefs = CameraEffectsPreferences(File(home, CameraEffectsPreferences.FILE_NAME))
        store = prefs
        val s = prefs.load()
        set(s.effects, save = false)
        setInCalls(s.inCalls, save = false)
    }

    fun update(f: (CameraEffects) -> CameraEffects) = set(f(snapshot))

    fun set(fx: CameraEffects, save: Boolean = true) {
        snapshot = fx; state.value = fx
        if (save) persist()
    }

    fun setInCalls(on: Boolean, save: Boolean = true) {
        callsOn = on; callsState.value = on
        if (save) persist()
    }

    private fun persist() {
        runCatching { store?.save(CameraEffectsPreferences.Stored(snapshot, callsOn)) }
    }

    /** The composer's camera: always the chosen look. */
    fun wrapForCamera(src: VideoSource): VideoSource = EffectsVideoSource(src, segmenter, { current })

    /** A call: only when "Camera effects" is on in the call's devices menu (default off). */
    fun wrapForCall(src: VideoSource): VideoSource = EffectsVideoSource(src, segmenter, { forCalls })
}
