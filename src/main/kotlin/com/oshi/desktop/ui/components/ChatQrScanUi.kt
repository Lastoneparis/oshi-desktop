package com.oshi.desktop.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.oshi.desktop.i18n.t
import com.oshi.desktop.pairing.QrCameraScanner
import com.oshi.desktop.pairing.QrMultiDecoder
import com.oshi.desktop.ui.OshiTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.awt.EventQueue
import java.awt.Toolkit
import java.io.File

/**
 * __CHAT_QR_SCAN_2026_11_30__ (Lastoneparis/OSHI#7) The in-chat QR scanner, opened from the
 * composer's "+" panel in a 1:1 or a group conversation.
 *
 * A desktop usually has no camera pointed at a code, so the first two ways in are a PICTURE:
 * an image file, or a screenshot already on the clipboard. Both are decoded here, locally,
 * by ZXing ([QrMultiDecoder] — every code in the picture, not only the first). The camera is
 * offered too, because this client already has one ([QrCameraScanner] over `CameraCapture`,
 * the same capture the contact screen and video calls use); no dependency was added.
 *
 * The panel decides nothing about the text: every read goes to [onCodes], where the composer
 * applies `ChatQrScan` (box or auto-send). [onCodes] returns whether to KEEP SCANNING — true
 * in auto-send mode (read code after code), false once a code is in the box (the panel then
 * closes so the user reads it). Its second argument reports a short status line back, now or
 * when the sends settle.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ChatQrScanPanel(
    autoSend: Boolean,
    onAutoSend: ((Boolean) -> Unit)?,
    onPickImage: (() -> File?)?,
    onCodes: (payloads: List<String>, report: (String) -> Unit) -> Boolean,
    onClose: () -> Unit,
    initialStatus: String? = null,
) {
    var status by remember { mutableStateOf(initialStatus) }
    var statusIsError by remember { mutableStateOf(false) }
    var working by remember { mutableStateOf(false) }
    var scanning by remember { mutableStateOf(false) }
    var frame by remember { mutableStateOf<ImageBitmap?>(null) }
    var cameraError by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val handle by rememberUpdatedState(onCodes)
    val close by rememberUpdatedState(onClose)
    val scanner = remember { QrCameraScanner { com.oshi.desktop.call.video.CameraCapture() } }
    // Closing the panel (or leaving the conversation) releases the camera.
    DisposableEffect(scanner) { onDispose { scanner.stop() } }

    val report: (String) -> Unit = { s -> status = s; statusIsError = false }
    fun fail(s: String) { status = s; statusIsError = true }

    /** On the UI thread: hand the codes over; close unless the composer keeps us scanning. */
    fun deliver(payloads: List<String>): Boolean {
        val keep = handle(payloads, report)
        if (!keep) { scanner.stop(); close() }
        return keep
    }

    fun decodeOutcome(outcome: QrMultiDecoder.Outcome) {
        when (outcome) {
            is QrMultiDecoder.Outcome.Found -> deliver(outcome.payloads)
            QrMultiDecoder.Outcome.NoneFound -> fail(t("desktop.chatqr.none_found"))
            QrMultiDecoder.Outcome.Unreadable -> fail(t("desktop.chatqr.unreadable"))
            QrMultiDecoder.Outcome.TooLarge -> fail(t("desktop.chatqr.too_large"))
        }
    }

    val fromImage: () -> Unit = {
        val file = onPickImage?.invoke()
        if (file != null) {
            working = true
            scope.launch {
                val outcome = withContext(Dispatchers.IO) { QrMultiDecoder.decode(file) }
                working = false
                decodeOutcome(outcome)
            }
        }
    }
    val fromClipboard: () -> Unit = {
        val contents = runCatching { Toolkit.getDefaultToolkit().systemClipboard.getContents(null) }.getOrNull()
        working = true
        scope.launch {
            val outcome = withContext(Dispatchers.IO) { QrMultiDecoder.imageFrom(contents)?.let { QrMultiDecoder.decode(it) } }
            working = false
            if (outcome == null) fail(t("desktop.chatqr.clipboard_empty")) else decodeOutcome(outcome)
        }
    }
    val startCamera: () -> Unit = {
        cameraError = null
        frame = null
        scanning = true
        scanner.start(object : QrCameraScanner.Listener {
            override fun onPreview(image: com.oshi.desktop.call.video.VideoImage) {
                val bmp = image.toImageBitmap()
                EventQueue.invokeLater { frame = bmp }
            }
            override fun onDecoded(payload: String): Boolean {
                // Asked on the scan thread; answered on the UI thread, where the draft lives.
                var keep = false
                runCatching { EventQueue.invokeAndWait { keep = deliver(listOf(payload)) } }
                return keep
            }
            override fun onFinished(payload: String?, error: String?, stopped: Boolean) {
                EventQueue.invokeLater {
                    scanning = false
                    frame = null
                    cameraError = error
                }
            }
        })
    }

    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = OshiTheme.md, vertical = OshiTheme.sm)
            .glass(
                OshiTheme.radiusXl,
                if (OshiTheme.palette.isDark) OshiTheme.surface else OshiTheme.surfaceElevated,
                OshiTheme.separator,
                raised = true,
            )
            .padding(OshiTheme.md),
        verticalArrangement = Arrangement.spacedBy(OshiTheme.md),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(OshiTheme.sm)) {
            GlyphIcon(Glyph.QR, OshiTheme.brand, 18.dp)
            Text(
                t("desktop.chatqr.title"),
                style = OshiTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = Ink.strong,
                modifier = Modifier.weight(1f),
            )
            GlyphButton(Glyph.CLOSE, t("common.cancel"), size = 30.dp, glyphSize = 15.dp) { scanner.stop(); onClose() }
        }

        FlowRow(horizontalArrangement = Arrangement.spacedBy(OshiTheme.sm), verticalArrangement = Arrangement.spacedBy(OshiTheme.sm)) {
            if (onPickImage != null) {
                ToolButton(t("desktop.chatqr.from_image"), icon = ToolGlyph.FOLDER, style = ToolButtonStyle.PRIMARY, enabled = !working, onClick = fromImage)
            }
            ToolButton(t("desktop.chatqr.from_clipboard"), icon = ToolGlyph.COPY, enabled = !working, onClick = fromClipboard)
            ToolButton(
                if (scanning) t("conv.new.stop_camera") else t("desktop.chatqr.camera"),
                icon = ToolGlyph.VIDEO,
                style = if (scanning) ToolButtonStyle.DANGER else ToolButtonStyle.SECONDARY,
            ) { if (scanning) scanner.stop() else startCamera() }
        }

        if (scanning || cameraError != null) {
            Box(
                Modifier.widthIn(max = 420.dp).fillMaxWidth().aspectRatio(16f / 9f).clip(OshiTheme.radiusMd).background(Color.Black),
                contentAlignment = Alignment.Center,
            ) {
                val f = frame
                when {
                    cameraError != null -> Column(Modifier.padding(OshiTheme.lg), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(t("pc.camera.unavailable"), style = OshiTheme.typography.bodyMedium, color = Color.White)
                        Text(cameraError!!, style = OshiTheme.typography.bodySmall, color = Color.White.copy(alpha = 0.75f))
                    }
                    f != null -> Image(f, contentDescription = t("desktop.chatqr.camera"), contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
                    else -> Text(t("conv.new.opening_camera"), style = OshiTheme.typography.bodySmall, color = Color.White.copy(alpha = 0.8f))
                }
            }
            if (scanning) Text(t("desktop.chatqr.camera_hint"), style = OshiTheme.typography.bodySmall, color = Ink.soft)
        }

        if (onAutoSend != null) {
            Row(
                Modifier.fillMaxWidth().clip(OshiTheme.radiusMd)
                    .background(if (autoSend) OshiTheme.brand.copy(alpha = 0.10f) else Color.Transparent)
                    .clickable(role = Role.Switch) { onAutoSend(!autoSend) }
                    .padding(horizontal = OshiTheme.md, vertical = OshiTheme.sm),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(OshiTheme.md),
            ) {
                Column(Modifier.weight(1f)) {
                    Text(t("desktop.chatqr.auto_send"), style = OshiTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, color = Ink.strong)
                    Text(t("desktop.chatqr.auto_send.detail"), style = OshiTheme.typography.bodySmall, color = Ink.soft)
                }
                androidx.compose.material3.Switch(checked = autoSend, onCheckedChange = onAutoSend)
            }
        }

        status?.let {
            Text(it, style = OshiTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold, color = if (statusIsError) OshiTheme.danger else OshiTheme.brand)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(OshiTheme.sm), verticalAlignment = Alignment.Top) {
            GlyphIcon(Glyph.LOCK, Ink.soft, 14.dp)
            Spacer(Modifier.width(2.dp))
            Text(t("desktop.chatqr.hint"), style = OshiTheme.typography.bodySmall, color = Ink.soft)
        }
    }
}
