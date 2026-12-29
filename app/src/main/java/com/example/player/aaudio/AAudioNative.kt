package com.example.player.aaudio

import java.nio.ByteBuffer

internal object AAudioNative {
    private val loaded = runCatching { System.loadLibrary("mixtape_aaudio") }.isSuccess

    /** False below Android 8, or if the library is missing from the build. */
    val available: Boolean by lazy { loaded && android.os.Build.VERSION.SDK_INT >= 26 && nativeAvailable() }

    @JvmStatic private external fun nativeAvailable(): Boolean
    @JvmStatic external fun nativeOpen(rate: Int, channels: Int, format: Int, exclusive: Boolean): Long
    @JvmStatic external fun nativeStart(handle: Long): Int
    @JvmStatic external fun nativePause(handle: Long): Int
    @JvmStatic external fun nativeClose(handle: Long)
    @JvmStatic external fun nativeWrite(handle: Long, buffer: ByteBuffer, frames: Int): Int
    @JvmStatic external fun nativePending(handle: Long): Long
    @JvmStatic external fun nativeIsExclusive(handle: Long): Boolean
}
