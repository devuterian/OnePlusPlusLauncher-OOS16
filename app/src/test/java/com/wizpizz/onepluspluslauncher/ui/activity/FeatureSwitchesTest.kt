package com.wizpizz.onepluspluslauncher.ui.activity

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FeatureSwitchesTest {
    @Test
    fun ignoresBindingThenSavesChangesWithoutPressedState() {
        val writes = mutableListOf<Pair<String, Boolean>>()
        val switches = FeatureSwitches { key, checked -> writes.add(key to checked) }
        val focus = switches.listenerFor("focus")
        val search = switches.listenerFor("search")

        focus.onCheckedChanged(null, true)
        search.onCheckedChanged(null, false)
        assertTrue(writes.isEmpty())

        switches.isBinding = false
        focus.onCheckedChanged(null, false)
        search.onCheckedChanged(null, true)
        focus.onCheckedChanged(null, true)
        assertEquals(listOf("focus" to false, "search" to true, "focus" to true), writes)
    }
}
