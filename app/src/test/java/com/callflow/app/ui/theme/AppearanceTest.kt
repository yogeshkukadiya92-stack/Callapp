package com.callflow.app.ui.theme

import android.content.Context
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.test.core.app.ApplicationProvider
import com.callflow.app.data.session.ThemeMode
import com.callflow.app.data.session.ThemePreferences
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AppearanceTest {
    @Test fun appearanceSurvivesNewStoreInstancesAndCanSwitchBack() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.getSharedPreferences("callflow_appearance", 0).edit().clear().commit()
        // No saved choice: the app starts in light mode.
        assertEquals(ThemeMode.LIGHT, ThemePreferences(context).currentMode)
        ThemePreferences(context).setMode(ThemeMode.LIGHT)
        assertEquals(ThemeMode.LIGHT, ThemePreferences(context).currentMode)
        ThemePreferences(context).setMode(ThemeMode.DARK)
        assertEquals(ThemeMode.DARK, ThemePreferences(context).currentMode)
    }

    @Test fun bothPalettesKeepPrimaryAndSecondaryTextReadable() {
        listOf(false, true).forEach { dark ->
            val colors = callFlowColorScheme(dark)
            listOf(colors.onBackground to colors.background, colors.onSurface to colors.surface,
                colors.onSurfaceVariant to colors.surface, colors.onPrimaryContainer to colors.primaryContainer).forEach { (text, background) ->
                assertTrue("Text contrast in dark=$dark", contrast(text, background) >= 4.5f)
            }
        }
        val light = callFlowColorScheme(false)
        assertTrue(contrast(light.primary, light.surface) >= 4.5f)
        assertTrue(contrast(light.tertiary, light.surface) >= 4.5f)
    }

    private fun contrast(a: Color, b: Color): Float =
        (maxOf(a.luminance(), b.luminance()) + .05f) / (minOf(a.luminance(), b.luminance()) + .05f)
}
