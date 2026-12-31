package dev.aitris.data

import kotlin.test.Test
import kotlin.test.assertEquals

class DataStoreNameTest {
    /** Under another name the app would open an empty file: no scores, settings or saved game. */
    @Test
    fun theDataStoreKeepsItsFileName() {
        assertEquals("stackfall", DATA_STORE_NAME)
    }
}
