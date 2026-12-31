package dev.aitris.engine

import kotlin.test.Test
import kotlin.test.assertEquals

class EngineInfoTest {
    @Test
    fun versionIsSet() {
        assertEquals("0.1.0", EngineInfo.VERSION)
    }
}
