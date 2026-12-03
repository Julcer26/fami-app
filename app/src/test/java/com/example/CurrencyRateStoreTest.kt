package com.example

import com.example.currency.CurrencyRateStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class CurrencyRateStoreTest {

    @Test
    fun usdAndUsdtAlwaysResolveToOneForOfflineAndCrossRateConsistency() {
        assertEquals(1.0, CurrencyRateStore.getRate("USD")!!, 0.0001)
        assertEquals(1.0, CurrencyRateStore.getRate("USDT")!!, 0.0001)
        assertNull(CurrencyRateStore.getRate("NONE"))
    }

    @Test
    fun putRateAndJsonSnapshotRoundTripPersistsOfflineRates() {
        val ts = 1_764_780_000_000L
        CurrencyRateStore.putRate("COP", 4350.25, timestampMs = ts)
        CurrencyRateStore.putRate("Bs.", 52.80, timestampMs = ts + 1000L)

        val exported = CurrencyRateStore.exportToJson()
        CurrencyRateStore.hydrateFromJson(exported, ts + 2000L)

        assertEquals(4350.25, CurrencyRateStore.getRate("COP")!!, 0.001)
        assertEquals(52.80, CurrencyRateStore.getRate("VES")!!, 0.001)
    }
}
