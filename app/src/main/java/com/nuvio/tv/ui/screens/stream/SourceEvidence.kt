package com.nuvio.tv.ui.screens.stream

import com.nuvio.tv.domain.model.Stream
import java.util.Locale

/** Only declarations already received. Player observations belong to the active header. */
internal data class SourceEvidence(
    val structuredAudio: Set<String>,
    val labelledAudio: Set<String>,
    val audio: Set<String>,
    val conflict: Boolean,
    val declaredSubs: Set<String>,
    val returnedSubs: Set<String>,
    val types: Set<String>,
    val quality: String,
    val dimensions: Set<String>,
    val declarations: Set<String>,
    val pixels: Int,
    val image: Set<String>,
    val codecs: Set<String>,
    val formats: Set<String>,
    val depth: Set<String>
) {
    val subs = declaredSubs + returnedSubs
    val priority = when {
        "pt-BR" in audio -> 0
        "pt-BR" in subs -> 1
        else -> 2
    }
}

internal object SourceClassifier {
    private val aliases = mapOf(
        "ptbr" to "pt-BR", "pob" to "pt-BR", "ptpt" to "pt-PT", "por" to "pt",
        "português" to "pt", "portugues" to "pt", "portuguese" to "pt",
        "eng" to "en", "english" to "en", "inglês" to "en", "ingles" to "en",
        "jpn" to "ja", "japonês" to "ja", "japanese" to "ja",
        "spa" to "es", "español" to "es", "espanhol" to "es", "spanish" to "es",
        "fra" to "fr", "fre" to "fr", "francês" to "fr", "french" to "fr",
        "ita" to "it", "deu" to "de", "ger" to "de", "kor" to "ko", "rus" to "ru",
        "zho" to "zh", "chi" to "zh", "hin" to "hi", "ara" to "ar"
    )
    private val iso = Locale.getISOLanguages().toSet() - setOf("br", "em", "in", "no", "as", "de", "do")
    private val token = Regex("""(?<![\p{L}\d])(?:[a-z]{2}[-_.](?:[a-z]{2}|\d{3})|[\p{L}]+)(?![\p{L}\d])""")
    private val brazil = Regex("""portugu[eê]s\s*(?:do\s+brasil|brasileiro|\(brasil\))""")
    private val portugal = Regex("""portugu[eê]s\s*(?:de\s+portugal|europeu|\(portugal\))""")
    private val block = Regex("""\b(legendas?|legendad[oa]|subs?|subtitles?|subbed|[aá]udio(?: track)?|dublad[oa]|dubbed|idiomas?|languages?|original)\b""")
    private val negative = Regex("""\b(?:sem|n[aã]o|not|without|no)\b[^·|;\n]*""")
    private val link = Regex("""(?:[a-z][a-z0-9+.-]*:/{0,2}\S*//\S+|(?:https?|magnet|rtsp):\S+|www\.\S+)""",RegexOption.IGNORE_CASE)
    private val delimiter = Regex("""[•·|;\n]""")
    private val dimension = Regex("""(?<!\d)(\d{3,4})\s*[x×]\s*(\d{3,4})([pi]?)(?:\d{2,3}(?:\.\d+)?(?:fps)?)?(?![a-z0-9])""")
    private val resolution = Regex("""(?<![a-z0-9])(?:[48]k|qhd|fhd|full[ .-]*hd|(\d{3,4})([pi])(?:\d{2,3}(?:\.\d+)?(?:fps)?)?)(?![a-z0-9])""")
    private val standards = setOf(240,360,480,540,576,720,900,1080,1440,2160,4320)
    private val depth = Regex("""\b(8|10|12)[ .-]*bits?\b""")
    private fun patterns(vararg pairs: Pair<String,String>) = pairs.associate { (key, regex) ->
        key to Regex("(?<![a-z0-9])(?:$regex)(?![a-z0-9])")
    }
    private val video = patterns("H.264" to "h[. ]?264|x264|avc", "H.265" to "h[. ]?265|x265|hevc",
        "AV1" to "av1","VP9" to "vp9")
    private val color = patterns("HDR10+" to "hdr10\\+", "HDR10" to "hdr10(?!\\+)", "HDR" to "hdr",
        "Dolby Vision" to "dolby[ .-]?vision|dovi|dv","HLG" to "hlg", "SDR" to "sdr")
    private val format = patterns("WEB-DL" to "web[ .-]?dl", "WEBRip" to "web[ .-]?rip",
        "Blu-ray" to "blu[ .-]?ray", "REMUX" to "remux", "HDTV" to "hdtv", "DVD" to "dvd(?:rip)?",
        "MKV" to "mkv","MP4" to "mp4", "TS" to "telesync")
    private val kinds = patterns("dub" to "dublad[oa]|dubbed", "dual" to "dual", "multi" to "multi(?:audio)?",
        "original" to "original", "sub" to "legendad[oa]|subbed")

    fun language(code: String): String? {
        val normalized = code.trim().lowercase(Locale.ROOT).replace('_','-').replace('.','-')
        aliases[normalized]?.let { return it }
        val base = normalized.substringBefore('-')
        if (base !in iso && base != "de" && base != "no") return null
        if ('-' !in normalized) return base
        val country = normalized.substringAfter('-')
        if (country.length !in 2..3) return null
        return "$base-${country.uppercase(Locale.ROOT)}"
    }

    private fun languages(text: String): Set<String> =
        token.findAll(text).mapNotNull { match ->
            if (match.value in setOf("em","in","de","do","no","as","is","br","se","os","ou","da","it") &&
                text.trim() != match.value && !text.contains('/')) null else language(match.value)
        }.toSet()

    private fun clean(value: String) = negative.replace(link.replace(value.take(2048)," ").lowercase(Locale.ROOT)," ")
    private fun Map<String,Regex>.hits(text: String) = filterValues { it.containsMatchIn(text) }.keys

    fun read(stream: Stream): SourceEvidence {
        val parsed = stream.clientResolve?.stream?.raw?.parsed
        val structured = parsed?.languages.orEmpty().flatMap { languages(clean(it)) }.toSet()
        val labelled = linkedSetOf<String>()
        val subtitles = linkedSetOf<String>()
        val types = linkedSetOf<String>()
        // A bare locale is credible in a language line, never in the release title or path.
        for (text in listOfNotNull(stream.description,stream.name,stream.title).distinct()) {
            for (raw in delimiter.split(clean(text))) {
                val line = brazil.replace(portugal.replace(raw,"pt-PT".lowercase()),"pt-br").trim()
                val markers = block.findAll(line).toList()
                val prefix = line.take(markers.firstOrNull()?.range?.first ?: line.length).trim(' ','[',']','(',')')
                if (text == stream.description && prefix.isNotEmpty() &&
                    token.findAll(prefix).all { language(it.value) != null } && !prefix.any(Char::isDigit)) {
                    labelled += languages(prefix)
                }
                if (markers.isNotEmpty() || text == stream.description) types += kinds.hits(line)
                markers.forEachIndexed { index, marker ->
                    val segment = line.substring(marker.range.last+1,markers.getOrNull(index+1)?.range?.first ?: line.length)
                    val destination = if (marker.value.startsWith("leg") || marker.value.startsWith("sub")) subtitles else labelled
                    destination += languages(segment)
                }
            }
        }
        val all = structured + labelled
        val regions = all.filter { it.startsWith("pt-") }
        val conflict = regions.size > 1 && structured.count { it.startsWith("pt-") } == 1 &&
            labelled.count { it.startsWith("pt-") } == 1 && types.none { it == "dual" || it == "multi" }
        val audio = all.filterNot { (it == "pt" && regions.isNotEmpty()) || (conflict && it.startsWith("pt-")) }.toSet()
        val technical = listOfNotNull(stream.name,stream.title,stream.description,stream.quality,stream.behaviorHints?.filename,
            parsed?.resolution,parsed?.quality,parsed?.codec,parsed?.hdr?.joinToString(" "),parsed?.bitDepth).joinToString("\n") { clean(it) }
        val dimensions = linkedSetOf<String>()
        val heights = linkedSetOf<Int>()
        val scans = linkedSetOf<String>()
        val terms = linkedSetOf<String>()
        val remaining = dimension.replace(technical) {
            val (_,width,height,scan) = it.groupValues
            dimensions += "$width × $height$scan"
            heights += height.toInt()
            if (scan.isNotEmpty()) scans += "$height$scan"
            " "
        }
        resolution.findAll(remaining).forEach {
            val tag = when (it.value) {
                "4k" -> "2160p"
                "8k" -> "4320p"
                "qhd" -> "1440p"
                else -> if (it.value.endsWith("hd")) "1080p" else it.groupValues[1]+it.groupValues[2]
            }
            if (tag.dropLast(1).toInt() in 120..8640) terms += tag
        }
        listOfNotNull(parsed?.resolution?.toIntOrNull(),stream.quality?.toIntOrNull()).filter { it in standards }
            .forEach { heights += it }
        if (terms.isEmpty() && heights.isEmpty() && stream.qualityValue in standards && stream.quality.isNullOrBlank() &&
            !Regex("""\b(?:uhd|hd|sd|2k)\b""").containsMatchIn(technical)) heights += stream.qualityValue
        terms += scans
        val explicit = terms.singleOrNull()
        val pixels = explicit?.dropLast(1)?.toInt() ?: heights.singleOrNull() ?: 0
        val ambiguous = terms.size > 1 || heights.size > 1 ||
            (explicit != null && heights.any { it in standards && it != pixels })
        val quality = when {
            ambiguous -> "uncertain"
            explicit != null -> explicit
            pixels in standards -> pixels.toString()
            dimensions.isNotEmpty() -> "other"
            else -> "unknown"
        }
        return SourceEvidence(structured,labelled,audio,conflict,subtitles,
            stream.subtitles.mapNotNull { language(it.lang) }.toSet(),types,quality,dimensions,terms,
            if (ambiguous) 0 else pixels,color.hits(technical),video.hits(technical),format.hits(technical),
            depth.findAll(technical).map { it.groupValues[1]+" bit" }.toSet())
    }
}
