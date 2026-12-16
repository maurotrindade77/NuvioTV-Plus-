package com.nuvio.tv.ui.screens.player

import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.*
import org.junit.Test

class C21ProgressiveRangeTest {
    private fun newResource() = ProgressiveRangeCheck("https://media.invalid/file.mp4".toHttpUrl())

    @Test fun intervalsDoNotSilentlyRestartOrChangeRepresentation() {
        val check = newResource()
        assertTrue(check.accepts(null,200,null,10000,"\"A\""))
        for (bad in listOf(null, "bytes 0-399/10000", "bytes 8000-7999/10000",
            "bytes 8000-8399/8399","bytes 8000-8400/10000","bytes 8000-8399/10001",
            "bytes 8000-8399/9223372036854775809","bytes 8000-9223372036854775807/*")) {
            assertFalse(check.accepts("bytes=8000-8399",206,bad,-1,"\"A\""))
        }
        val good = "bytes 8000-8399/10000"
        assertFalse(check.accepts("bytes=8000-8399",206,good,399,null))
        assertFalse(check.accepts("bytes=8000-8399",206,good,400,"\"B\""))
        assertFalse(check.accepts("bytes=8000-",200,null,10000,"\"B\""))
        assertTrue(check.accepts("bytes=8000-",200,null,10000,null))
        assertTrue(check.accepts("bytes=8000-8399",206,good,400,"\"A\""))
        assertTrue(newResource().accepts("bytes=8000-8399",206,good,400,"\"B\""))
    }

    @Test fun unknownSizesAndWeakValidatorsDoNotInventObjectChanges() {
        val check = newResource()
        assertTrue(check.accepts("bytes=0-",206,"bytes 0-499/*",-1,"W/\"A\""))
        assertTrue(check.accepts("bytes=500-",206,"bytes 500-999/1000",500,"W/\"B\""))
        assertTrue(check.accepts("bytes=995-2000",206,"bytes 995-999/1000",5,null))
    }
}
