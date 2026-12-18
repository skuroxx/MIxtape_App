package com.example.audio.eq;

/**
 * Decides which output the sound is going to, and says HOW it knows.
 *
 * Android 13+ can be asked directly which device media will use; that answer is labelled
 * {@link Source#ANDROID_SELECTED}. On older Android, or when Android's answer is empty, the active route is only
 * <b>inferred</b> from the connected outputs (USB &gt; wired &gt; Bluetooth &gt; speaker) and is labelled
 * {@link Source#INFERRED}, never presented as Android's confirmed route.
 *
 * Pure Java on purpose (device types are plain ints, see {@code AudioDeviceInfo.TYPE_*}), so it is unit-tested.
 */
public final class RouteDecision {
    private RouteDecision() {}

    public static final String SPEAKER = "speaker";
    public static final String WIRED = "wired";
    public static final String BLUETOOTH = "bluetooth";
    public static final String USB = "usb";

    public enum Source {
        ANDROID_SELECTED("Selected by Android"),
        INFERRED("Inferred by Mixtape"),
        ASSUMED("Assumed (no output reported)");

        public final String label;

        Source(String label) {
            this.label = label;
        }
    }

    public static final class Route {
        /** One of {@link #SPEAKER}, {@link #WIRED}, {@link #BLUETOOTH}, {@link #USB}. */
        public final String kind;
        public final Source source;
        /** The AudioDeviceInfo type of the device that decided it, or -1. */
        public final int activeType;

        Route(String kind, Source source, int activeType) {
            this.kind = kind;
            this.source = source;
            this.activeType = activeType;
        }
    }

    /** Maps an {@code AudioDeviceInfo.TYPE_*} value to a kind key, or null for outputs we keep no profile for (HDMI, ...). */
    public static String kindOf(int type) {
        switch (type) {
            case 11: case 12: case 22: // USB_DEVICE, USB_ACCESSORY, USB_HEADSET
                return USB;
            case 3: case 4: case 5: case 6: case 19: // WIRED_HEADSET, WIRED_HEADPHONES, LINE_ANALOG, LINE_DIGITAL, AUX_LINE
                return WIRED;
            case 7: case 8: case 23: case 26: case 27: case 30: // BT_SCO, BT_A2DP, HEARING_AID, BLE_HEADSET, BLE_SPEAKER, BLE_BROADCAST
                return BLUETOOTH;
            case 1: case 2: case 24: // BUILTIN_EARPIECE, BUILTIN_SPEAKER, BUILTIN_SPEAKER_SAFE
                return SPEAKER;
            default:
                return null;
        }
    }

    private static int priority(String kind) {
        switch (kind) {
            case USB: return 4;
            case WIRED: return 3;
            case BLUETOOTH: return 2;
            default: return 1;
        }
    }

    /**
     * @param androidReportsRoute  true on Android 13+, where {@code getAudioDevicesForAttributes} exists
     * @param androidSelectedTypes the types Android says media would use now (may be null / empty)
     * @param connectedTypes       the types of every connected output device
     */
    public static Route decide(boolean androidReportsRoute, int[] androidSelectedTypes, int[] connectedTypes) {
        if (androidReportsRoute && androidSelectedTypes != null) {
            for (int t : androidSelectedTypes) {
                String k = kindOf(t);
                if (k != null) return new Route(k, Source.ANDROID_SELECTED, t);
            }
        }
        String best = null;
        int bestType = -1;
        if (connectedTypes != null) {
            for (int t : connectedTypes) {
                String k = kindOf(t);
                if (k != null && (best == null || priority(k) > priority(best))) {
                    best = k;
                    bestType = t;
                }
            }
        }
        if (best != null) return new Route(best, Source.INFERRED, bestType);
        return new Route(SPEAKER, Source.ASSUMED, -1);
    }
}
