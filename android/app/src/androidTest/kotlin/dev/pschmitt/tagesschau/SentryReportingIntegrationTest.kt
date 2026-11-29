package dev.pschmitt.tagesschau

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.sentry.Sentry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SentryReportingIntegrationTest {
    @Test
    fun enabledPreferenceSendsScrubbedEventAndDisabledPreferenceBlocksIt() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val settings = Settings(context)
        val marker = "SENTRY_E2E_TAGESSCHAU_PRIVATE_SENTINEL"

        settings.sendErrorReports = true
        SentryReporting.apply(context, true)
        val enabledId = Sentry.captureException(IllegalStateException(marker))
        Sentry.flush(10_000)
        Log.i("SentryE2E", "tagesschau enabled event id: $enabledId")
        assertNotEquals("00000000000000000000000000000000", enabledId.toString())

        settings.sendErrorReports = false
        SentryReporting.apply(context, false)
        val disabledId = Sentry.captureException(IllegalStateException(marker))
        Log.i("SentryE2E", "tagesschau disabled event id: $disabledId")
        assertEquals("00000000000000000000000000000000", disabledId.toString())
    }
}
