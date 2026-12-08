package com.oshi.desktop.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.oshi.desktop.i18n.t
import com.oshi.desktop.media.effects.BackgroundChoice
import com.oshi.desktop.media.effects.CameraEffectsSettings
import com.oshi.desktop.media.effects.CameraFilter
import com.oshi.desktop.media.effects.EffectsProcessor
import com.oshi.desktop.media.effects.Pixels
import com.oshi.desktop.media.effects.Scene
import com.oshi.desktop.media.effects.SceneCategory
import com.oshi.desktop.media.effects.SceneRenderer
import com.oshi.desktop.media.effects.SegmentationEngine
import com.oshi.desktop.ui.OshiTheme
import kotlinx.coroutines.delay
import java.awt.FileDialog
import java.awt.image.BufferedImage
import java.io.File

/** __LIVE_CAMERA_EFFECTS_2026_12_02__ The three tabs of the camera's Effects bar. */
enum class EffectsTab { BACKGROUND, BEAUTY, FILTERS }

/** Small pictures for the tiles, drawn once per run (a few ms in all). */
internal object EffectThumbs {
    const val W = 128
    const val H = 72
    private val scenes = HashMap<Scene, ImageBitmap>()
    private val filters = HashMap<CameraFilter, ImageBitmap>()
    private var blur: ImageBitmap? = null

    private fun bitmap(argb: IntArray): ImageBitmap =
        BufferedImage(W, H, BufferedImage.TYPE_INT_RGB).also { it.setRGB(0, 0, W, H, argb, 0, W) }.toComposeImageBitmap()

    @Synchronized fun scene(s: Scene): ImageBitmap = scenes.getOrPut(s) { bitmap(SceneRenderer.render(s, W, H, t = 1.5)) }

    @Synchronized fun blur(): ImageBitmap = blur ?: bitmap(
        Pixels.boxBlur(SceneRenderer.render(Scene.OFFICE_STUDIO, W, H), W, H, radius = 4, passes = 3),
    ).also { blur = it }

    /** The modern office seen through each filter. */
    @Synchronized fun filter(f: CameraFilter): ImageBitmap = filters.getOrPut(f) {
        bitmap(SceneRenderer.render(Scene.OFFICE_MODERN, W, H).also { f.apply(it) })
    }
}

/**
 * The bar under the camera preview: Background / Beauty / Filters. Everything it changes goes
 * to [CameraEffectsSettings], which the capture thread reads on the next frame — so the preview
 * above IS the result, and it is what the photo or video will contain.
 */
@Composable
fun CameraEffectsBar(tab: EffectsTab, onTab: (EffectsTab) -> Unit, modifier: Modifier = Modifier) {
    val fx = CameraEffectsSettings.effects
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(OshiTheme.sm)) {
        ToolTabs(
            options = EffectsTab.entries,
            selected = tab,
            label = {
                when (it) {
                    EffectsTab.BACKGROUND -> t("desktop.camera.tab.background")
                    EffectsTab.BEAUTY -> t("desktop.camera.tab.beauty")
                    EffectsTab.FILTERS -> t("desktop.camera.tab.filters")
                }
            },
            icon = {
                when (it) {
                    EffectsTab.BACKGROUND -> ToolGlyph.LAYERS
                    EffectsTab.BEAUTY -> ToolGlyph.SPARKLE
                    EffectsTab.FILTERS -> ToolGlyph.STAR
                }
            },
            onSelect = onTab,
        )
        when (tab) {
            EffectsTab.BACKGROUND -> BackgroundTab(fx.background)
            EffectsTab.BEAUTY -> BeautyTab(fx.beautyOn, fx.beauty)
            EffectsTab.FILTERS -> FiltersTab(fx.filter)
        }
    }
}

@Composable
private fun BackgroundTab(current: BackgroundChoice) {
    var category by remember {
        mutableStateOf((current as? BackgroundChoice.Of)?.scene?.category ?: SceneCategory.OFFICE)
    }
    var customFailed by remember { mutableStateOf(false) }
    fun choose(b: BackgroundChoice) = CameraEffectsSettings.update { it.copy(background = b) }

    Row(horizontalArrangement = Arrangement.spacedBy(OshiTheme.xs)) {
        for (c in SceneCategory.entries) {
            val on = c == category
            Text(
                t(c.nameKey),
                style = OshiTheme.typography.labelMedium,
                color = if (on) Color.White else Ink.strong,
                modifier = Modifier.clip(OshiTheme.radiusMd)
                    .background(if (on) OshiTheme.brand else OshiTheme.separator.copy(alpha = 0.35f))
                    .clickable { category = c }
                    .padding(horizontal = OshiTheme.md, vertical = OshiTheme.xs),
            )
        }
    }
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(OshiTheme.sm),
    ) {
        EffectTile(t("desktop.camera.bg.none"), null, current == BackgroundChoice.None) { choose(BackgroundChoice.None) }
        EffectTile(t("desktop.camera.bg.blur"), EffectThumbs.blur(), current == BackgroundChoice.Blur) { choose(BackgroundChoice.Blur) }
        EffectTile(t("desktop.camera.bg.custom"), null, current is BackgroundChoice.Custom, glyph = ToolGlyph.FOLDER) {
            val f = pickBackgroundPicture()
            if (f != null) {
                if (EffectsProcessor.decodeImageFile(f.absolutePath) != null) {
                    customFailed = false
                    choose(BackgroundChoice.Custom(f.absolutePath))
                } else customFailed = true
            }
        }
        for (s in Scene.inCategory(category)) {
            EffectTile(t(s.nameKey), EffectThumbs.scene(s), (current as? BackgroundChoice.Of)?.scene == s) { choose(BackgroundChoice.Of(s)) }
        }
    }
    if (customFailed) ToolNotice(t("desktop.camera.bg.custom_failed"), tone = ToolTone.ERROR)
    if (current != BackgroundChoice.None) RoomNotice()
}

/** Only for an engine that needs the empty room (no segmentation model on this build). */
@Composable
private fun RoomNotice() {
    val seg = CameraEffectsSettings.segmenter
    // Deciding loads ONNX Runtime the first time: off the UI thread. Null = not known yet.
    var needsRoom by remember { mutableStateOf<Boolean?>(null) }
    var status by remember { mutableStateOf(SegmentationEngine.Status.NEEDS_ROOM) }
    LaunchedEffect(seg) {
        needsRoom = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { seg.needsRoom }
        if (needsRoom != true) return@LaunchedEffect
        while (true) { status = seg.status; delay(250) }
    }
    if (needsRoom != true) return
    when (status) {
        SegmentationEngine.Status.NEEDS_ROOM -> ToolNotice(t("desktop.camera.room.hint"), tone = ToolTone.INFO) {
            ToolButton(t("desktop.camera.room.learn"), icon = ToolGlyph.SPARKLE, style = ToolButtonStyle.PRIMARY) {
                seg.learn(System.currentTimeMillis())
            }
        }
        SegmentationEngine.Status.LEARNING -> ToolNotice(t("desktop.camera.room.learning"), tone = ToolTone.WARNING)
        SegmentationEngine.Status.READY -> ToolNotice(t("desktop.camera.room.ready"), tone = ToolTone.SUCCESS) {
            ToolButton(t("desktop.camera.room.relearn"), icon = ToolGlyph.REFRESH, style = ToolButtonStyle.QUIET) {
                seg.learn(System.currentTimeMillis())
            }
        }
    }
}

@Composable
private fun BeautyTab(on: Boolean, strength: Float) {
    ToolSwitchRow(t("desktop.camera.beauty.toggle"), t("desktop.camera.beauty.body"), on) { v ->
        CameraEffectsSettings.update { it.copy(beautyOn = v) }
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(OshiTheme.md)) {
        Text(t("desktop.camera.beauty.strength"), style = OshiTheme.typography.bodySmall, color = if (on) Ink.strong else Ink.soft)
        Slider(
            value = strength,
            onValueChange = { v -> CameraEffectsSettings.update { it.copy(beauty = v, beautyOn = true) } },
            enabled = on,
            valueRange = 0.1f..1f,
            colors = SliderDefaults.colors(thumbColor = OshiTheme.brand, activeTrackColor = OshiTheme.brand),
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun FiltersTab(current: CameraFilter) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(OshiTheme.sm),
    ) {
        for (f in CameraFilter.entries) {
            EffectTile(t(f.nameKey), EffectThumbs.filter(f), f == current) {
                CameraEffectsSettings.update { it.copy(filter = f) }
            }
        }
    }
    ToolHint(t("desktop.camera.filters.hint"))
}

@Composable
private fun EffectTile(label: String, thumb: ImageBitmap?, selected: Boolean, glyph: ToolGlyph? = null, onClick: () -> Unit) {
    Column(
        Modifier.width(96.dp).clip(OshiTheme.radiusMd).clickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.size(96.dp, 54.dp).clip(OshiTheme.radiusMd)
                .background(Color(0xFF1E1E24))
                .border(if (selected) 2.dp else 1.dp, if (selected) OshiTheme.brand else OshiTheme.separator, OshiTheme.radiusMd),
            contentAlignment = Alignment.Center,
        ) {
            if (thumb != null) Image(thumb, contentDescription = label, contentScale = ContentScale.Crop, modifier = Modifier.size(96.dp, 54.dp))
            else if (glyph != null) ToolIcon(glyph, Color.White.copy(alpha = 0.85f), size = 22.dp)
        }
        Text(
            label,
            style = OshiTheme.typography.labelSmall,
            color = if (selected) OshiTheme.brand else Ink.soft,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 2.dp),
        )
    }
}

private fun pickBackgroundPicture(): File? {
    val dialog = com.oshi.desktop.ui.DialogOwner.fileDialog(t("desktop.camera.bg.custom_title"), FileDialog.LOAD)
    dialog.setFilenameFilter { _, name -> name.substringAfterLast('.', "").lowercase() in setOf("jpg", "jpeg", "png", "webp", "gif", "bmp") }
    dialog.isVisible = true
    val name = dialog.file ?: return null
    return File(dialog.directory, name)
}
