package com.oshi.desktop.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.oshi.desktop.feed.FeedGeo
import com.oshi.desktop.feed.FeedTags
import com.oshi.desktop.group.ChannelFeedConfig
import com.oshi.desktop.i18n.t
import com.oshi.desktop.ui.OshiTheme

/** __FEED_V2_2026_12_08__ What the "Publish in Feed" sheet shows (§B.6). */
data class PublishFeedForm(
    val groupId: String,
    val handle: String,
    val title: String,
    /** The channel's settings this device last chose (null = never in the Feed from here). */
    val config: ChannelFeedConfig?,
    /** Recent admin posts (id, preview, sent at), newest first, ≤ 20. */
    val candidates: List<Triple<String, String, Long>>,
    /** The server is known to be v1: the options will apply once it supports them. */
    val v1Server: Boolean = false,
)

/**
 * §B.6 "Publish in Feed": status, mode (all / selected / off), up to 5 topics, an optional place
 * (a city → its 4-char geohash; never the device position), comments on/off, "Also post my last
 * messages", the public-content consent and "Publish channel".
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PublishInFeedDialog(
    form: PublishFeedForm,
    busy: Boolean,
    error: String?,
    onPublish: (ChannelFeedConfig, List<String>) -> Unit,
    onDismiss: () -> Unit,
    /** Renders only: the message picker already open, with these ids ticked. */
    initialPicking: Boolean = false,
    initialChosen: Set<String> = emptySet(),
) {
    val start = form.config ?: ChannelFeedConfig(ChannelFeedConfig.Mode.ALL)
    var mode by remember(form.groupId) { mutableStateOf(if (form.config == null) ChannelFeedConfig.Mode.ALL else start.mode) }
    var topics by remember(form.groupId) { mutableStateOf(start.topics) }
    var custom by remember(form.groupId) { mutableStateOf("") }
    var geo by remember(form.groupId) { mutableStateOf(start.geo) }
    var place by remember(form.groupId) { mutableStateOf(start.place) }
    var comments by remember(form.groupId) { mutableStateOf(start.comments) }
    var also by remember(form.groupId) { mutableStateOf(initialChosen) }
    var picking by remember(form.groupId) { mutableStateOf(initialPicking) }
    val status = when (form.config?.mode) {
        ChannelFeedConfig.Mode.ALL -> t("desktop.fv2.pub_status_all")
        ChannelFeedConfig.Mode.SELECTED -> t("desktop.fv2.pub_status_selected")
        else -> t("desktop.fv2.pub_status_off")
    }
    fun addTopic(raw: String) {
        val tag = FeedTags.fromInput(raw) ?: return
        if (tag !in topics && topics.size < 5) topics = topics + tag
        custom = ""
    }
    OshiAlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(OshiTheme.sm)) {
                GlyphIcon(Glyph.BROADCAST, OshiTheme.brand, 22.dp)
                Column {
                    Text(t("desktop.fv2.pub_title"), style = OshiTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, color = OshiTheme.textPrimary)
                    Text("${form.title} · @${form.handle} · $status", fontSize = 12.sp, color = Ink.soft, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        },
        text = {
            Column(Modifier.width(520.dp)) {
            androidx.compose.runtime.CompositionLocalProvider(androidx.compose.material3.LocalMinimumInteractiveComponentSize provides 0.dp) {
            Column(Modifier.fillMaxWidth().heightIn(max = 480.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(OshiTheme.xs)) {
                for (m in listOf(ChannelFeedConfig.Mode.ALL, ChannelFeedConfig.Mode.SELECTED, ChannelFeedConfig.Mode.OFF)) {
                    Row(
                        Modifier.fillMaxWidth().clip(OshiTheme.radiusSm).clickable(role = Role.RadioButton) { mode = m }.padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = mode == m, onClick = { mode = m }, modifier = Modifier.padding(6.dp), colors = RadioButtonDefaults.colors(selectedColor = OshiTheme.brand))
                        Text(when (m) {
                            ChannelFeedConfig.Mode.ALL -> t("desktop.fv2.pub_mode_all")
                            ChannelFeedConfig.Mode.SELECTED -> t("desktop.fv2.pub_mode_selected")
                            ChannelFeedConfig.Mode.OFF -> t("desktop.fv2.pub_mode_off")
                        }, fontSize = 14.sp, color = Ink.strong)
                    }
                }
                if (mode != ChannelFeedConfig.Mode.OFF) {
                    Section(t("desktop.fv2.pub_topics"))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (slug in (FeedTags.STARTER_TOPICS + topics.filter { it !in FeedTags.STARTER_TOPICS })) {
                            val on = slug in topics
                            PubChip(if (slug in FeedTags.STARTER_TOPICS) topicLabel(slug) else "#$slug", on, enabled = on || topics.size < 5) {
                                topics = if (on) topics - slug else topics + slug
                            }
                        }
                    }
                    if (topics.size < 5) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(OshiTheme.sm)) {
                        FeedField(custom, t("desktop.fv2.interests_custom"), Modifier.weight(1f), onEnter = { addTopic(custom) }) { custom = it.take(40) }
                        GlyphButton(Glyph.PLUS, t("desktop.fv2.interests_custom")) { addTopic(custom) }
                    }
                    Section(t("desktop.fv2.pub_place"))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        GlyphIcon(Glyph.MAP_PIN, if (geo != null) FeedTokens.nearby else Ink.soft, 16.dp)
                        Spacer(Modifier.width(6.dp))
                        Text(place?.let { t("desktop.fv2.location_current", it) } ?: (geo ?: t("desktop.fv2.pub_place_none")), fontSize = 14.sp, color = Ink.strong, modifier = Modifier.weight(1f))
                        if (geo != null) TextAction(t("desktop.fv2.pub_place_none")) { geo = null; place = null }
                    }
                    CityPicker(null) { loc ->
                        val p = loc.point ?: return@CityPicker
                        geo = FeedGeo.encode(p.lat, p.lon, 4)
                        place = loc.name
                    }
                    Text(t("desktop.fv2.pub_place_hint"), fontSize = 12.sp, color = Ink.soft)
                    Row(Modifier.fillMaxWidth().padding(top = OshiTheme.xs), verticalAlignment = Alignment.CenterVertically) {
                        Text(t("desktop.fv2.pub_comments"), fontSize = 14.sp, color = Ink.strong, modifier = Modifier.weight(1f))
                        Switch(checked = comments, onCheckedChange = { comments = it }, colors = SwitchDefaults.colors(checkedTrackColor = OshiTheme.brandFill))
                    }
                }
            }
            }
                // §B.6 "Also post my last messages": outside the scroll area, always in view.
                if (mode != ChannelFeedConfig.Mode.OFF) Column(verticalArrangement = Arrangement.spacedBy(OshiTheme.xs)) {
                    Section(t("desktop.fv2.pub_also"))
                    if (form.candidates.isEmpty()) Text(t("desktop.fv2.pub_also_none"), fontSize = 12.sp, color = Ink.soft)
                    // One row in the sheet; the list itself opens in its own picker so every
                    // section of the sheet stays reachable without scrolling.
                    else Row(
                        Modifier.fillMaxWidth().heightIn(min = 44.dp).clip(OshiTheme.radiusSm).background(OshiTheme.textPrimary.copy(alpha = 0.05f))
                            .focusRing(OshiTheme.radiusSm).clickable(role = Role.Button) { picking = true }
                            .padding(horizontal = OshiTheme.md, vertical = OshiTheme.sm),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(t("desktop.fv2.pub_choose"), fontSize = 14.sp, color = OshiTheme.brand, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                        if (also.isNotEmpty()) Text(t("desktop.fv2.pub_chosen", also.size), fontSize = 12.sp, color = Ink.soft, modifier = Modifier.padding(end = OshiTheme.sm))
                        GlyphIcon(Glyph.CHEVRON_RIGHT, Ink.soft, 16.dp)
                    }
                }
                if (form.v1Server) SettingsNotice(t("desktop.fv2.pub_v1_server"), error = false)
                error?.let { SettingsNotice(it, error = true) }
                if (busy) SettingsNotice(t("desktop.fv2.pub_working"), error = false)
                Text(t("desktop.fv2.pub_consent"), fontSize = 12.sp, color = Ink.soft, modifier = Modifier.padding(top = OshiTheme.sm))
            }
        },
        confirmButton = {
            PrimaryButton(if (form.config == null || form.config.mode == ChannelFeedConfig.Mode.OFF) t("desktop.fv2.pub_publish") else t("desktop.fv2.pub_save"), enabled = !busy) {
                onPublish(ChannelFeedConfig(mode, topics, geo, place, comments).normalized(), form.candidates.map { it.first }.filter { it in also })
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(t("common.cancel"), color = OshiTheme.textPrimary) } },
    )
    if (picking) FeedMessagePicker(form, also, onChange = { also = it }, onDone = { picking = false })
}

@Composable
private fun Section(title: String) {
    Text(title, style = OshiTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, color = Ink.strong, modifier = Modifier.padding(top = OshiTheme.md))
}

@Composable
private fun PubChip(label: String, selected: Boolean, enabled: Boolean, onClick: () -> Unit) {
    Text(
        label, fontSize = 13.sp,
        color = if (selected) androidx.compose.ui.graphics.Color.White else if (enabled) Ink.strong else Ink.soft,
        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
        modifier = Modifier.clip(OshiTheme.pill).background(if (selected) OshiTheme.brandFill else OshiTheme.surface)
            .focusRing(OshiTheme.pill).clickable(enabled = enabled, role = Role.Checkbox, onClick = onClick)
            .padding(horizontal = OshiTheme.md, vertical = 5.dp),
    )
}

/** §B.6 the channel-info entry: the "Feed" button with its status. */
@Composable
fun FeedPublishRow(status: String, onOpen: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(OshiTheme.radiusSm).focusRing(OshiTheme.radiusSm)
            .clickable(role = Role.Button, onClickLabel = t("desktop.fv2.pub_button_hint"), onClick = onOpen).padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(OshiTheme.sm),
    ) {
        GlyphIcon(Glyph.BROADCAST, OshiTheme.brand, 18.dp)
        Column(Modifier.weight(1f)) {
            Text(t("desktop.fv2.pub_button"), fontSize = 14.sp, color = Ink.strong)
            Text(status, fontSize = 12.sp, color = Ink.soft)
        }
        GlyphIcon(Glyph.CHEVRON_RIGHT, Ink.soft, 16.dp)
    }
}

/** §B.6 "Also post my last messages": up to 20 recent admin posts, ticked one by one. */
@Composable
private fun FeedMessagePicker(form: PublishFeedForm, chosen: Set<String>, onChange: (Set<String>) -> Unit, onDone: () -> Unit) {
    OshiAlertDialog(
        onDismissRequest = onDone,
        title = {
            Column {
                Text(t("desktop.fv2.pub_also"), style = OshiTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = OshiTheme.textPrimary)
                Text(t("desktop.fv2.pub_chosen", chosen.size), fontSize = 12.sp, color = Ink.soft)
            }
        },
        text = {
            val scroll = rememberScrollState()
            androidx.compose.foundation.layout.Box(Modifier.width(480.dp).heightIn(max = 420.dp)) {
                Column(Modifier.fillMaxWidth().verticalScroll(scroll).padding(end = 10.dp)) {
                    for ((id, preview, at) in form.candidates) {
                        Row(
                            Modifier.fillMaxWidth().clip(OshiTheme.radiusSm).clickable(role = Role.Checkbox) { onChange(if (id in chosen) chosen - id else chosen + id) },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(modifier = Modifier.padding(4.dp), checked = id in chosen, onCheckedChange = { onChange(if (it) chosen + id else chosen - id) },
                                colors = CheckboxDefaults.colors(checkedColor = OshiTheme.brandFill))
                            Text(preview.replace('\n', ' '), fontSize = 13.sp, color = Ink.strong, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                            Text(feedDate(at), fontSize = 11.sp, color = Ink.soft, modifier = Modifier.padding(start = OshiTheme.sm))
                        }
                    }
                }
                androidx.compose.foundation.layout.Box(Modifier.matchParentSize()) {
                    androidx.compose.foundation.VerticalScrollbar(
                        androidx.compose.foundation.rememberScrollbarAdapter(scroll),
                        Modifier.align(Alignment.CenterEnd).fillMaxHeight(),
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = onDone) { Text(t("common.done"), color = OshiTheme.brand, fontWeight = FontWeight.SemiBold) } },
    )
}
