package com.hypewake.app

import com.hypewake.app.ui.AppDestination
import org.junit.Assert.assertEquals
import org.junit.Test

class AppDestinationTest {
    @Test
    fun bottomNavigationContainsAllFiveProductAreasInOrder() {
        assertEquals(
            listOf("Home", "Alarms", "HYPE Zone", "Progress", "Profile"),
            AppDestination.entries.map(AppDestination::label),
        )
    }
}
