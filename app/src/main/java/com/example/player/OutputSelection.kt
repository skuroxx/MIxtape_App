package com.example.player

/** One output Android currently reports. [key] is stable across reconnects (the device [id] is not). */
data class OutputCandidate(val id: Int, val key: String, val type: Int, val name: String) {
    val isUsb: Boolean get() = OutputSelection.isUsb(type)
}

/**
 * Which output the listener's music should go to. Plain functions on plain data (the Android device types are the
 * `AudioDeviceInfo.TYPE_*` numbers) so the rules are testable without a phone.
 *
 * Android treats a chosen device as a preference for this app's audio: it is honoured when that device is connected
 * and usable, and the system falls back to its own routing when it is not.
 */
object OutputSelection {
    // AudioDeviceInfo.TYPE_* values
    private const val BUILTIN_SPEAKER = 2
    private const val WIRED_HEADSET = 3
    private const val WIRED_HEADPHONES = 4
    private const val LINE_ANALOG = 5
    private const val BLUETOOTH_A2DP = 8
    private const val HDMI = 9
    private const val USB_DEVICE = 11
    private const val USB_ACCESSORY = 12
    private const val USB_HEADSET = 22
    private const val HEARING_AID = 23
    private const val BLE_HEADSET = 26
    private const val BLE_SPEAKER = 27
    private const val BLE_BROADCAST = 30

    private val USB_TYPES = setOf(USB_DEVICE, USB_ACCESSORY, USB_HEADSET)
    private val BLUETOOTH_TYPES = setOf(BLUETOOTH_A2DP, BLE_HEADSET, BLE_SPEAKER, BLE_BROADCAST)
    private val WIRED_TYPES = setOf(WIRED_HEADSET, WIRED_HEADPHONES, LINE_ANALOG)

    /** The outputs worth offering for music. Phone-call routes, the earpiece and system-internal sinks are left out. */
    private val SELECTABLE = setOf(BUILTIN_SPEAKER, HDMI, HEARING_AID) + USB_TYPES + BLUETOOTH_TYPES + WIRED_TYPES

    fun isUsb(type: Int) = type in USB_TYPES

    fun isSelectable(type: Int) = type in SELECTABLE

    /** A key that survives unplugging and reconnecting: the device type plus its address (or its name when it has none). */
    fun keyOf(type: Int, address: String, name: String): String = "$type|${address.ifBlank { name }}"

    fun typeLabel(type: Int): String = when (type) {
        BUILTIN_SPEAKER -> "Phone speaker"
        in WIRED_TYPES -> "Wired headphones"
        in BLUETOOTH_TYPES -> "Bluetooth"
        in USB_TYPES -> "USB audio"
        HDMI -> "HDMI"
        HEARING_AID -> "Hearing aid"
        else -> "Audio output"
    }

    /**
     * The device to ask Android for, or null to leave routing to the system:
     *  1. the output the listener picked, if it is connected right now;
     *  2. otherwise the first USB DAC when "prefer USB DAC" (or bit-perfect) is on;
     *  3. otherwise nothing.
     * A picked output that is not connected falls through to 2 and 3 instead of leaving the music with nowhere to go.
     */
    fun pick(preferredKey: String, preferUsb: Boolean, devices: List<OutputCandidate>): OutputCandidate? {
        if (preferredKey.isNotBlank()) devices.firstOrNull { it.key == preferredKey }?.let { return it }
        return if (preferUsb) devices.firstOrNull { it.isUsb } else null
    }
}
