import com.nuvio.tv.data.local.*
import com.nuvio.tv.ui.screens.livetv.*
import androidx.datastore.preferences.core.mutablePreferencesOf

// Executar como módulo de teste com acesso às funções internal da C49.
fun main() {
    val original = LiveSession("teste",mapOf(1 to "perfilA",2 to "perfilB"))
    val a = original.scope(1)
    val b = original.scope(2)
    val prefs = mutablePreferencesOf()
    val sources = listOf("best", "fenix").map { liveOrigin("https://$it.invalid") }
    val titles = listOf("ESPN", "SporTV", "TNT", "Space", "History", "History 2")
    val entries = titles.mapIndexed { id, name ->
        LiveChannel(sources[0],"tv",id.toString(),name,"BestCine")
    }
    val key = titles.map(::liveOrigin)
    val other = entries.first().copy(origin=sources[1],addon="Fênix")
    check(updateReview(prefs,a,key[0],null,other,1))
    repeat(20) { cycle ->
        entries.forEachIndexed { i, channel ->
            check(updateReview(prefs,b,key[i],null,channel,2))
            check(!updateReview(prefs,b,key[i],null,channel,3))
            check(!updateReview(prefs,b,key[i],liveOrigin(other.key),null,4))
        }
        val next = original.copy(generation=cycle+1L)
        check(LiveLocal.read(prefs,next.scope(1),5).lists.favorites == listOf(other))
        check(LiveLocal.read(prefs,next.scope(2),5).lists.favorites.toSet() == entries.toSet())
        check(prefs[a.corrections]?.size==1 && prefs[b.corrections]?.size==6)
        entries.forEachIndexed { i, channel ->
            check(updateReview(prefs,b,key[i],liveOrigin(channel.key),null,6))
        }
        check(prefs[b.corrections].orEmpty().isEmpty())
        check(LiveLocal.read(prefs,b,7).lists.favorites.size==6)
        check(LiveLocal.edit(prefs,b,8) { it.copy(favorites=emptyList()) })
    }
    println("20 ciclos, dois perfis e seis canais. Vínculos repetidos e desfazimentos inconsistentes rejeitados. Favoritos dos perfis preservados.")
    var saved = emptyList<ChannelHit>()
    repeat(60) { page ->
        val batch = List(100) { pos ->
            val provider = page%2
            val id = (page/2*100+pos).toString()
            ChannelHit(LiveChannel(sources[provider],"tv",id,"Canal "+id,if (provider == 0) "BestCine" else "Fênix"))
        }
        saved = rememberChannels(batch+batch,saved)
        check(saved.size==minOf(2000,100*(page+1)))
        check(saved.take(100)==batch)
    }
    check(saved.map { it.channel.key }.toSet().size==2000)
    check(saved.groupBy { it.channel.origin }.values.all { it.size==1000 })
    println("60 páginas com 6.000 canais distintos e 6.000 repetições. Índice limitado a 2.000 canais distintos, 1.000 por origem no cenário alternado.")
}
