package com.nullcost.feature.stats

import org.junit.Assert.assertEquals
import org.junit.Test

class StatsRouteTest {
    @Test
    fun routeKeyMatchesContract() {
        assertEquals("stats", STATS_ROUTE)
    }
}
