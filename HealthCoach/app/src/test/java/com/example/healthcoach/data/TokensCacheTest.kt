package com.example.healthcoach.data

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The cached preference store stays in sync between Tokens instances and clears cleanly. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class TokensCacheTest {
    private lateinit var ctx: Context

    @Before
    fun setUp() {
        ctx = ApplicationProvider.getApplicationContext()
        Tokens.clearCache()
        ctx.getSharedPreferences("secure_prefs_fallback", Context.MODE_PRIVATE).edit().clear().commit()
    }

    @Test
    fun tokensInstancesShareOneStoreAndClearAllKeys() {
        val a = Tokens(ctx)
        val b = Tokens(ctx)
        a.put("cache_key", "value")
        a.put("cache_num", 7L)
        assertEquals("value", b.str("cache_key"))
        assertEquals(7L, b.long("cache_num"))
        b.remove("cache_key")
        assertNull(a.str("cache_key"))
        b.clear()
        assertEquals(0L, a.long("cache_num"))
    }
}
