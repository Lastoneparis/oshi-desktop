package com.oshi.desktop.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.oshi.desktop.i18n.t
import com.oshi.desktop.ui.OshiTheme

/**
 * __CONTACT_PANEL_2026_12_15__ Shown once, on the first window after a recovery key was
 * restored (first run "Import", `--restore-identity`, or "Use my phone's account").
 *
 * A recovery key carries the IDENTITY only. History and groups never ride with it: they live
 * on the other device and come across through direct device sync (Settings › Linked devices,
 * `DesktopDevSync`), which needs both devices online and an approval. Without this note the
 * person sees their own key and an empty list and reasonably concludes the restore failed or
 * is "still copying" — the exact report that prompted it (phone → tablet, Android).
 */
object RestoredIdentityNotice {
    val open: MutableState<Boolean> = mutableStateOf(false)
}

@Composable
fun RestoredIdentityDialog(onOpenLinkedDevices: () -> Unit, onDismiss: () -> Unit) {
    OshiAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(t("desktop.restore.history.title"), style = OshiTheme.typography.titleMedium, color = OshiTheme.textPrimary) },
        text = {
            Column(Modifier.widthIn(max = 440.dp), verticalArrangement = Arrangement.spacedBy(OshiTheme.sm)) {
                Text(
                    t("desktop.restore.history.body", t("settings.title"), t("devsync.title")),
                    style = OshiTheme.typography.bodyMedium, color = Ink.strong,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onDismiss(); onOpenLinkedDevices() }) {
                Text(t("desktop.restore.history.open"), color = OshiTheme.brand, fontWeight = FontWeight.SemiBold)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(t("common.close"), color = OshiTheme.textPrimary) } },
    )
}
