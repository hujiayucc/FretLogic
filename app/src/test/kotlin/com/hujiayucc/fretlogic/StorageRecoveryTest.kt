package com.hujiayucc.fretlogic

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.*
import com.hujiayucc.fretlogic.core.theory.model.FretLogicBackupPayload
import com.hujiayucc.fretlogic.data.*
import java.io.IOException
import kotlin.test.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class StorageRecoveryTest {
    private val key = stringPreferencesKey("library")
    private val settings = stringPreferencesKey("settings")
    private val invalid = """{"schemaVersion":2,"exportedAtEpochMs":1,"favoriteChords":["G"]}"""
    private val data = MutableStateFlow(preferencesOf(key to invalid, settings to """{"capo":2}"""))
    private val backend = object : DataStore<Preferences> {
        private val lock = Mutex()
        override val data = this@StorageRecoveryTest.data
        override suspend fun updateData(transform: suspend (Preferences) -> Preferences): Preferences =
            lock.withLock { transform(data.value).also { data.value = it } }
    }
    private val replacement = FretLogicBackupPayload(exportedAtEpochMs = 123, favoriteChords = listOf("Am"))

    @Test fun invalidLibraryNeverBecomesAnEmptyWriteBase() = runBlocking {
        val store = WorkbenchStore(backend) { _, _ -> error("unexpected recovery") }
        assertEquals(StorageHealth.INCOMPATIBLE, store.state.first().libraryHealth)
        assertFailsWith<IOException> { store.updateLibrary { replacement } }
        store.updatePreferences { it.copy(capo = 3) }
        assertEquals(invalid, data.value[key])
        assertEquals(3, store.state.first().preferences.capo)
        data.value = preferencesOf(key to "{", settings to "broken")
        assertFailsWith<IOException> { store.updateLibrary { replacement } }
        assertFailsWith<IOException> { store.updatePreferences { it.copy(completedIntroduction = true) } }
        assertEquals("broken", data.value[settings])
        assertEquals("{", data.value[key])
    }

    @Test fun archiveMustSucceedBeforeReplacementAndCannotOverwriteHealthyData() = runBlocking {
        val failed = WorkbenchStore(backend) { _, _ -> throw IOException() }
        assertFailsWith<IOException> { failed.recover(StoragePart.LIBRARY, replacement) }
        assertEquals(invalid, data.value[key])
        val archived = mutableListOf<String>()
        val store = WorkbenchStore(backend) { _, raw -> archived += raw }
        val attempts = coroutineScope {
            List(2) { async { runCatching { store.recover(StoragePart.LIBRARY, replacement) } } }.awaitAll()
        }
        assertEquals(1, attempts.count { it.isSuccess })
        assertEquals(listOf(invalid), archived)
        assertEquals(replacement, store.state.first().library)
        assertFailsWith<IOException> { store.recover(StoragePart.LIBRARY, null) }
        assertEquals(2, store.state.first().preferences.capo)
    }

    @Test fun resetOnlyAffectsDamagedSettings() = runBlocking {
        data.value = preferencesOf(key to invalid, settings to "bad")
        val store = WorkbenchStore(backend) { part, raw ->
            assertEquals(StoragePart.SETTINGS, part)
            assertEquals("bad", raw)
        }
        store.recover(StoragePart.SETTINGS, null)
        assertEquals(invalid, data.value[key])
        assertFalse(store.state.first().preferences.completedIntroduction)
        assertEquals(StorageHealth.OK, store.state.first().settingsHealth)
    }

    @Test fun newerSettingsAndInvalidCapoRemainReadOnlyWithoutBlockingFavorites() = runBlocking {
        val store = WorkbenchStore(backend) { _, _ -> error("unexpected archive") }
        for (value in listOf("""{"schemaVersion":2}""", """{"capo":99}""")) {
            data.value = preferencesOf(settings to value)
            assertFailsWith<IOException> { store.updatePreferences { it.copy(completedIntroduction = true) } }
            store.updateLibrary { replacement }
            assertEquals(replacement, store.state.first().library)
            assertEquals(value, store.raw(StoragePart.SETTINGS))
        }
    }
}
