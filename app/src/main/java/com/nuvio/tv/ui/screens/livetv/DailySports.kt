package com.nuvio.tv.ui.screens.livetv

import java.io.InputStream
import java.io.FilterInputStream
import java.text.Normalizer
import java.time.*
import java.time.format.DateTimeFormatter
import java.time.format.ResolverStyle
import java.util.Locale
import java.util.zip.GZIPInputStream
import javax.xml.parsers.SAXParserFactory
import org.xml.sax.Attributes
import org.xml.sax.helpers.DefaultHandler

internal data class SportsEvent(
    val start: Long, val stop: Long, val title: String, val channels: List<String>,
    val football: Boolean, val repeat: Boolean, val postponed: Boolean,
    val category: String = "",
) {
    val sport = when {
        basketball.containsMatchIn((title + " " + category).foldText()) -> "Basquete"
        football -> "Futebol"
        else -> "Outros"
    }
    val competition = when {
        title.contains(" - ") && game.containsMatchIn(title.substringBeforeLast(" - ").foldText()) ->
            title.substringAfterLast(" - ")
        title.contains(": ") && game.containsMatchIn(title.substringAfter(": ").foldText()) ->
            title.substringBefore(": ")
        else -> ""
    }
    val match = when {
        competition.isEmpty() -> title
        title.endsWith(" - $competition") -> title.removeSuffix(" - $competition")
        else -> title.removePrefix("$competition: ")
    }
    val key = "$start/$stop/$sport/${match.foldText()}/${competition.foldText()}/$repeat/$postponed"
    private val terms = (title + " " + channels.joinToString(" ")).foldText()
    fun includes(query: String) = includes(query.trim().foldText().split(space))
    fun includes(parts: List<String>) = parts.all { it in terms }
    fun current(time: Long) = time in start until stop && !postponed
}

internal fun List<SportsEvent>.searchSports(query: String): List<SportsEvent> {
    if (query.isBlank()) return this
    val parts = query.trim().foldText().split(space)
    return filter { it.includes(parts) }
}

internal val sportsFilters = listOf("Todos", "Futebol", "Basquete", "Outros", "Neste horário")

internal fun List<SportsEvent>.sportsCounts(now: Long): IntArray {
    val counts = IntArray(sportsFilters.size)
    counts[0] = size
    for (event in this) {
        counts[sportsFilters.indexOf(event.sport)]++
        if (event.current(now)) counts[4]++
    }
    return counts
}

internal fun List<SportsEvent>.forDay(now: Long, zone: ZoneId): List<SportsEvent> {
    val date = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
    val start = date.atStartOfDay(zone).toInstant().toEpochMilli()
    val end = date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
    return filter { it.start < end && it.stop > start }
}

private val marks = Regex("\\p{M}+")
private val space = Regex("\\s+")
private fun String.foldText() = Normalizer.normalize(lowercase(Locale.ROOT), Normalizer.Form.NFD).replace(marks, "")
private val quality = Regex("""\b(full\s*hd|fhd|uhd|hd|sd|4k|hevc|h[. ]?26[45]|1080p|720p)\b""")
private val decoration = Regex("""[\s._\[\]()-]+""")
private val superscript = Regex("""\b(hd|fhd|uhd|sd|4k)\s*[¹²³]+$""")
internal fun broadcasterKey(name: String) = name.foldText().replace(superscript, "$1").replace(quality, "").replace(decoration, "")
private val basketball = Regex("""\b(basquet\w*|basketball|nba|wnba|nbb|euroleague)\b""")
private val football = Regex("""\b(futebol(?! americano)|soccer|brasileirao|premier league|liga dos campeoes|champions league|libertadores|copa do brasil|serie [ab]|la liga|laliga|bundesliga|sul-americana|uefa|fifa|paulistao|carioca|liga portuguesa|campeonato (ingles|espanhol|italiano|portugues|alemao|frances|brasileiro|saudita|argentino)|fa cup|copa do mundo)\b""")
private val sport = Regex("""\b(futsal|nba|wnba|nbb|nfl|mlb|nhl|ufc|mma|volei\w*|basquet\w*|tenis|atp|wta|formula [1e]|f1|motogp|boxe|surf|skate|atletismo|natacao|rugby|handebol|olimpiadas|ciclismo|esports|stock car|grand prix|diamond league|automobilismo|hoquei|beisebol)\b""")
private val game = Regex("""\S\s+(x|vs\.?|versus)\s+\S""")
private val rerun = Regex("""\b(reprise|reapresentacao|vt|replay|classicos|melhores momentos|gravado|compacto)\b""")
private val delayed = Regex("""\b(adiad[ao]|suspens[ao]|cancelad[ao])\b""")
private val studio = Regex("""^(resenha|mesa redonda|programa|jornal|noticias|sportscenter|esporte espetacular|bastidores|bola da vez|documentario|pre-jogo|pos-jogo)\b""")
private val nonSports = Regex("""\b(filme|movie|series|adult|infantil|novela|documentario)\b""")
private val sportsNetwork = Regex("""^(espn|sportv|premiere|bandsports|xsports|sportynet|nsports|combate|tntsports)""")
private val timeFormat = DateTimeFormatter.ofPattern("uuuuMMddHHmmss Z", Locale.ROOT).withResolverStyle(ResolverStyle.STRICT)
private fun epoch(text: String?) = text?.takeIf { it.length == 20 }?.let {
    runCatching { OffsetDateTime.parse(it, timeFormat).toInstant().toEpochMilli() }.getOrNull()
}

internal class LimitedFeed(input: InputStream, private var left: Int) : FilterInputStream(input) {
    override fun read(): Int = super.read().also { if (it >= 0) require(--left >= 0) }
    override fun read(b: ByteArray, off: Int, len: Int): Int = super.read(b, off, minOf(left+1, len)).also {
        if (it > 0) { left -= it; require(left >= 0) }
    }
}

// Sequential UTF-8 XMLTV. Reject declarations before the parser can expand an entity or read another URL.
private class GuideReader(input: InputStream) : java.io.Reader() {
    private val source = input.reader(Charsets.UTF_8)
    private var angle = false
    override fun read(buf: CharArray, off: Int, len: Int): Int {
        val n = source.read(buf, off, len)
        for (i in off until off+n) {
            require(!angle || buf[i] != '!')
            angle = buf[i] == '<'
        }
        return n
    }
    override fun close() = source.close()
}

internal fun readSports(input: InputStream, now: Long): List<SportsEvent> {
    val stations = mutableMapOf<String, String>()
    val events = linkedMapOf<String, SportsEvent>()
    val lower = now - 36 * 3600000L
    val upper = now + 40 * 3600000L
    var count = 0
    var channel: String? = null
    var name: String? = null
    var start = 0L
    var stop = 0L
    var field = ""
    val text = StringBuilder()
    var title = ""
    var category = ""
    var repeat = false
    var currentGuide = false
    val handler = object : DefaultHandler() {
        override fun resolveEntity(publicId: String?, systemId: String?) = error("External entity")
        override fun startElement(uri: String?, local: String?, q: String, a: Attributes) {
            require(++count <= 900000)
            field = ""
            text.setLength(0)
            when (q) {
                "channel" -> channel = a.getValue("id")?.takeIf { it.length in 1..160 }
                "programme" -> {
                    name = stations[a.getValue("channel")]
                    title = ""; category = ""; repeat = false
                    start = epoch(a.getValue("start")) ?: 0
                    stop = epoch(a.getValue("stop")) ?: 0
                    if (start !in lower..upper || stop - start !in 1..43200000L) name = null
                    if (name != null && now in start until stop) currentGuide = true
                }
                "display-name" -> if (channel != null) field = q
                "title", "category" -> if (name != null) field = q
                "previously-shown" -> repeat = true
            }
        }
        override fun characters(ch: CharArray, offset: Int, length: Int) {
            if (field.isNotEmpty() && text.length < 241) text.append(ch, offset, minOf(241-text.length, length))
        }
        override fun endElement(uri: String?, local: String?, q: String) {
            if (field == q && text.length in 1..240) {
                val value = text.toString().trim().replace(space, " ")
                if (value.isNotEmpty() && "://" !in value) when (q) {
                    "display-name" -> channel?.let {
                        require(stations.size < 4096)
                        if (value.length <= 80) stations.putIfAbsent(it, value)
                    }
                    "title" -> if (title.isEmpty()) title = value
                    "category" -> if (category.length < 200) category += " $value"
                }
            }
            field = ""
            if (q == "channel") channel = null
            if (q != "programme") return
            val station = name ?: return
            name = null
            if (title.isBlank() || nonSports.containsMatchIn(category.foldText())) return
            val clean = title.substringBefore(" : ").takeIf { it.contains(title.substringAfter(" : ")) } ?: title
            val t = clean.foldText()
            val hint = t + category.foldText()
            val soccer = football.containsMatchIn(hint) && !hint.contains("futebol americano")
            val fixture = game.containsMatchIn(t)
            if (!fixture && !sport.containsMatchIn(t)) return
            if (studio.containsMatchIn(t) || (!soccer && !sport.containsMatchIn(hint) &&
                    !(fixture && (sportsNetwork.containsMatchIn(broadcasterKey(station)) || "esporte" in hint)))) return
            val event = SportsEvent(start, stop, clean, listOf(station), soccer,
                repeat || rerun.containsMatchIn(t), delayed.containsMatchIn(t), category)
            val previous = events[event.key]
            require(events.size < 4096)
            events[event.key] = if (previous == null) event else
                previous.copy(channels = (previous.channels + station).distinctBy(::broadcasterKey).take(32))
        }
    }
    val xml = SAXParserFactory.newInstance().newSAXParser().xmlReader
    xml.contentHandler = handler
    xml.entityResolver = handler
    GZIPInputStream(LimitedFeed(input, 6 shl 20), 32768).use {
        xml.parse(org.xml.sax.InputSource(GuideReader(LimitedFeed(it, 40 shl 20))))
    }
    require(currentGuide) // stale mirror or invalid clock
    return events.values.sortedWith(compareBy({ it.start }, { it.title }))
}
