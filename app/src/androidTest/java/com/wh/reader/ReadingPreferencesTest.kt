package com.wh.reader

import android.graphics.Bitmap
import android.net.Uri
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.wh.reader.core.designsystem.HanScript
import com.wh.reader.core.designsystem.ReadingAlign
import com.wh.reader.core.designsystem.ReadingFont
import com.wh.reader.core.designsystem.ReadingPaper
import com.wh.reader.core.designsystem.ReadingStyle
import com.wh.reader.core.designsystem.ReadingTheme
import com.wh.reader.data.datasource.ReaderAssets
import com.wh.reader.data.repository.ReadingPreferences
import com.wh.reader.data.repository.ReadingProblem
import com.wh.reader.data.repository.ReadingProfile
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ReadingPreferencesTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    @get:Rule val fixtures = TemporaryFolder(context.cacheDir)
    private val files get() = fixtures.root.resolve("assets")

    @Test
    fun editingBothProfilesAndDraggingMarginsPreserveLibrarySettingsOnDisk() = runBlocking {
        val grid = booleanPreferencesKey("shelf.grid")
        val expected = ReadingStyle(
            size = 26, font = ReadingFont.Serif, weight = 600, lineHeight = 2.15f,
            letterSpacing = 1.25f, paragraphSpacing = 12, indent = 3, align = ReadingAlign.Justify,
            script = HanScript.Traditional, chineseLayout = true,
            leftMargin = 0, rightMargin = 45, topMargin = 34, bottomMargin = 30,
            showStatusBar = true, showNavigationBar = true,
            followSystem = true, manualDark = true,
            light = ReadingPaper(theme = ReadingTheme.MonetDark, monetTransparency = 37),
            dark = ReadingPaper(
                theme = ReadingTheme.Custom, background = 0xff111222.toInt(),
                foreground = 0xffEEEEFF.toInt(), imageTransparency = 82,
            ),
        )
        withStore { store, reading ->
            store.edit { it[grid] = false }
            for (top in 0..expected.topMargin step 2) reading.change(reading.defaults, expected.copy(topMargin = top))
            assertEquals(expected, reading.defaults.style.value)
            // Allow a normal settle, without flushing explicitly from UI.
            store.data.first { it[intPreferencesKey("reading_top")] == expected.topMargin }
        }
        withStore { store, reading ->
            assertEquals(expected, reading.defaults.style.value)
            assertEquals(false, store.data.first()[grid])
        }
    }

    @Test
    fun bothImagesOutliveTheirSourceAndRemovingOneKeepsTheOther() = runBlocking {
        val source = fixtures.newFile("source.png")
        val bitmap = Bitmap.createBitmap(16, 32, Bitmap.Config.ARGB_8888)
        source.outputStream().use { assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
        bitmap.recycle()
        val light = stringPreferencesKey("reading_light_image_file")
        val dark = stringPreferencesKey("reading_dark_image_file")
        withStore { store, reading ->
            reading.selectImage(reading.defaults, Uri.fromFile(source), dark = false)
            reading.selectImage(reading.defaults, Uri.fromFile(source), dark = true)
            store.data.first { it[light] != null && it[dark] != null }
        }
        assertTrue(source.delete())
        withStore { store, reading ->
            val restored = reading.defaults.style.value
            assertEquals(16, restored.light.image?.bitmap?.width)
            assertEquals(32, restored.dark.image?.bitmap?.height)
            reading.change(reading.defaults, restored.copy(light = restored.light.copy(image = null)))
            reading.flush()
            store.data.first { it[light] == null && it[dark] != null }
        }
        withStore { _, reading ->
            val restored = reading.defaults.style.value
            assertNull(restored.light.image)
            assertEquals(32, restored.dark.image?.bitmap?.height)
            assertEquals(restored.dark.image?.file, files.list()!!.single())
        }
    }

    @Test
    fun unavailablePrivateFilesAndInvalidFieldsFallBackWithoutResettingValidValues() = runBlocking {
        withStore { store, _ ->
            store.edit {
                it[intPreferencesKey("reading_size")] = 999
                it[stringPreferencesKey("reading_font")] = "Custom"
                it[stringPreferencesKey("reading_font_file")] = "../source"
                it[stringPreferencesKey("reading_light_image_file")] = "asset-00000000-0000-0000-0000-000000000000"
                it[booleanPreferencesKey("reading_light_use_image")] = true
                it[stringPreferencesKey("reading_dark_theme")] = "Unknown"
                it[intPreferencesKey("reading_left_percent")] = 36
            }
        }
        withStore { _, reading ->
            val restored = reading.defaults.style.value
            assertEquals(ReadingProblem.MissingAsset, reading.defaults.problem.value)
            assertEquals(ReadingFont.Sans, restored.font)
            assertEquals(ReadingStyle().size, restored.size)
            assertEquals(36, restored.leftMargin)
            assertFalse(restored.showStatusBar)
            assertFalse(restored.showNavigationBar)
            assertFalse(restored.light.useImage)
            assertEquals(ReadingTheme.MonetDark, restored.dark.theme)
        }
    }

    @Test
    fun legacyDpMarginsMigrateForDefaultsAndUnopenedBooksWithoutOverwritingPercentages() = runBlocking {
        val oldLeft = intPreferencesKey("reading_left")
        val oldRight = intPreferencesKey("reading_right")
        val newLeft = intPreferencesKey("reading_left_percent")
        val newRight = intPreferencesKey("reading_right_percent")
        val oldBookLeft = intPreferencesKey("book.7.reading_left")
        val oldBookRight = intPreferencesKey("book.7.reading_right")
        val bookRight = intPreferencesKey("book.7.reading_right_percent")
        withStore { store, _ ->
            store.edit {
                it[oldLeft] = 20
                it[oldRight] = 40
                it[intPreferencesKey("book.7.reading_size")] = 24
                it[oldBookLeft] = 0
                it[oldBookRight] = 20
                it[bookRight] = 43
                it[intPreferencesKey("book.7.reading_top")] = 24
            }
        }
        val width = context.resources.configuration.smallestScreenWidthDp
            .takeIf { it > 0 } ?: context.resources.configuration.screenWidthDp
        withStore { store, reading ->
            val restored = reading.defaults.style.value
            assertEquals((100f * 20 / width).roundToInt(), restored.leftMargin)
            assertEquals((100f * 40 / width).roundToInt(), restored.rightMargin)
            val saved = store.data.first()
            assertFalse(oldLeft in saved)
            assertFalse(oldRight in saved)
            assertFalse(oldBookLeft in saved)
            assertFalse(oldBookRight in saved)
            assertEquals(restored.leftMargin, saved[newLeft])
            assertEquals(restored.rightMargin, saved[newRight])
        }
        withStore { _, reading ->
            val book = reading.openReady(7).style.value
            assertEquals(0, book.leftMargin)
            assertEquals(43, book.rightMargin)
            assertEquals(24, book.topMargin)
            assertFalse(book.doublePage)
        }
    }

    @Test
    fun perBookSnapshotsSurviveFastSwitchesAndResetResumesInheritance() = runBlocking {
        val first = ReadingStyle(
            size = 30, leftMargin = 31, topMargin = 0, showStatusBar = true, doublePage = true,
            script = HanScript.Simplified, chineseLayout = true,
            dark = ReadingPaper(theme = ReadingTheme.Green),
        )
        val second = ReadingStyle(
            size = 14, indent = 0, bottomMargin = 0, showNavigationBar = true,
            light = ReadingPaper(theme = ReadingTheme.Parchment),
        )
        val defaults = ReadingStyle(size = 22, topMargin = 30, showStatusBar = true, showNavigationBar = true)
        withStore { store, reading ->
            val a = reading.openReady(1)
            val b = reading.openReady(10)
            val inherited = reading.openReady(11)
            reading.change(a, first)
            reading.close(a)
            val reopened = reading.openReady(1)
            assertEquals(first, reopened.style.value)
            reading.change(b, second)
            reading.change(reading.defaults, defaults)
            assertEquals(defaults, inherited.style.value)
            assertFalse(inherited.customized.value)
            assertEquals(first, reopened.style.value)
            assertEquals(second, b.style.value)
            reading.close(b)
            reading.close(reopened)
            reading.close(inherited)
            store.data.first {
                it[intPreferencesKey("book.1.reading_size")] == first.size &&
                    it[intPreferencesKey("book.10.reading_size")] == second.size &&
                    it[intPreferencesKey("reading_size")] == defaults.size
            }
        }
        withStore { store, reading ->
            val a = reading.openReady(1)
            assertTrue(a.customized.value)
            assertEquals(first, a.style.value)
            assertEquals(defaults, reading.defaults.style.value)
            reading.reset(a)
            assertEquals(defaults, a.style.value)
            assertFalse(a.customized.value)
            reading.change(reading.defaults, defaults.copy(size = 28))
            assertEquals(28, a.style.value.size)
            reading.close(a)
            store.data.first {
                it[intPreferencesKey("reading_size")] == 28 &&
                    it.asMap().keys.none { key -> key.name.startsWith("book.1.") }
            }
        }
        withStore { _, reading ->
            assertFalse(reading.openReady(1).customized.value)
            assertEquals(second, reading.openReady(10).style.value)
            assertEquals(28, reading.openReady(11).style.value.size)
        }
    }

    @Test
    fun restoredBookIdsCannotInheritSettingsFromMissingBooks() = runBlocking {
        withStore { store, reading ->
            reading.change(reading.defaults, ReadingStyle(size = 22))
            reading.change(reading.openReady(1), ReadingStyle(size = 34))
            reading.change(reading.openReady(10), ReadingStyle(size = 18))
            reading.flush()
            store.data.first { it[intPreferencesKey("book.10.reading_size")] == 18 }
        }
        withStore { _, reading ->
            reading.reconcile(setOf(10))
            val newBook = reading.openReady(1)
            assertFalse(newBook.customized.value)
            assertEquals(22, newBook.style.value.size)
            assertEquals(18, reading.openReady(10).style.value.size)
        }
    }

    @Test
    fun sharedImageLivesUntilLastBookRemovedEvenWhenReadersAreClosed() = runBlocking {
        val source = fixtures.newFile("shared.png")
        val bitmap = Bitmap.createBitmap(16, 32, Bitmap.Config.ARGB_8888)
        source.outputStream().use { assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
        bitmap.recycle()
        withStore { store, reading ->
            reading.selectImage(reading.defaults, Uri.fromFile(source), dark = false)
            for (id in listOf(1L, 10L)) {
                val profile = reading.openReady(id)
                reading.change(profile, profile.style.value.copy(weight = 700))
                reading.close(profile)
            }
            reading.change(reading.defaults, ReadingStyle())
            reading.flush()
            store.data.first {
                it[stringPreferencesKey("book.10.reading_light_image_file")] != null &&
                    it[stringPreferencesKey("reading_light_image_file")] == null
            }
        }
        assertTrue(source.delete())
        withStore { _, reading ->
            reading.removeBooks(setOf(1))
            assertEquals(1, files.list()!!.size)
            val book = reading.openReady(10)
            assertEquals(32, book.style.value.light.image?.bitmap?.height)
            reading.change(book, book.style.value.copy(size = 29))
            reading.removeBooks(setOf(10))
            reading.change(book, book.style.value.copy(size = 33)) // Late callback after removal.
            reading.close(book)
            assertTrue(files.list()!!.isEmpty())
            assertFalse(reading.openReady(10).customized.value)
        }
    }

    private suspend fun ReadingPreferences.openReady(id: Long): ReadingProfile =
        open(id).also { it.ready.first { ready -> ready } }

    private suspend fun withStore(block: suspend (DataStore<Preferences>, ReadingPreferences) -> Unit) {
        val job = SupervisorJob()
        val scope = CoroutineScope(job + Dispatchers.IO)
        try {
            val store = PreferenceDataStoreFactory.create(scope = scope) {
                fixtures.root.resolve("reader.preferences_pb")
            }
            val reading = ReadingPreferences(context, store, scope, ReaderAssets(context, files))
            withTimeout(10_000) {
                reading.ready.first { it }
                block(store, reading)
            }
        } finally {
            job.cancelAndJoin()
        }
    }
}
