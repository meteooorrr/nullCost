package com.nullcost.feature.ledger

import org.junit.Assert.assertEquals
import org.junit.Test

class LedgerRouteTest {
    @Test
    fun routeKeyMatchesContract() {
        assertEquals("ledger", LEDGER_ROUTE)
    }
}
