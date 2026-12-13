package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.audio.EqConstants
import com.example.audio.EqSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

    @Test
    fun `read string from context`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val appName = context.getString(R.string.app_name)
        assertEquals("Neckband EQ", appName)
    }

    @Test
    fun `default dolby mode on calibration matches exact 10-band curve and preamp`() {
        val settings = EqSettings()
        assertTrue(settings.dolbyModeEnabled)
        assertEquals(-2.5f, settings.preAmpGainDb, 0.01f)
        assertEquals(-1.0f, EqConstants.LIMITER_THRESHOLD_DB, 0.01f)
        assertEquals(
            listOf(1.5f, -1.5f, -2.5f, -1.0f, 0.0f, 1.0f, 2.5f, 3.0f, 1.0f, 0.0f),
            settings.bandGains,
        )
        assertTrue(settings.matchesZ2BoatCalibration())
    }

    @Test
    fun `dolby mode off preset matches fuller bass-compensated curve and -1_0 dB preamp`() {
        assertEquals(-1.0f, EqConstants.presetPreAmpForDolbyMode(false), 0.01f)
        assertEquals(
            listOf(3.0f, 0.5f, -2.0f, -1.0f, 0.0f, 1.0f, 2.5f, 3.0f, 1.5f, 0.5f),
            EqConstants.presetGainsForDolbyMode(false),
        )
    }
}
