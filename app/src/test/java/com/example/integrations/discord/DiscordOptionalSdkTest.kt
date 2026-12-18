package com.example.integrations.discord

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.BuildConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class DiscordOptionalSdkTest {

    @Test
    fun socialSdkPresenceBackend_degradesCleanlyWithoutNativeSdk() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val backend = SocialSdkPresenceBackend(ctx, applicationId = 123456789L)
        assertFalse(backend.isSdkBundled())
        assertFalse(backend.isAvailable)

        backend.connect()
        assertEquals(DiscordLinkState.UNAVAILABLE, backend.state.value)
        val msg = backend.statusMessage.value.orEmpty()
        if (!BuildConfig.DISCORD_SDK_BUNDLED) {
            assertTrue(msg.contains("not bundled", ignoreCase = true))
        } else {
            assertTrue(msg.contains("unavailable", ignoreCase = true))
        }
    }
}
