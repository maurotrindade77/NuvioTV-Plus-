package com.nuvio.tv.ui.screens.player

import org.junit.Assert.*
import org.junit.Test

class C50HlsTest {
    private val hls = VodHlsEstimate(true)
    private fun add(t: Int, rate: Int, ahead: Int = 9) =
        hls.sample(t * 1000L, 300, 400000L, rate * 1000000L, ahead * 1000L)

    @Test fun smallTransfersAndSingleMeasurementDoNotChangePlayback() {
        repeat(50) { hls.sample(it * 1_000L, 30, 5000, 2_000_000, 500) }
        assertNull(add(50,8))
        assertEquals(25_000_000L, hls.effective(8_000_000))
        assertNotNull(add(51,8))
        assertEquals(8_000_000L,hls.effective(8_000_000))
    }

    @Test fun protectsHealthyReserveButSeesSustainedWeakDelivery() {
        repeat(3) { add(it, 10, 20) }
        assertEquals(25_000_000L,hls.effective(10_000_000))
        add(4,10,18)
        assertEquals(10_000_000L,hls.effective(10_000_000))
        assertEquals(5_000_000L,hls.effective(5_000_000))
    }

    @Test fun increaseNeedsThreeHealthyMeasurements() {
        add(1,8)
        add(2,8)
        add(3,30)
        add(4,30)
        add(5,30,4)
        assertEquals(8_000_000L,hls.effective(30_000_000))
        add(6,30)
        add(7,21)
        assertEquals(8_000_000L,hls.effective(30_000_000))
        add(8,30)
        assertEquals(21_000_000L,hls.effective(30_000_000))
        add(9,4)
        assertEquals(4_000_000L,hls.effective(4_000_000))
    }

    @Test fun lowRateSegmentsCanRecoverEvenWhenDownloadsTakeUnder80ms() {
        fun fast(t: Int, bytes: Long = 250000L) =
            hls.sample(t * 1000L, 40, bytes, 50_000_000L, 16_000L)
        repeat(5) { fast(it) }
        assertEquals(25_000_000L, hls.effective(2_000_000L))
        add(6,2)
        add(7,2)
        repeat(5) { fast(8 + it, 4_000L) }
        fast(13)
        fast(14)
        assertEquals(2_000_000L, hls.effective(50_000_000L))
        fast(15)
        assertEquals(50_000_000L, hls.effective(50_000_000L))
    }

    @Test fun progressiveRemainsUntouched() {
        val original = VodHlsEstimate(false)
        repeat(50) { assertNull(original.sample(it*1000L, 500, 500000L, 3_000_000, 3000)) }
        assertEquals(12_000_000L,original.effective(12_000_000))
    }

    @Test fun resetWhenIneligibleOrMeasurementsExpire() {
        add(1,3)
        add(2,3)
        hls.reset()
        assertEquals(25_000_000L,hls.effective(3_000_000))
        add(3,3)
        add(4,3)
        add(80,4)
        assertEquals(25_000_000L,hls.effective(4_000_000))
    }

    @Test fun longAlternatingConnectionKeepsLogBounded() {
        var reports = 0
        repeat(3600) { t ->
            val rate = if (t%20 < 10) 30 else 5
            if (add(t,rate) != null) reports++
            if (t%20==19) assertEquals(5_000_000L,hls.effective(5_000_000))
            if (t%20==8) assertEquals(30_000_000L,hls.effective(30_000_000))
        }
        assertEquals(8,reports)
    }
}
