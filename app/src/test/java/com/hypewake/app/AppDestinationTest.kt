package com.hypewake.app

import com.hypewake.app.ui.AppDestination
import org.junit.Assert.assertEquals
import org.junit.Test

class AppDestinationTest {
    @Test
    fun bottomNavigationContainsAllProductAreasInOrder() {
        assertEquals(
            listOf("Home", "Alarms", "Hype Music", "Goals", "Progress", "Profile"),
            AppDestination.entries.map(AppDestination::label),
        )
    }
}
