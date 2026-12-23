package com.nullcost.feature.settings

import org.junit.Assert.assertEquals
import org.junit.Test

class SettingsRouteTest {
    @Test
    fun routeKeyMatchesContract() {
        assertEquals("settings", SETTINGS_ROUTE)
    }
}
