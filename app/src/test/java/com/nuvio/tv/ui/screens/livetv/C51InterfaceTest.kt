package com.nuvio.tv.ui.screens.livetv

import com.nuvio.tv.data.local.LiveChannel
import com.nuvio.tv.ui.components.BadgeRequests
import org.junit.Assert.*
import org.junit.Test

class C51InterfaceTest {
    private fun hit(name: String, id: String = name) = ChannelHit(LiveChannel("a","tv",id,name,"Fixture"))

    @Test fun wholeTokensRankingAndProviderDuplicatesSurviveSearch() {
        val rows = listOf(hit("Viva GE TV HD"),hit("GE TV 2"),hit("GE.TV"),hit("GETV","b"),
            hit("GE TV", "c"),hit("RANGE TV"),hit("GE TVpro"),hit("XX GETV XX"),hit("AGE TV GE TV"))
        assertEquals(listOf("GE.TV","b","c","GE TV 2","Viva GE TV HD","XX GETV XX","AGE TV GE TV"),
            rows.matchingChannels("  GÊ tv ").map { it.channel.id })
    }

    @Test fun searchKeepsCompactAndOutOfOrderMatches() {
        val rows = listOf(hit("ESPN 14"),hit("4 ESPN"),hit("ESPN 4 HD"),hit("ESPN 4"))
        assertEquals(listOf("ESPN 4", "ESPN 4 HD", "4 ESPN"),
            rows.matchingChannels("espn-4").map { it.channel.title })
        assertTrue(rows.matchingChannels("..").isEmpty())
        assertTrue(emptyList<ChannelHit>().matchingChannels("ESPN").isEmpty())
    }

    @Test fun fullSearchMatchesPreviousTokenRulesAndStableOrder() {
        val words = listOf("São", "TV", "ÁGÊ", "FOX", "GE TV", "GE", "ESPN", "GETV", "2", "+", "HD", "4K")
        val channels = List(2000) { i -> hit(words[i%words.size] + " / " + words[(i/words.size)%words.size], i.toString()) }
        for (q in listOf("ge tv", "tv ge", "4k", "tv", "espn 2", "ge tv hd", "ge 2", "fox", "sao", "ge tv +", "hd tv", "a", "ge", "+", "tv hd")) {
            val parts = q.split(' ')
            val compact = q.replace(" ", "")
            val expected = channels.filter { h ->
                val tokens = h.words.split(' ')
                if (parts.size > 1 && parts.all { it.length <= 2 })
                    compact in tokens || tokens.windowed(parts.size).any { it == parts }
                else h.compact.contains(compact) || parts.all {
                    if (it.length <= 2 && parts.size > 1) it in tokens else h.words.contains(it)
                }
            }.sortedBy { when { it.compact == compact -> 0; it.compact.startsWith(compact) -> 1; else -> 2 } }
            assertEquals(q, expected, channels.matchingChannels(q))
        }
    }

    @Test fun eventsKeepStatusAndCombinedSearchWhenClockChanges() {
        val match = SportsEvent(30,60,"A x B",listOf("SporTV"),true,false,false)
        val events = listOf(match, match.copy(title = "BRASIL NBA", football = false, postponed = true),
            match.copy(title = "Vôlei Brasil", football = false, stop = 70))
        assertSame(events, events.searchSports("  "))
        assertEquals(events.drop(1), events.searchSports("brasil  SPORTV"))
        assertEquals(listOf(events.last()), events.searchSports("volei"))
        assertArrayEquals(intArrayOf(3,1,1,1,2), events.sportsCounts(30))
        assertArrayEquals(intArrayOf(3,1,1,1,1), events.sportsCounts(60))
        assertArrayEquals(intArrayOf(3,1,1,1,0), events.sportsCounts(70))
    }

    @Test fun badgeRequestsAreBoundedAndFavorRecentlySeenBadges() {
        val cache = BadgeRequests<Int>()
        repeat(64) { cache.getOrPut(it.toString()) { it } }
        assertEquals(0, cache.getOrPut("0") { -1 })
        cache.getOrPut("64") { 64 }
        assertEquals(0, cache.getOrPut("0") { -1 })
        assertEquals(-1, cache.getOrPut("1") { -1 })
    }
}
