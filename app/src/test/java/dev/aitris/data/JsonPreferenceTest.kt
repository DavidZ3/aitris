package dev.stackfall.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import java.io.File
import java.io.IOException
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class JsonPreferenceTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val key = stringPreferencesKey("numbers")
    private val fallback = listOf(-1)

    private fun preference(dataStore: DataStore<Preferences>) =
        JsonPreference(dataStore, "numbers", ListSerializer(Int.serializer()), fallback)

    private fun TestScope.newDataStore(): DataStore<Preferences> {
        val file = File(tempFolder.root, "test.preferences_pb")
        return PreferenceDataStoreFactory.create(scope = backgroundScope, produceFile = { file })
    }

    @Test
    fun aMissingKeyReadsAsTheDefault() = runTest {
        assertEquals(fallback, preference(newDataStore()).values.first())
    }

    @Test
    fun blankTextAndBadJsonReadAsTheDefault() = runTest {
        val store = newDataStore()
        val preference = preference(store)

        for (text in listOf("", "  ", "{garbage", "[\"a\"]", "{}")) {
            store.edit { it[key] = text }
            assertEquals(fallback, preference.values.first(), "text '$text'")
        }
    }

    @Test
    fun anIntUnderTheNameReadsAsTheDefaultAndUpdateReplacesIt() = runTest {
        val store = newDataStore()
        val preference = preference(store)
        store.edit { it[intPreferencesKey("numbers")] = 5 }

        assertEquals(fallback, preference.values.first())
        preference.update { it + 2 }

        assertEquals(listOf(-1, 2), preference.values.first())
    }

    @Test
    fun updateOverBadDataStartsFromTheDefault() = runTest {
        val store = newDataStore()
        val preference = preference(store)
        store.edit { it[key] = "{garbage" }

        preference.update { it + 7 }

        assertEquals("[-1,7]", store.data.first()[key])
        assertEquals(listOf(-1, 7), preference.values.first())
    }

    @Test
    fun anUpdateThatReturnsAnEqualValueLeavesTheStoredTextAsItIs() = runTest {
        val store = newDataStore()
        val preference = preference(store)

        for (text in listOf("{garbage", "[ 1 , 2 ]")) {
            store.edit { it[key] = text }
            preference.update { it.toList() }
            assertEquals(text, store.data.first()[key])
        }
    }

    @Test
    fun anUpdateThatReturnsTheDefaultOfAMissingKeyStoresNothing() = runTest {
        val store = newDataStore()

        preference(store).update { it }

        assertEquals(null, store.data.first()[key])
    }

    @Test
    fun anIoExceptionWhileReadingGivesTheDefault() = runTest {
        assertEquals(fallback, preference(FailingDataStore(IOException("disk gone"))).values.first())
    }

    @Test
    fun anyOtherReadFailurePropagates() = runTest {
        val preference = preference(FailingDataStore(IllegalStateException("bug")))

        assertFailsWith<IllegalStateException> { preference.values.first() }
    }

    /** A value its class refuses is bad data too, although decoding it throws no SerializationException. */
    @Test
    fun aValueThatBreaksARequireOfItsClassReadsAsTheDefault() = runTest {
        val store = newDataStore()
        val preference = JsonPreference(store, "numbers", Positive.serializer(), Positive(1))
        store.edit { it[key] = """{"value":-5}""" }

        assertEquals(Positive(1), preference.values.first())
        preference.update { Positive(it.value + 1) }

        assertEquals(Positive(2), preference.values.first())
    }

    @Serializable
    private data class Positive(val value: Int) {
        init {
            require(value > 0) { "value must be positive, was $value" }
        }
    }

    /** A DataStore whose reads always fail with [error]. */
    private class FailingDataStore(private val error: Throwable) : DataStore<Preferences> {
        override val data: Flow<Preferences> = flow<Preferences> { throw error }

        override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences =
            throw error
    }
}
