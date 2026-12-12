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
    fun `default z2 boat 122 anc calibration matches exact 10-band curve and preamp`() {
        val settings = EqSettings()
        assertEquals(-4.5f, settings.preAmpGainDb, 0.01f)
        assertEquals(-1.0f, EqConstants.LIMITER_THRESHOLD_DB, 0.01f)
        assertEquals(
            listOf(-4.0f, -5.5f, -4.0f, -1.5f, 0.0f, 1.5f, 3.0f, 3.5f, 1.0f, 0.0f),
            settings.bandGains,
        )
        assertTrue(settings.matchesZ2BoatCalibration())
    }
}
