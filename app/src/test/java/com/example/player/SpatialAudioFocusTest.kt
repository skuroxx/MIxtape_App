package com.example.player

import android.content.Context
import android.media.AudioManager
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@OptIn(UnstableApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SpatialAudioFocusTest {

    @Test
    fun spatialAudioControllerKeepsExoPlayerInternalAudioFocusDisabled() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val shadowAudioManager = Shadows.shadowOf(audioManager)

        val player = ExoPlayer.Builder(context)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .build(),
                /* handleAudioFocus = */ false
            )
            .build()
        try {
            val spatialController = SpatialAudioController(context) {}
            spatialController.apply(player, enable = false)
            player.playWhenReady = true
            player.prepare()

            assertNull(
                "ExoPlayer must not request its own AudioFocusRequest when MusicPlaybackService owns audio focus",
                shadowAudioManager.lastAudioFocusRequest
            )
            spatialController.release()
        } finally {
            player.release()
        }
    }
}
