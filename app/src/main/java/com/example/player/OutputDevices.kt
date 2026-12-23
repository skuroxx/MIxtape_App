package com.example.player

import android.media.AudioDeviceInfo
import android.os.Build

/** The stable key of a device Android reports (see [OutputSelection.keyOf]): its type plus its address, or its name. */
fun outputKeyOf(device: AudioDeviceInfo): String = OutputSelection.keyOf(
    type = device.type,
    address = if (Build.VERSION.SDK_INT >= 28) device.address.orEmpty() else "",
    name = device.productName?.toString().orEmpty()
)
