package com.example.healthcoach

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.healthcoach.data.AppDb
import com.example.healthcoach.data.Tokens
import androidx.compose.ui.graphics.Color
import androidx.compose.material3.darkColorScheme
import com.example.healthcoach.ui.AccentIds
import com.example.healthcoach.ui.DarkPalette
import com.example.healthcoach.ui.DesignIds
import com.example.healthcoach.ui.LightPalette
import com.example.healthcoach.ui.SYSTEM_ACCENT
import com.example.healthcoach.ui.designFor
import com.example.healthcoach.ui.dynamicPalette
import com.example.healthcoach.ui.highContrast
import com.example.healthcoach.ui.normalizeAccentId
import com.example.healthcoach.ui.normalizeDesignId
import com.example.healthcoach.ui.normalizeTextContrastId
import com.example.healthcoach.ui.normalizeTextScaleId
import com.example.healthcoach.ui.normalizeThemeMode
import com.example.healthcoach.ui.oledBlack
import com.example.healthcoach.ui.paletteFor
import com.example.healthcoach.ui.textScaleFor
import com.example.healthcoach.ui.themeIsBlack
import com.example.healthcoach.ui.themeIsDark
import com.example.healthcoach.ui.widgetPalette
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

    @Test
    fun modesCoverAutoBlackSystemAndFallbacks() {
        assertEquals("system", normalizeThemeMode(null))
        assertEquals("system", normalizeThemeMode("weird"))
        assertEquals("auto", normalizeThemeMode("auto"))
        assertEquals("black", normalizeThemeMode("black"))
        assertTrue(themeIsBlack("black"))
        assertFalse(themeIsBlack("dark"))
        // Auto: dark from 20:00 until 07:00 (morning excluded).
        assertTrue(themeIsDark("auto", false, 20 * 60))
        assertTrue(themeIsDark("auto", false, 23 * 60 + 59))
        assertTrue(themeIsDark("auto", false, 6 * 60 + 59))
        assertFalse(themeIsDark("auto", false, 7 * 60))
        assertFalse(themeIsDark("auto", false, 19 * 60 + 59))
        // Explicit modes override the system; system follows the system value.
        assertFalse(themeIsDark("light", true, 23 * 60))
        assertTrue(themeIsDark("dark", false, 12 * 60))
        assertTrue(themeIsDark("black", false, 12 * 60))
        assertFalse(themeIsDark("system", false, 12 * 60))
        assertTrue(themeIsDark("system", true, 12 * 60))
    }

    @Test
    fun textScaleContrastOledAndDynamicColors() {
        assertEquals(1f, textScaleFor("normal"), 0f)
        assertEquals(1.15f, textScaleFor("large"), 0f)
        assertEquals(1.3f, textScaleFor("xlarge"), 0f)
        assertEquals(1f, textScaleFor("huge"), 0f)
        assertEquals("normal", normalizeTextScaleId("weird"))
        assertEquals("high", normalizeTextContrastId("high"))
        assertEquals("normal", normalizeTextContrastId("xlarge"))
        assertEquals(SYSTEM_ACCENT, normalizeAccentId("system"))
        assertEquals(paletteFor("jade", true), paletteFor("system", true))
        // OLED black: pure black surfaces, accents stay.
        val black = DarkPalette.oledBlack()
        assertEquals(Color.Black, black.bg)
        assertEquals(Color.Black, black.surf)
        assertEquals(DarkPalette.green, black.green)
        assertEquals(DarkPalette.text, black.text)
        assertEquals(LightPalette, LightPalette.oledBlack())
        // High contrast: stronger text and muted text, surfaces unchanged.
        val hc = DarkPalette.highContrast()
        assertEquals(Color.White, hc.text)
        assertNotEquals(DarkPalette.muted, hc.muted)
        assertEquals(DarkPalette.bg, hc.bg)
        val hcl = LightPalette.highContrast()
        assertEquals(Color.Black, hcl.text)
        assertNotEquals(LightPalette.muted, hcl.muted)
        // Material You scheme feeds surfaces and the three main accents.
        val scheme = darkColorScheme(
            primary = Color(0xFF112233), secondary = Color(0xFF223344), tertiary = Color(0xFF334455),
            background = Color(0xFF010203), surface = Color(0xFF040506), onBackground = Color(0xFFFAFAFA),
            onSurfaceVariant = Color(0xFFCCCCCC)
        )
        val dyn = dynamicPalette(scheme, true)
        assertEquals(Color(0xFF112233), dyn.green)
        assertEquals(Color(0xFF223344), dyn.blue)
        assertEquals(Color(0xFF334455), dyn.purple)
        assertEquals(Color(0xFF010203), dyn.bg)
        assertEquals(Color(0xFF040506), dyn.surf)
        assertEquals(Color(0xFFFAFAFA), dyn.text)
        // Widget palette follows fixed accents; "system" resolves without crashing (Android 12+).
        assertEquals(DarkPalette, widgetPalette(ctx, "jade", true))
        assertEquals(paletteFor("ocean", false), widgetPalette(ctx, "ocean", false))
        val sys = widgetPalette(ctx, "system", true)
        assertTrue(sys.dark)
    }

    @Test
    fun viewModelStoresModesTextScaleContrastAndSystemAccent() {
        val vm = MainViewModel(app)
        vm.saveThemeMode("auto")
        vm.saveThemeColor("system")
        vm.saveTextScale("large")
        vm.saveTextContrast("high")
        assertEquals("auto", Tokens(ctx).str("theme_mode"))
        assertEquals("system", Tokens(ctx).str("theme_color"))
        assertEquals("large", Tokens(ctx).str("text_scale"))
        assertEquals("high", Tokens(ctx).str("text_contrast"))
        val again = MainViewModel(app)
        assertEquals("auto", again.themeMode.value)
        assertEquals("system", again.themeColor.value)
        assertEquals("large", again.textScale.value)
        assertEquals("high", again.textContrast.value)
        // Black mode and fallbacks for invalid values.
        again.saveThemeMode("black")
        assertEquals("black", again.themeMode.value)
        again.saveThemeMode("neon")
        assertEquals("system", again.themeMode.value)
        again.saveTextContrast("weird")
        assertEquals("normal", again.textContrast.value)
    }
}
