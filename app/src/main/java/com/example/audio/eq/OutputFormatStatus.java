package com.example.audio.eq;

/**
 * What the 32-bit output setting really amounts to, kept in four separate facts so the UI never claims more than is
 * true:
 * <ol>
 * <li>what the user <b>requested</b> in settings,</li>
 * <li>whether Original quality <b>forces</b> it on temporarily (without changing the setting),</li>
 * <li>what the running player was <b>built with</b> (the choice is only read when the player is created),</li>
 * <li>the format of the audio track that is <b>actually</b> playing.</li>
 * </ol>
 * Only the last one can say that 32-bit float output is active.
 */
public final class OutputFormatStatus {
    /** Media3 / Android encoding constants (androidx.media3.common.C.ENCODING_*). */
    public static final int ENCODING_UNKNOWN = 0;
    public static final int ENCODING_PCM_16BIT = 2;
    public static final int ENCODING_PCM_FLOAT = 4;
    public static final int ENCODING_PCM_24BIT = 21;
    public static final int ENCODING_PCM_32BIT = 22;

    public final boolean requested;
    public final boolean forcedByOriginalQuality;
    /** What a player built right now would use: requested OR forced. */
    public final boolean desired;
    /** Null = no player has been built yet in this process. */
    public final Boolean playerBuiltWithFloat;
    public final int actualEncoding;
    /** True when the running player was built with a different choice than the one that is wanted now. */
    public final boolean restartNeeded;

    private OutputFormatStatus(boolean requested, boolean forced, boolean desired, Boolean built, int actual, boolean restart) {
        this.requested = requested;
        this.forcedByOriginalQuality = forced;
        this.desired = desired;
        this.playerBuiltWithFloat = built;
        this.actualEncoding = actual;
        this.restartNeeded = restart;
    }

    public static OutputFormatStatus of(boolean requested, boolean originalQuality, Boolean playerBuiltWithFloat, int actualEncoding) {
        boolean forced = originalQuality && !requested; // "forced" = on only because of Original quality
        boolean desired = requested || originalQuality;
        boolean restart = playerBuiltWithFloat != null && playerBuiltWithFloat != desired;
        return new OutputFormatStatus(requested, forced, desired, playerBuiltWithFloat, actualEncoding, restart);
    }

    /** True only when the audio track that is playing really is 32-bit float. */
    public boolean actualIsFloat() {
        return actualEncoding == ENCODING_PCM_FLOAT;
    }

    public static String encodingName(int encoding) {
        switch (encoding) {
            case ENCODING_PCM_16BIT: return "16-bit PCM";
            case ENCODING_PCM_24BIT: return "24-bit PCM";
            case ENCODING_PCM_32BIT: return "32-bit PCM (integer)";
            case ENCODING_PCM_FLOAT: return "32-bit float";
            case ENCODING_UNKNOWN: return "none yet";
            default: return "encoding " + encoding;
        }
    }

    public String requestedLine() {
        return "Requested in settings: " + (requested ? "on" : "off");
    }

    public String forcedLine() {
        if (forcedByOriginalQuality) return "Forced on by Original quality: yes (your setting is unchanged)";
        return "Forced on by Original quality: no";
    }

    public String playerLine() {
        if (playerBuiltWithFloat == null) return "Player: not started yet, 32-bit output " + (desired ? "will be used" : "will not be used");
        return "Player was started with 32-bit output: " + (playerBuiltWithFloat ? "yes" : "no");
    }

    public String actualLine() {
        if (actualEncoding == ENCODING_UNKNOWN) return "Active output now: no audio track yet";
        return "Active output now: " + encodingName(actualEncoding);
    }

    /** One honest sentence. "Active" appears only when the live audio track really is float. */
    public String headline() {
        if (restartNeeded) {
            return desired ? "Restart the app to switch to 32-bit output" : "Restart the app to leave 32-bit output";
        }
        if (!desired) {
            return actualIsFloat() ? "32-bit float output is active" : "Standard output";
        }
        if (actualIsFloat()) return "32-bit float output is active";
        if (actualEncoding == ENCODING_UNKNOWN) return "32-bit output is enabled; waiting for audio to start";
        String why = actualEncoding == ENCODING_PCM_16BIT
                ? ". This option only widens 24-bit, 32-bit and float sources; a 16-bit stream is passed on unchanged."
                : "";
        return "32-bit output is enabled, but the current stream is playing as " + encodingName(actualEncoding) + why;
    }
}
