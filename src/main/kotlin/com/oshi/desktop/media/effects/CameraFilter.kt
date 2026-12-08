package com.oshi.desktop.media.effects

/**
 * __LIVE_CAMERA_EFFECTS_2026_12_02__ The ten colour looks of the camera's Effects › Filters tab.
 *
 * Each is a 4×5 colour matrix in Skia's layout (row-major, R G B A rows, the 5th column a
 * translation in 0‥1 units), so the same numbers drive [apply] on the capture thread and
 * [org.jetbrains.skia.ColorFilter.makeMatrix] for a chip's swatch. Built from a few named
 * operations ([ColorMatrices]) rather than typed by hand, so "Cinema" reads as what it is:
 * more contrast, a little less colour, warm highlights.
 *
 * [id] is persisted (camera-effects.json) — never rename one, add instead.
 */
enum class CameraFilter(val id: String, val matrix: FloatArray) {
    NATURAL("natural", ColorMatrices.IDENTITY),
    WARM("warm", ColorMatrices.scale(1.08f, 1.01f, 0.88f, offset = floatArrayOf(0.02f, 0.01f, 0f))),
    COOL("cool", ColorMatrices.scale(0.90f, 0.99f, 1.10f, offset = floatArrayOf(0f, 0.01f, 0.03f))),
    CINEMA(
        "cinema",
        ColorMatrices.concat(
            ColorMatrices.contrast(1.18f),
            ColorMatrices.saturation(0.82f),
            ColorMatrices.scale(1.05f, 1.0f, 0.93f, offset = floatArrayOf(0f, 0.005f, 0.02f)),
        ),
    ),
    VINTAGE(
        "vintage",
        ColorMatrices.concat(
            ColorMatrices.brightness(0.04f),
            ColorMatrices.contrast(0.88f),
            ColorMatrices.mix(ColorMatrices.SEPIA, ColorMatrices.IDENTITY, 0.45f),
        ),
    ),
    MONO("mono", ColorMatrices.concat(ColorMatrices.contrast(1.10f), ColorMatrices.saturation(0f))),
    POP("pop", ColorMatrices.concat(ColorMatrices.contrast(1.10f), ColorMatrices.saturation(1.45f))),
    PASTEL(
        "pastel",
        ColorMatrices.concat(ColorMatrices.brightness(0.07f), ColorMatrices.contrast(0.84f), ColorMatrices.saturation(0.72f)),
    ),
    NIGHT(
        "night",
        ColorMatrices.concat(
            ColorMatrices.brightness(-0.03f),
            ColorMatrices.scale(0.84f, 0.92f, 1.16f, offset = floatArrayOf(0f, 0f, 0.02f)),
            ColorMatrices.saturation(0.70f),
        ),
    ),
    /** The brand: violet shadows, a pink lift in the highlights. */
    OSHI(
        "oshi",
        ColorMatrices.concat(
            ColorMatrices.scale(1.04f, 0.94f, 1.10f, offset = floatArrayOf(0.025f, 0f, 0.04f)),
            ColorMatrices.saturation(1.12f),
        ),
    ),
    ;

    val isIdentity: Boolean get() = this == NATURAL

    /** i18n key of the chip label. */
    val nameKey: String get() = "desktop.camera.filter.$id"

    /** Apply in place to packed 0xAARRGGBB pixels; alpha is kept. */
    fun apply(argb: IntArray) {
        if (isIdentity) return
        ColorMatrices.apply(matrix, argb)
    }

    /** ← / →, wrapping. */
    fun step(delta: Int): CameraFilter = entries[((ordinal + delta) % entries.size + entries.size) % entries.size]

    companion object {
        fun byId(id: String?): CameraFilter = entries.firstOrNull { it.id == id } ?: NATURAL
    }
}

/** 4×5 colour matrices, Skia layout, translations in 0‥1. Pure; unit-tested. */
object ColorMatrices {
    val IDENTITY = floatArrayOf(
        1f, 0f, 0f, 0f, 0f,
        0f, 1f, 0f, 0f, 0f,
        0f, 0f, 1f, 0f, 0f,
        0f, 0f, 0f, 1f, 0f,
    )

    /** The classic sepia weights. */
    val SEPIA = floatArrayOf(
        0.393f, 0.769f, 0.189f, 0f, 0f,
        0.349f, 0.686f, 0.168f, 0f, 0f,
        0.272f, 0.534f, 0.131f, 0f, 0f,
        0f, 0f, 0f, 1f, 0f,
    )

    // Rec. 709 luma — what "grey" means for a saturation of 0.
    private const val LR = 0.2126f
    private const val LG = 0.7152f
    private const val LB = 0.0722f

    fun scale(r: Float, g: Float, b: Float, offset: FloatArray = floatArrayOf(0f, 0f, 0f)) = floatArrayOf(
        r, 0f, 0f, 0f, offset[0],
        0f, g, 0f, 0f, offset[1],
        0f, 0f, b, 0f, offset[2],
        0f, 0f, 0f, 1f, 0f,
    )

    fun saturation(s: Float): FloatArray {
        val i = 1f - s
        return floatArrayOf(
            LR * i + s, LG * i, LB * i, 0f, 0f,
            LR * i, LG * i + s, LB * i, 0f, 0f,
            LR * i, LG * i, LB * i + s, 0f, 0f,
            0f, 0f, 0f, 1f, 0f,
        )
    }

    /** Around mid-grey, so 0.5 stays 0.5. */
    fun contrast(c: Float): FloatArray {
        val t = (1f - c) / 2f
        return floatArrayOf(
            c, 0f, 0f, 0f, t,
            0f, c, 0f, 0f, t,
            0f, 0f, c, 0f, t,
            0f, 0f, 0f, 1f, 0f,
        )
    }

    fun brightness(b: Float) = floatArrayOf(
        1f, 0f, 0f, 0f, b,
        0f, 1f, 0f, 0f, b,
        0f, 0f, 1f, 0f, b,
        0f, 0f, 0f, 1f, 0f,
    )

    /** `a·k + b·(1−k)`, element-wise. */
    fun mix(a: FloatArray, b: FloatArray, k: Float) = FloatArray(20) { a[it] * k + b[it] * (1f - k) }

    /** `concat(A, B, C)` = apply A first, then B, then C. */
    fun concat(vararg ms: FloatArray): FloatArray = ms.reduce { acc, m -> multiply(m, acc) }

    /** The matrix that applies [first] then [second]. */
    fun multiply(second: FloatArray, first: FloatArray): FloatArray {
        val out = FloatArray(20)
        for (r in 0 until 4) {
            for (c in 0 until 4) {
                var s = 0f
                for (k in 0 until 4) s += second[r * 5 + k] * first[k * 5 + c]
                out[r * 5 + c] = s
            }
            var t = second[r * 5 + 4]
            for (k in 0 until 4) t += second[r * 5 + k] * first[k * 5 + 4]
            out[r * 5 + 4] = t
        }
        return out
    }

    /** Apply to packed ARGB in place (alpha row ignored — camera frames are opaque). */
    fun apply(m: FloatArray, argb: IntArray) {
        val m0 = m[0]; val m1 = m[1]; val m2 = m[2]; val m4 = m[4] * 255f
        val m5 = m[5]; val m6 = m[6]; val m7 = m[7]; val m9 = m[9] * 255f
        val m10 = m[10]; val m11 = m[11]; val m12 = m[12]; val m14 = m[14] * 255f
        for (i in argb.indices) {
            val p = argb[i]
            val r = ((p shr 16) and 0xFF).toFloat()
            val g = ((p shr 8) and 0xFF).toFloat()
            val b = (p and 0xFF).toFloat()
            val nr = clamp255(m0 * r + m1 * g + m2 * b + m4)
            val ng = clamp255(m5 * r + m6 * g + m7 * b + m9)
            val nb = clamp255(m10 * r + m11 * g + m12 * b + m14)
            argb[i] = (p and -0x1000000) or (nr shl 16) or (ng shl 8) or nb
        }
    }

    internal fun clamp255(v: Float): Int = when {
        v <= 0f -> 0
        v >= 255f -> 255
        else -> (v + 0.5f).toInt()
    }
}
