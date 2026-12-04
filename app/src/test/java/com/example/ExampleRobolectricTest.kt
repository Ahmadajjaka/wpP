package com.example

import android.content.Context
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import com.example.core.converter.FileConverterEngine
import com.example.core.converter.ImageTargetFormat
import com.example.core.storage.StorageVolumeStats
import com.example.data.db.FavoriteEntity
import com.example.data.db.MamoDatabase
import com.example.data.db.MamoRepository
import com.example.ui.i18n.EnglishStrings
import com.example.ui.i18n.LocalAppStrings
import com.example.ui.screens.HomeDashboardScreen
import com.example.ui.splash.MamoSplashScreen
import com.example.ui.theme.MamoFilesTheme
import com.example.ui.theme.ThemePreference
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun appName_matchesMamoFiles() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val appName = context.getString(R.string.app_name)
        assertEquals("MAMO Files", appName)
    }

    @Test
    fun roomPersistence_favoritesHistoryAndSettingsWorkOffline() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = MamoDatabase.getInstance(context)
        val repo = MamoRepository(db)

        repo.updateSettings { it.copy(largeFileThresholdMb = 50, defaultExtractToSubfolder = true) }
        val settings = repo.getSettingsOnce()
        assertEquals(50, settings.largeFileThresholdMb)
        assertTrue(settings.defaultExtractToSubfolder)

        val fav = FavoriteEntity("/tmp/sample.zip", "sample.zip", "application/zip", false, 1024L)
        repo.toggleFavorite(fav, currentlyFavorite = false)
        assertTrue(repo.favorites.first().any { it.uriOrPath == "/tmp/sample.zip" })

        repo.addHistory("sample.zip", "EXTRACT", "SUCCESS", "/tmp/out", 2048L, "ZIP • 3 files")
        val hist = repo.history.first()
        assertTrue(hist.any { it.fileName == "sample.zip" && it.operationType == "EXTRACT" })
    }

    @Test
    fun textToPdf_andImageConversion_workOffline() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dir = tempFolder.newFolder("convert_test")
        val txtFile = File(dir, "notes.txt").apply {
            writeText("MAMO Files Offline Engine\nYour Files. Your Control.", Charsets.UTF_8)
        }
        val pdfOut = File(dir, "notes.pdf")
        val res = FileConverterEngine.convertTextToPdf(txtFile, pdfOut, context)
        assertTrue(res.outputFile.exists())
        assertTrue(res.outputFile.length() > 100L)

        val extractedTxt = File(dir, "notes_extracted.txt")
        val extractRes = FileConverterEngine.extractTextFromPdf(context, pdfOut, extractedTxt)
        assertTrue(extractRes.outputFile.exists())
        assertTrue(extractRes.extractedTextPreview.orEmpty().contains("MAMO Files"))

        // Create minimal 16x16 bitmap and convert PNG -> WEBP
        val bmp = android.graphics.Bitmap.createBitmap(16, 16, android.graphics.Bitmap.Config.ARGB_8888)
        val pngFile = File(dir, "sample.png")
        pngFile.outputStream().use { bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        bmp.recycle()

        val webpOutcome = FileConverterEngine.convertImageFormat(pngFile, dir, ImageTargetFormat.WEBP, 85)
        assertTrue(webpOutcome.outputFile.exists())
        assertEquals("webp", webpOutcome.outputFile.extension)
    }

    @Test
    fun homeDashboard_displaysExtractAnyArchive_andHandlesStorageAccessRequest() {
        var extractClicked = false
        var storageGrantClicked = false
        composeTestRule.setContent {
            MamoFilesTheme(themePreference = ThemePreference.DARK) {
                CompositionLocalProvider(LocalAppStrings provides EnglishStrings) {
                    HomeDashboardScreen(
                        volumes = listOf(StorageVolumeStats("Internal Storage", 64_000_000_000L, 32_000_000_000L, false, "/storage/emulated/0")),
                        safRoots = emptyList(),
                        largeThresholdMb = 50,
                        trashCount = 0,
                        favoritesCount = 0,
                        isExpandedScreen = false,
                        onExtractAnyArchive = { extractClicked = true },
                        onOpenFilePicker = {},
                        onNavigateCompress = {},
                        onNavigateConvert = {},
                        onNavigateSmartExtract = {},
                        onNavigateSearch = {},
                        onOpenCategory = { _, _ -> },
                        onOpenSafRoot = {},
                        onUnmountSafRoot = {},
                        onRequestMountSaf = { storageGrantClicked = true },
                        onPickMedia = {},
                        onToggleTheme = {},
                        onToggleLanguage = {},
                        onOpenSettings = {}
                    )
                }
            }
        }

        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Extract Any Archive").assertIsDisplayed()
        composeTestRule.onNodeWithTag("extract_any_archive_button").performClick()
        composeTestRule.waitForIdle()
        assertTrue(extractClicked)

        composeTestRule.onNodeWithTag("request_storage_access_card_button")
            .performScrollTo()
            .performClick()
        composeTestRule.waitForIdle()
        assertTrue(storageGrantClicked)
    }

    @Test
    fun splashScreen_rendersFilesSubtitle() {
        composeTestRule.setContent {
            MamoFilesTheme(themePreference = ThemePreference.DARK) {
                MamoSplashScreen(onFinished = {})
            }
        }
        composeTestRule.onNodeWithText("FILES").assertExists()
    }
}
