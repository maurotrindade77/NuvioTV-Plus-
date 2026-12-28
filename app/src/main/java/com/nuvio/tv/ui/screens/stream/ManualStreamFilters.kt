package com.nuvio.tv.ui.screens.stream

import com.nuvio.tv.domain.model.Stream
import com.nuvio.tv.core.streams.dedupeKey
import java.util.Locale

data class StreamFilterCount<out T>(val key: T?, val count: Int)

data class ManualStreamSelection(val language: String? = null, val height: Int? = null)

internal fun Stream.withPresentedBadges(presented: Stream): Stream =
    if (presented.badges.isEmpty()) this
    else copy(badges = (badges + presented.badges).distinctBy { it.dedupeKey() })

internal class ManualStreamFilters {
    private data class Metadata(
        val resolution: String?, val quality: String?, val height: Int, val languages: List<String>?,
        val name: String?, val title: String?, val description: String?, val filename: String?,
    ) {
        constructor(stream: Stream) : this(
            stream.clientResolve?.stream?.raw?.parsed?.resolution, stream.quality, stream.qualityValue,
            stream.clientResolve?.stream?.raw?.parsed?.languages, stream.name, stream.title, stream.description,
            stream.behaviorHints?.filename,
        )
    }

    private data class Tags(val languages: Set<String>, val height: Int)
    private data class Entry(val stream: Stream, val tags: Tags)
    private var snapshot: List<Stream>? = null
    private var entries = emptyList<Entry>()
    private var classifications = emptyMap<Metadata, Tags>()

    data class Result(
        val matching: List<Stream>, val languages: List<StreamFilterCount<String>>,
        val heights: List<StreamFilterCount<Int>>,
    )

    @Synchronized
    fun project(streams: List<Stream>, addon: String?, selected: ManualStreamSelection): Result {
        if (snapshot !== streams) {
            val next = mutableMapOf<Metadata, Tags>()
            entries = streams.map { stream ->
                val metadata = Metadata(stream)
                Entry(stream, next.getOrPut(metadata) { classifications[metadata] ?: classify(metadata) })
            }
            classifications = next
            snapshot = streams
        }
        val matching = mutableListOf<Stream>()
        val languages = mutableMapOf<String, Int>()
        val heights = mutableMapOf<Int, Int>()
        var languageTotal = 0
        var heightTotal = 0
        for ((stream, tags) in entries) {
            if (!stream.matchesOrigin(addon)) continue
            val languageMatches = selected.language == null || selected.language in tags.languages
            val heightMatches = selected.height == null || selected.height == tags.height
            if (languageMatches) {
                heightTotal++
                heights[tags.height] = heights.getOrDefault(tags.height, 0) + 1
            }
            if (heightMatches) {
                languageTotal++
                for (language in tags.languages) languages[language] = languages.getOrDefault(language, 0) + 1
            }
            if (languageMatches && heightMatches) matching += stream
        }
        selected.language?.let { languages.putIfAbsent(it, 0) }
        selected.height?.let { heights.putIfAbsent(it, 0) }
        return Result(
            matching,
            listOf(StreamFilterCount(null, languageTotal)) + languages.entries.sortedWith(
                compareBy<Map.Entry<String, Int>> { if (it.key == UNKNOWN_LANGUAGE) 2 else if (it.key.startsWith("@")) 1 else 0 }
                    .thenBy { it.key }
            ).map { StreamFilterCount(it.key, it.value) },
            listOf(StreamFilterCount(null, heightTotal)) + heights.entries.sortedByDescending { it.key }
                .map { StreamFilterCount(it.key, it.value) },
        )
    }

    private fun classify(metadata: Metadata): Tags {
        val text = listOfNotNull(metadata.name, metadata.title, metadata.description, metadata.filename)
            .map { NEGATED_LABEL.replace(URL.replace(it, " ").take(2048).lowercase(Locale.ROOT), " ") }
        val known = metadata.languages.orEmpty().mapNotNull(::languageKey).toSet()
        val labels = buildSet {
            for (raw in text) {
                LABELS.forEach { (key, pattern) -> if (pattern.containsMatchIn(raw)) add(key) }
                if (known.isEmpty()) {
                    val audioText = SUBTITLE_LANGUAGE.replace(raw, " ")
                    for (match in LANGUAGE_WITH_MARKER.findAll(audioText)) languageKey(match.groupValues[1])?.let(::add)
                    for (match in LANGUAGE_TAG.findAll(audioText)) languageKey(match.groupValues[1])?.let(::add)
                    for (match in EXPLICIT_LANGUAGE_LINE.findAll(audioText)) languageKey(match.groupValues[1])?.let(::add)
                    for (match in EXPLICIT_LOCALE.findAll(audioText)) languageKey(match.value)?.let(::add)
                }
            }
        }
        val structured = resolutions(sequenceOf(metadata.resolution.orEmpty(), metadata.quality.orEmpty()), allowNumber = true)
        val height = when {
            structured.size > 1 -> UNKNOWN_HEIGHT
            structured.isNotEmpty() -> structured.single()
            metadata.height in STANDARD_HEIGHTS -> metadata.height
            else -> resolutions(text.asSequence()).singleOrNull() ?: UNKNOWN_HEIGHT
        }
        return Tags((known + labels).ifEmpty { setOf(UNKNOWN_LANGUAGE) }, height)
    }

    private fun resolutions(text: Sequence<String>, allowNumber: Boolean = false): Set<Int> = text.flatMap { value ->
        val numeric = value.trim().toIntOrNull()?.takeIf { allowNumber && it in 120..8640 }
        if (numeric != null) sequenceOf(numeric) else RESOLUTION.findAll(value).mapNotNull { match ->
            when (match.value.lowercase(Locale.ROOT)) {
                "4k" -> 2160
                "8k" -> 4320
                else -> match.value.lowercase(Locale.ROOT).substringAfter('x').removeSuffix("p").toIntOrNull()
                    ?.takeIf { it in 120..8640 }
            }
        }
    }.toSet()

    private fun languageKey(value: String): String? {
        val normalized = value.trim().lowercase(Locale.ROOT).replace('_', '-').replace('.', '-')
        LANGUAGE_ALIASES[normalized]?.let { return it }
        val base = normalized.substringBefore('-')
        return base.takeIf { LANGUAGE_CODE.matches(normalized) && base in ISO_CODES }
    }

    companion object {
        const val UNKNOWN_LANGUAGE = "@unknown"
        const val UNKNOWN_HEIGHT = 0
        private val STANDARD_HEIGHTS = setOf(240, 360, 480, 540, 576, 720, 900, 1080, 1440, 2160, 4320)
        private val RESOLUTION = Regex("(?<![a-z0-9])(?:[0-9]{3,4}x[0-9]{3,4}|[0-9]{3,4}p|4k|8k)(?![a-z0-9])", RegexOption.IGNORE_CASE)
        private val URL = Regex("(?:https?|magnet|rtsp)[:][^\\s]+", RegexOption.IGNORE_CASE)
        private val LANGUAGE_CODE = Regex("[a-z]{2}(?:-[a-z]{2}|-[0-9]{3})?")
        private val ISO_CODES = Locale.getISOLanguages().toSet()
        private val LANGUAGE_ALIASES = mapOf(
            "por" to "pt", "pob" to "pt", "português" to "pt", "portugues" to "pt", "portuguese" to "pt",
            "eng" to "en", "english" to "en", "inglês" to "en", "ingles" to "en",
            "spa" to "es", "spanish" to "es", "espanhol" to "es", "español" to "es",
            "fra" to "fr", "fre" to "fr", "french" to "fr", "francês" to "fr",
            "jpn" to "ja", "japanese" to "ja", "japonês" to "ja", "kor" to "ko", "korean" to "ko",
            "ger" to "de", "deu" to "de", "german" to "de", "ita" to "it", "italian" to "it",
        )
        private const val FALLBACK_LANGUAGE = "portugu[eê]s|portuguese|ingl[eê]s|english|espanhol|spanish|español|francês|french|japonês|japanese|pt[-_.]br|pt[-_.]pt|en[-_.]us|en[-_.]gb"
        private val LANGUAGE_WITH_MARKER = Regex("(?:(?<![\\p{L}\\p{N}_])[aá]udio\\b\\s*[:=]?\\s*|\\bdublad[oa]\\s+(?:em\\s+)?|\\baudio track\\s*[:=]?\\s*)($FALLBACK_LANGUAGE)(?![\\p{L}])")
        private val LANGUAGE_TAG = Regex("[\\[(]\\s*($FALLBACK_LANGUAGE)\\s*[\\])]")
        private val EXPLICIT_LANGUAGE_LINE = Regex("(?:^|[\\n|·])\\s*($FALLBACK_LANGUAGE)\\s*(?=$|[\\n|·])")
        private val EXPLICIT_LOCALE = Regex("(?<![a-z0-9])(?:pt[-_]br|pt[-_]pt|en[-_]us|en[-_]gb)(?![a-z0-9])")
        private val NEGATED_LABEL = Regex("\\b(?:n[aã]o|not|sem)\\s+(?:dublad[oa]|dubbed|legendad[oa]|subbed)\\b")
        private val SUBTITLE_LANGUAGE = Regex(
            "\\b(?:legendas?|legendad[oa]|subtitles?|subbed)\\b\\s*(?:[:=]\\s*|em\\s+|in\\s+)?(?:[\\[(]\\s*)?(?:$FALLBACK_LANGUAGE)(?![\\p{L}])"
        )
        private val LABELS = mapOf(
            "@dubbed" to Regex("(?<![\\p{L}\\p{N}])(?:dublad[oa]|dubbed)(?![\\p{L}\\p{N}])"),
            "@subbed" to Regex("(?<![\\p{L}\\p{N}])(?:legendad[oa]|subbed)(?![\\p{L}\\p{N}])"),
            "@dual" to Regex("(?<![\\p{L}\\p{N}])(?:dual|multi)[ ._-]+[aá]udio(?![\\p{L}\\p{N}])|(?:^|[.\\[])dual(?:$|[.\\]])"),
            "@original" to Regex("(?:^|[\\[(])original(?:$|[\\])])|\\b[aá]udio[ ._-]+original\\b"),
        )
    }
}
