package com.nuvio.tv.data.repository

import com.nuvio.tv.data.local.ToolOutcome
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import retrofit2.Response

class C22PassiveTest {
    @Test fun journalFailureCannotReplaceAResponse() = runBlocking {
        val data = Response.success("item")
        var calls = 0
        val observers: List<() -> ((ToolOutcome) -> Unit)?> = listOf(
            { throw IllegalStateException("unavailable") },
            { { _: ToolOutcome -> throw IllegalStateException("offline") } },
            { null }
        )
        for (begin in observers) {
            assertSame(data,observeResponse(begin,String::isEmpty) { calls++; data })
        }
        assertEquals(3,calls)
    }
}
