import java.time.*
import com.nuvio.tv.data.local.*
import com.nuvio.tv.domain.model.*
import com.nuvio.tv.ui.screens.livetv.*
import com.nuvio.tv.ui.screens.library.*
import androidx.datastore.preferences.core.mutablePreferencesOf

private fun provider(name: String, host: String): TvCatalog {
    val catalog = CatalogDescriptor(ContentType.TV, id="tv", name="TV", extraSupported=listOf("search"))
    val addon = Addon(host,name,version="1",description=null,logo=null,baseUrl="https://$host.invalid",
        catalogs=listOf(catalog),types=listOf(ContentType.TV),resources=listOf(AddonResource("stream",listOf("tv"),null)))
    return TvCatalog(liveOrigin(addon.baseUrl),addon,catalog)
}
private fun TvCatalog.page(vararg names: String) = CatalogRow(addon.id,addon.name,addon.baseUrl,descriptor.id,descriptor.name,ContentType.TV,
    items=names.mapIndexed { pos, name -> MetaPreview("c$pos",ContentType.TV,name=name,poster=null,posterShape=PosterShape.POSTER,
        background=null,logo=null,description=null,releaseInfo=null,imdbRating=null,genres=emptyList()) })
private fun TvGuide.stations(station:String) = SportsEvent(0,100,"Partida",listOf(station),true,false,false).links(sportsChannels())
private fun entry(type:String,id:String,name:String,base:String?) = LibraryEntry(id,type,name,null,background=null,logo=null,description=null,
        releaseInfo=null,imdbRating=null,genres=emptyList(),addonBaseUrl=base)
fun main() {
    val best = provider("BestCine","a")
    val fenix = provider("Fênix","b")
    val available = listOf(best,fenix).associate { it.origin to it.addon }
    val page = best.page("ESPN 4","ge tv","Ge TV","MTV Biggest Pop","Pluto TV Paisagens","Pluto TV Viagens","Angel TV Portuguese","Garage TV Ao Vivo","TV Evangelizar","ESPN","ESPN 2")
    val results = fenix.page("ESPN 4 HD","GE TV")
    val guide = TvGuide(1, origins=available, catalog=best, row=page, loading=false, search=ChannelSearch("GE TV",fenix))
    val pending = ChannelSearch("GE TV",fenix,loading=true)
    val active = guide.copy(searchable=listOf(fenix),search=pending)
    val updated = active.completeSearch(pending, results, fenix.channelHits(results))
    val original = updated.stations("GE TV").groupingBy { it.addon }.eachCount()
    check(original == mapOf("BestCine" to 2,"Fênix" to 1))
    println("GE TV / Busca local antes da consulta: " + guide.channelIndex().matchingChannels("GE TV").map { it.channel.title })
    println("GE TV / agenda após consulta explícita simulada: " + original)
    println("ESPN 4 / apenas o catálogo atual: " + guide.stations("ESPN 4").map { it.addon })
    println("ESPN 4 / com retorno de busca exato: " + updated.stations("ESPN 4").map { it.addon })
    println("ESPN / sem número: " + updated.stations("ESPN").map { it.title })
    val scope=LiveSession().scope(1)
    val six = listOf("ESPN","SporTV","TNT","Space","History","History 2").map { entry("tv",it,it,best.addon.baseUrl) }
    val items = six + entry("movie","Film","Film",null) + entry("tv","Show","Show",null)
    val state = LibraryUiState(allItems=items,visibleItems=items)
    val initial = ChannelShelf(scope, favorites=guide.stations("ESPN 4"), origins=available, writable=true)
    val data = mutablePreferencesOf()
    check(LiveLocal.edit(data,scope,1) { it.copy(favorites=initial.favorites) })
    for (e in six) {
        val item = checkNotNull(e.asChannel(initial))
        check(e.acceptsTarget(initial,item))
        check(updateReview(data,scope,e.reviewKey(),null,item,2))
    }
    val saved = LiveLocal.read(data,scope,3).lists
    val restored = initial.copy(favorites=saved.favorites,
        corrections=data[scope.corrections].orEmpty().associate { it.substringBefore(':') to it.substringAfter(':') })
    println("Biblioteca (com série legítima para controle) antes: " + channelProjection(state,initial).sections.map { it.kind to it.entries.size })
    println("Biblioteca após confirmação e releitura: " + channelProjection(state,restored).sections.map { it.kind to it.entries.size })
    val now = Instant.parse("2026-12-29T20:41:57Z").toEpochMilli()
    val zone = ZoneId.of("America/Sao_Paulo")
    for (f in listOf("claro.gz","diagnostico49/claro-agora.gz")) {
        val events = java.io.File(System.getenv("E"),f).inputStream().use { readSports(it,now) }.forDay(now,zone)
        check(events.map { it.key }.distinct().size == events.size)
        println("$f: ${events.size} eventos, ${events.count { it.current(now) }} no horário, ${events.groupingBy { it.sport }.eachCount()}")
        for (e in events.filter { it.current(now) && (it.includes("tottenham") || it.includes("palmeiras") || it.includes("dubai")) }) {
            println("  ${e.match} | ${e.competition} | ${e.sport} | ${e.channels} | reprise=${e.repeat}")
        }
    }
}
