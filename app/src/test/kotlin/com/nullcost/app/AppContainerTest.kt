package com.nullcost.app

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class AppContainerTest {
    @Test
    fun appContainerWiresCoreContracts() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val container = AppContainer(context)
        assertEquals("nullcost.db", container.databaseName)
        assertEquals(5, container.storageSubdirectories.size)
    }
}
