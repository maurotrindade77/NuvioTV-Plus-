import java.text.Normalizer
import java.util.Locale
internal data class LiveChannel(
    val origin: String,
    val type: String,
    val id: String,
    val title: String,
    val addon: String,
    val accessed: Long = 0,
) {
    val key get() = "$origin:${type.length}:$type:$id"

    fun safeToSave() = accessed >= 0 && validOrigin.matches(origin) &&
        listOf(type, id, title, addon).all { it.isNotBlank() && it.length <= 512 && !privateValue.containsMatchIn(it) }

    companion object {
        private val validOrigin = Regex("[a-f0-9]{64}")
        private val privateValue = Regex("""(?i)://|%3a%2f%2f|[?&][^ ]+=|(?:token|secret|password|authorization|cookie|referer|api[_-]?key)\s*[:=]|bearer\s|\b(?:\d{1,3}\.){3}\d{1,3}\b|(?:[\da-f]{0,4}:){3,}|::[\da-f]+|\p{Cc}|eyJ[\w-]+\.[\w-]+\.""")
    }
}
private val marks = Regex("\\p{M}+")
private val separators = Regex("[^\\p{L}\\p{N}+]+")
private fun String.channelWords() = Normalizer.normalize(lowercase(Locale.ROOT), Normalizer.Form.NFD)
    .replace(marks, "").replace(separators, " ").trim()

internal data class ChannelHit(val channel: LiveChannel, val image: String? = null) {
    val words = channel.title.channelWords()
    val compact = words.replace(" ", "")
}
internal fun rememberChannels(page: List<ChannelHit>, previous: List<ChannelHit>) =
    (page.asSequence() + previous.asSequence()).distinctBy { it.channel.key }.take(2000).toList()
internal fun List<ChannelHit>.matchingChannels(query: String): List<ChannelHit> {
    val words = query.channelWords()
    if (words.isEmpty()) return emptyList()
    val compact = words.replace(" ", "")
    val parts = words.split(' ')
    return filter { hit ->
        hit.compact.contains(compact) || parts.all { hit.words.contains(it) }
    }.sortedBy {
        when {
            it.compact == compact -> 0
            it.compact.startsWith(compact) -> 1
            else -> 2
        }
    }
}
private fun main() {
   val generated=(0 until 7000).map { LiveChannel("c".repeat(64),"tv",it.toString(),"Notícias HBO ${it%11} HD ${it}","Demo") }
   val visited=rememberChannels(generated.take(2000).map { ChannelHit(it) }, emptyList())
   fun assemble()=(visited+generated.drop(2000).map { ChannelHit(it) }).distinctBy { it.channel.key }
   val index=assemble()
   check(index.size==7000 && visited.size==2000)
   var sink=0
   fun measure(operation: String, test: () -> Int){
      repeat(10) { sink += test() }
      val t=LongArray(60) { val s=System.nanoTime(); sink+=test(); System.nanoTime()-s }.sorted()
      println("$operation,60,${(t[29]+t[30])/2000.0},${t[56]/1000.0},${t.last()/1000.0}")
   }
   println("operation,n,p50_us,p95_us,max_us")
   measure("index"){ assemble().size }
   listOf("h","hbo2","NOTICIAS","2 hd","xyz").forEach { q -> measure(q) { index.matchingChannels(q).size } }
   check(sink>0)
}
