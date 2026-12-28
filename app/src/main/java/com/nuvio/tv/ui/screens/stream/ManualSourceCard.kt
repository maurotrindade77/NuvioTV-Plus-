package com.nuvio.tv.ui.screens.stream

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.foundation.clickable
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.*
import androidx.compose.ui.semantics.Role
import com.nuvio.tv.ui.components.SourceStyle
import com.nuvio.tv.ui.util.contentTextDirection
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import com.nuvio.tv.R
import com.nuvio.tv.core.streams.StreamBadgePlacement
import com.nuvio.tv.domain.model.Stream
import com.nuvio.tv.domain.model.StreamBadge
import com.nuvio.tv.ui.components.StreamBadgeChips
import kotlinx.coroutines.delay

private val secondary = SourceStyle.secondary
private val accent = SourceStyle.accent

// Focus only changes paint. Keep the geometry and the available text width identical.
internal fun Modifier.sourceCardSurface(focused: Boolean, marked: Boolean): Modifier =
    clip(SourceStyle.card)
        .background(if (focused) SourceStyle.focused else SourceStyle.surface)
        .then(when {
            focused -> Modifier.border(2.dp, accent, SourceStyle.card)
            marked -> Modifier.border(1.dp, accent.copy(alpha = 0.6f), SourceStyle.card)
            else -> Modifier
        })

@Composable
private fun PlayingLabel() {
    Row(Modifier.background(accent, SourceStyle.chip).padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Rounded.PlayArrow, null, Modifier.size(18.dp), tint = SourceStyle.panel)
        Text(stringResource(R.string.sources_playing), color = SourceStyle.panel, fontSize = 15.sp,
            lineHeight = 19.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

// Only provider display fields are candidates. Discard sensitive lines, including signed paths.
private val privateData = Regex(
    """(?i)(?:[a-z][a-z0-9+.-]*://|%3a%2f%2f|www\.|^//|magnet:|data:|\b(?:bearer|basic)\s+|""" +
        """(?:authorization|cookie|token|password|secret|signature|key|headers?)\s*[:=]|[?&]\S+=|[a-z0-9_-]{40,})"""
)

internal fun safeSourceText(value: String?): String? = value?.lineSequence()
    ?.map(String::trim)?.filter { it.isNotEmpty() && !privateData.containsMatchIn(it) }
    ?.distinct()?.joinToString("\n")?.ifBlank { null }

internal fun Stream.manualFileName(): String? = listOf(
    behaviorHints?.filename, clientResolve?.filename, clientResolve?.stream?.raw?.filename
).firstNotNullOfOrNull { value ->
    safeSourceText(value)?.substringAfterLast('/')?.substringAfterLast('\\')?.takeIf { it.isNotBlank() }
}

internal fun Stream.manualSize(enabled: Boolean) = behaviorHints?.videoSize?.takeIf { enabled && it > 0 }

@Composable
private fun SourceLogo(logo: String) {
    val context = LocalContext.current
    val px = with(LocalDensity.current) { 44.dp.roundToPx() } * 2
    val request = remember(context, logo, px) {
        ImageRequest.Builder(context).data(logo).size(px, px)
            .memoryCacheKey("${logo}_${px}x${px}").build()
    }
    var failed by remember(request) { mutableStateOf(false) }
    if (!failed) AsyncImage(request, contentDescription = null, modifier = Modifier.size(44.dp),
        contentScale = ContentScale.Fit, onError = { failed = true })
}

@Composable
private fun DetailText(value: String, focused: Boolean) {
    // Only the text scrolls. The card measures identically before, during and after focus.
    val scroll = rememberScrollState()
    val density = LocalDensity.current
    // Android 14+ scales large sp values differently. Use the same scaled font
    // and line ratio as Text, rounding each line up before reserving two lines.
    val fontSize = 16.sp
    val lineRatio = 20f / 16f
    val linePx = with(density) { kotlin.math.ceil(fontSize.toPx() * lineRatio) }
    val height = with(density) { (2 * linePx).toDp() }
    val max = scroll.maxValue
    LaunchedEffect(value, focused, max, linePx) {
        scroll.scrollTo(0)
        if (focused && max in 1 until Int.MAX_VALUE) {
            delay(1300)
            val duration = (max * 1000f / linePx).toInt()
            scroll.animateScrollTo(max, tween(duration, easing = LinearEasing))
        }
    }
    Text(value, Modifier.heightIn(max = height).verticalScroll(scroll, enabled = false),
        color = secondary, fontSize = fontSize, lineHeight = lineRatio.em)
}

@Composable
internal fun CardBody(
    card: SourceCard, origin: String, active: Boolean, focused: Boolean, header: String?, party: Boolean,
    showAddonLogo: Boolean, showFileSizeBadges: Boolean, badgePlacement: StreamBadgePlacement
) {
    val stream = card.stream
    val tags = card.tags
    val badges = stream.badges
    val size = stream.manualSize(showFileSizeBadges)
    val represented = remember(badges) {
        badges.filter { it.imageURL.isNotBlank() || it.tagStyle == StreamBadge.STYLE_LABEL }
            .map { it.name.lowercase() }.toSet()
    }
    val quality = label(SourceField.QUALITY, tags.quality, emptyMap())
    val main = buildList {
        if (tags.quality != "unknown") add(quality)
        if (tags.quality == "uncertain") addAll(tags.declarations)
        addAll(tags.dimensions)
        for (lang in card.values.getValue(SourceField.AUDIO)) {
            if (lang != "unknown") add(label(SourceField.AUDIO, lang, emptyMap()))
        }
        if (tags.conflict) add("⚠")
        for (type in tags.types) add(label(SourceField.TYPE, type, emptyMap()))
    }
    val detail = buildList {
        if (!card.eligible) add(stringResource(if (card.access == 2) R.string.manual_checking else R.string.manual_unavailable))
        if (party) add(stringResource(R.string.party_source))
        if (tags.conflict) add(stringResource(R.string.manual_uncertain) + " " +
            (tags.structuredAudio + tags.labelledAudio).joinToString("/").uppercase())
        if (tags.declaredSubs.isNotEmpty()) add(stringResource(R.string.manual_declared)+" "+tags.declaredSubs.joinToString("/").uppercase())
        if (tags.returnedSubs.isNotEmpty()) add(stringResource(R.string.manual_returned)+" "+tags.returnedSubs.joinToString("/").uppercase())
        addAll((tags.formats + tags.codecs + tags.image + tags.depth).filterNot { it.lowercase() in represented })
    }
    val provider = remember(origin) { safeSourceText(origin) } ?: stringResource(R.string.stream_filter_unknown)
    val file = remember(stream) { stream.manualFileName() }
    val info = remember(stream, provider, main, detail) {
        val shown = (main + detail + listOfNotNull(provider, file)).map { it.lowercase() } + represented
        listOfNotNull(stream.name, stream.title, stream.description).mapNotNull(::safeSourceText)
            .flatMap { it.lines() }.distinctBy { it.lowercase() }.filterNot { it.lowercase() in shown }
            .joinToString("\n")
    }
    val marquee = if (focused) Modifier.basicMarquee(iterations = 1) else Modifier
    remember(header) { safeSourceText(header) }?.let { Text(it, color = accent, fontSize = 16.sp) }
    if (badgePlacement == StreamBadgePlacement.TOP) {
        StreamBadgeChips(badges, size, showFileSizeBadges, focused = focused)
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        if (showAddonLogo) stream.addonLogo?.takeIf { it.isNotBlank() }?.let { SourceLogo(it) }
        Text(provider, Modifier.weight(1f).then(marquee), Color.White, fontSize = 21.sp, lineHeight = 26.sp,
            fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (active) PlayingLabel()
        if (main.isNotEmpty()) Text(main.joinToString(" · "), Modifier.fillMaxWidth(.44f).then(marquee),
            color = accent, fontSize = 18.sp, lineHeight = 24.sp, fontWeight = FontWeight.SemiBold,
            textAlign = androidx.compose.ui.text.style.TextAlign.End, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
    if (file != null) DetailText(file, focused)
    if (info.isNotEmpty()) DetailText(info, focused)
    if (detail.isNotEmpty()) Text(detail.joinToString(" · "), marquee, secondary,
        fontSize = 16.sp, lineHeight = 20.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    if (badgePlacement == StreamBadgePlacement.BOTTOM) {
        StreamBadgeChips(badges, size, showFileSizeBadges, focused = focused)
    }
}

/** Used by the initial selector, the player and episodes when the full VOD browser is not active. */
@Composable
internal fun SourceResult(
    stream: Stream,
    showFileSizeBadges: Boolean,
    showAddonLogo: Boolean,
    badgePlacement: StreamBadgePlacement,
    reserveBadgeSpace: Boolean = false,
    onClick: () -> Unit,
    focusRequester: FocusRequester? = null,
    onFocusChanged: ((Boolean) -> Unit)? = null,
    onUpKey: (() -> Unit)? = null,
    outlined: Boolean = false,
    label: String? = null,
    isCurrentStream: Boolean = false
) {
    val name = remember(stream) { safeSourceText(stream.getDisplayNameOrNull()) } ?: stringResource(R.string.stream_unknown)
    val description = remember(stream) { safeSourceText(stream.getDisplayDescription()) }
    val provider = remember(stream.addonName) { safeSourceText(stream.addonName) }
    val size = stream.manualSize(showFileSizeBadges)
    var focused by remember { mutableStateOf(false) }
    val marquee = if (focused) Modifier.basicMarquee(iterations = 1) else Modifier
    @Composable fun Badges() {
        if (stream.badges.isNotEmpty() || size != null) {
            StreamBadgeChips(stream.badges, size, showFileSizeBadges, focused = focused)
        } else if (reserveBadgeSpace) Spacer(Modifier.height(22.dp))
    }
    Column(
        Modifier.fillMaxWidth()
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .onFocusChanged { focused = it.isFocused; onFocusChanged?.invoke(it.isFocused) }
            .onPreviewKeyEvent {
                if (onUpKey != null && it.type == KeyEventType.KeyDown && it.key == Key.DirectionUp) {
                    onUpKey()
                    true
                } else false
            }
            .sourceCardSurface(focused, isCurrentStream || outlined)
            .clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 96.dp).padding(horizontal = 18.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterVertically)
    ) {
        if (badgePlacement == StreamBadgePlacement.TOP) Badges()
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (showAddonLogo) stream.addonLogo?.takeIf { it.isNotBlank() }?.let { SourceLogo(it) }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(name, marquee, Color.White, fontSize = 21.sp, lineHeight = 26.sp,
                    fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = androidx.compose.ui.text.TextStyle(textDirection = name.contentTextDirection()))
                if (description != null && description != name) DetailText(description, focused)
            }
            if (isCurrentStream) PlayingLabel()
            if (provider != null && provider != name) Text(provider,
                Modifier.widthIn(max = 160.dp).then(marquee), accent, fontSize = 17.sp, lineHeight = 22.sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold)
        }
        if (label != null) Text(label, color = accent, fontSize = 16.sp, maxLines = 1)
        if (badgePlacement == StreamBadgePlacement.BOTTOM) Badges()
    }
}
