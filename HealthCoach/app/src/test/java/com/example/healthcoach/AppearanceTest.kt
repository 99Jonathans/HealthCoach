package com.example.healthcoach

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.healthcoach.data.AppDb
import com.example.healthcoach.data.Tokens
import androidx.compose.ui.graphics.Color
import com.example.healthcoach.ui.AccentIds
import com.example.healthcoach.ui.DarkPalette
import com.example.healthcoach.ui.DesignIds
import com.example.healthcoach.ui.LightPalette
import com.example.healthcoach.ui.designFor
import com.example.healthcoach.ui.normalizeAccentId
import com.example.healthcoach.ui.normalizeDesignId
import com.example.healthcoach.ui.paletteFor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Appearance choices: accent palettes, design styles and their persistence in Tokens. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class AppearanceTest {
    private lateinit var app: Application
    private lateinit var ctx: Context
    private val dispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        app = ApplicationProvider.getApplicationContext()
        ctx = app
        for (name in listOf("secure_prefs_fallback", "secure_prefs")) {
            ctx.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear().commit()
        }
        runBlocking(Dispatchers.IO) { AppDb.get(ctx).clearAllTables() }
        Tokens(ctx).put("last_sync_ms", System.currentTimeMillis())
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun idsFallBackToDefaultsForUnknownValues() {
        assertEquals("jade", normalizeAccentId(null))
        assertEquals("jade", normalizeAccentId(""))
        assertEquals("jade", normalizeAccentId("pink-neon"))
        assertEquals("ocean", normalizeAccentId("ocean"))
        assertEquals("editorial", normalizeDesignId(null))
        assertEquals("editorial", normalizeDesignId("rounded"))
        assertEquals("soft", normalizeDesignId("soft"))
        assertEquals(6, AccentIds.size)
        assertEquals(3, DesignIds.size)
    }

    @Test
    fun everyAccentChangesPrimaryButKeepsNeutralSurfaces() {
        for (dark in listOf(true, false)) {
            val base = if (dark) DarkPalette else LightPalette
            val primaries = HashSet<Color>()
            for (id in AccentIds) {
                val pal = paletteFor(id, dark)
                assertEquals(dark, pal.dark)
                assertEquals(base.bg, pal.bg)
                assertEquals(base.surf, pal.surf)
                assertEquals(base.text, pal.text)
                assertEquals(base.warn, pal.warn)
                primaries.add(pal.green)
                if (id == "jade") {
                    assertEquals(base, pal)
                } else {
                    assertNotEquals(base.green, pal.green)
                    assertNotEquals(base.primaryContainer, pal.primaryContainer)
                }
            }
            assertEquals("each accent needs its own primary color", AccentIds.size, primaries.size)
        }
        // Unknown ids fall back to the default palette.
        assertEquals(paletteFor("jade", true), paletteFor("unknown", true))
        assertEquals(paletteFor("jade", false), paletteFor("unknown", false))
        // Editorial is the default design.
        assertEquals("editorial", designFor("unknown").id)
    }

    @Test
    fun designStylesDifferInRoundingHeadingsAndBackground() {
        val classic = designFor("editorial")
        val modern = designFor("modern")
        val soft = designFor("soft")
        assertTrue(classic.serifHeadings)
        assertFalse(classic.flatBackground)
        assertEquals(22, classic.radii.l)
        assertFalse(modern.serifHeadings)
        assertTrue(modern.flatBackground)
        assertEquals(16, modern.radii.l)
        assertFalse(soft.serifHeadings)
        assertFalse(soft.flatBackground)
        assertEquals(28, soft.radii.l)
        assertTrue("soft corners must be rounder than classic", soft.radii.l > classic.radii.l)
        assertTrue("modern corners must be tighter than classic", modern.radii.l < classic.radii.l)
    }

    @Test
    fun viewModelStoresAndReloadsAppearance() {
        val vm = MainViewModel(app)
        assertEquals("jade", vm.themeColor.value)
        assertEquals("editorial", vm.themeDesign.value)
        vm.saveThemeColor("violet")
        vm.saveThemeDesign("modern")
        assertEquals("violet", Tokens(ctx).str("theme_color"))
        assertEquals("modern", Tokens(ctx).str("theme_design"))
        // A new ViewModel reads the saved choice again (same as after an app restart).
        val again = MainViewModel(app)
        assertEquals("violet", again.themeColor.value)
        assertEquals("modern", again.themeDesign.value)
        // Invalid values never overwrite a saved choice with garbage.
        again.saveThemeColor("neon")
        again.saveThemeDesign("bubbly")
        assertEquals("jade", again.themeColor.value)
        assertEquals("editorial", again.themeDesign.value)
        assertEquals("jade", Tokens(ctx).str("theme_color"))
        assertEquals("editorial", Tokens(ctx).str("theme_design"))
    }
}
