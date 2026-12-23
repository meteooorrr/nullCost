package com.nullcost.feature.assets

import org.junit.Assert.assertEquals
import org.junit.Test

class AssetsRouteTest {
    @Test
    fun routeKeyMatchesContract() {
        assertEquals("assets", ASSETS_ROUTE)
    }
}
