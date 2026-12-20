package com.nuvio.tv.ui.screens.stream

import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Shader
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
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

private val cardShape = RoundedCornerShape(12.dp)
private val secondary = Color(0xFFD1D9E2)
private val accent = Color(0xFF94EDCF)

// The layer, animation and shader exist only for the real focus owner.
@Composable
internal fun Modifier.sourceCardSurface(id: Long, focused: Boolean): Modifier {
    val base = clip(cardShape).background(if (focused) Color(0xFF303C49) else Color(0xFF1C252F))
    if (!focused) return base
    val elapsed = remember(id) { Animatable(850f) }
    LaunchedEffect(id) {
        if ((coroutineContext[MotionDurationScale]?.scaleFactor ?: 1f) < 1f) return@LaunchedEffect
        elapsed.snapTo(0f)
        elapsed.animateTo(850f, tween(850, easing = LinearEasing))
    }
    return base.graphicsLayer().drawWithCache {
        val width = size.width
        val height = size.height
        val radius = 12.dp.toPx()
        val half = minOf(width * .16f, 92.dp.toPx())
        val gradient = LinearGradient(-half, 0f, half, 0f,
            intArrayOf(0x00FFFFFF, 0x99D9EDFF.toInt(), 0xFFFFFFFF.toInt(), 0x99D9EDFF.toInt(), 0x00FFFFFF),
            null, Shader.TileMode.CLAMP)
        val matrix = Matrix()
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            shader = gradient
        }
        val edge = 2.dp.toPx()
        onDrawWithContent {
            drawContent()
            val ms = elapsed.value
            if (ms < 850f) drawIntoCanvas { canvas ->
                val x = -half + (width + half) * (ms / 650f).coerceAtMost(1f)
                matrix.setTranslate(x, 0f)
                gradient.setLocalMatrix(matrix)
                val fade = ((850f - ms) / 200f).coerceIn(0f, 1f)
                fun ring(stroke: Float, alpha: Int) {
                    val inset = stroke / 2
                    paint.strokeWidth = stroke
                    paint.alpha = (alpha * fade).toInt()
                    canvas.nativeCanvas.drawRoundRect(inset, inset, width-inset, height-inset,
                        radius-inset, radius-inset, paint)
                }
                ring(edge * 4, 24)
                ring(edge * 2, 50)
                ring(edge, 255)
            }
        }
    }.border(2.dp, Color(0xFFC6D2DE), cardShape)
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
    val px = with(LocalDensity.current) { 40.dp.roundToPx() } * 2
    val request = remember(context, logo, px) {
        ImageRequest.Builder(context).data(logo).size(px, px)
            .memoryCacheKey("${logo}_${px}x${px}").build()
    }
    var failed by remember(request) { mutableStateOf(false) }
    if (!failed) AsyncImage(request, contentDescription = null, modifier = Modifier.size(40.dp),
        contentScale = ContentScale.Fit, onError = { failed = true })
}

@Composable
private fun DetailText(value: String, focused: Boolean) {
    // Only the text scrolls. The card measures identically before, during and after focus.
    val scroll = rememberScrollState()
    val density = LocalDensity.current
    // Android 14+ scales large sp values differently. Use the same scaled font
    // and line ratio as Text, rounding each line up before reserving two lines.
    val fontSize = 14.sp
    val lineRatio = 18f / 14f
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
    val main = buildList {
        add(label(SourceField.QUALITY, tags.quality, emptyMap()))
        if (tags.quality == "uncertain") addAll(tags.declarations)
        addAll(tags.dimensions)
        for (lang in card.values.getValue(SourceField.AUDIO)) add(label(SourceField.AUDIO, lang, emptyMap()))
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
    val provider = safeSourceText(origin) ?: stringResource(R.string.stream_filter_unknown)
    val file = remember(stream) { stream.manualFileName() }
    val info = remember(stream, provider, main, detail) {
        val shown = (main + detail + listOfNotNull(provider, file)).map { it.lowercase() } + represented
        listOfNotNull(stream.name, stream.title, stream.description).mapNotNull(::safeSourceText)
            .flatMap { it.lines() }.distinctBy { it.lowercase() }.filterNot { it.lowercase() in shown }
            .joinToString("\n")
    }
    val marquee = if (focused) Modifier.basicMarquee(iterations = 1) else Modifier
    safeSourceText(header)?.let { Text(it, color = accent, fontSize = 14.sp) }
    if (badgePlacement == StreamBadgePlacement.TOP) {
        StreamBadgeChips(badges, size, showFileSizeBadges, focused = focused)
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        if (showAddonLogo) stream.addonLogo?.takeIf { it.isNotBlank() }?.let { SourceLogo(it) }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(main.joinToString(" · "), marquee, Color.White, fontSize = 18.sp, lineHeight = 22.sp,
                fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(provider, marquee, accent, fontSize = 15.sp, lineHeight = 19.sp,
                fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (active) Text("▶ " + stringResource(R.string.sources_playing),
            Modifier.widthIn(max = 154.dp).background(accent, RoundedCornerShape(6.dp)).padding(6.dp, 2.dp),
            color = Color(0xFF1C252F), fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.Bold)
    }
    if (file != null) DetailText(file, focused)
    if (info.isNotEmpty()) DetailText(info, focused)
    if (detail.isNotEmpty()) Text(detail.joinToString(" · "), marquee, secondary,
        fontSize = 14.sp, lineHeight = 18.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    if (badgePlacement == StreamBadgePlacement.BOTTOM) {
        StreamBadgeChips(badges, size, showFileSizeBadges, focused = focused)
    }
}
