package com.example.audio.eq;

/**
 * What is actually known about bit-perfect output, so the UI never claims more than is true. "Requested" is only a
 * setting; the other values say how far the request got.
 */
public enum BitPerfectStatus {
    NOT_REQUESTED("Bit-perfect is off"),
    OS_TOO_OLD("Bit-perfect USB output needs Android 14 or newer; processing is bypassed, but the system mixer still runs"),
    NO_USB_DEVICE("No USB audio device connected; processing is bypassed, but this is not bit-perfect"),
    DEVICE_HAS_NO_BIT_PERFECT_MIXER("This USB device offers no bit-perfect mixer; processing is bypassed only"),
    REQUEST_REFUSED("Android did not accept the bit-perfect request; processing is bypassed only"),
    ENGAGED("Bit-perfect mixer requested and confirmed by Android, stream format matches"),
    ENGAGED_FORMAT_UNCONFIRMED("Bit-perfect mixer set, but the stream format does not match it (or is not known yet)");

    public final String message;

    BitPerfectStatus(String message) {
        this.message = message;
    }

    public boolean isEngaged() {
        return this == ENGAGED || this == ENGAGED_FORMAT_UNCONFIRMED;
    }

    public static BitPerfectStatus of(
            boolean requested, boolean osSupportsIt, boolean usbPresent, boolean deviceHasBitPerfectMixer,
            boolean platformAccepted, boolean formatMatches) {
        if (!requested) return NOT_REQUESTED;
        if (!osSupportsIt) return OS_TOO_OLD;
        if (!usbPresent) return NO_USB_DEVICE;
        if (!deviceHasBitPerfectMixer) return DEVICE_HAS_NO_BIT_PERFECT_MIXER;
        if (!platformAccepted) return REQUEST_REFUSED;
        return formatMatches ? ENGAGED : ENGAGED_FORMAT_UNCONFIRMED;
    }
}
