package com.example.audio.eq

import com.example.audio.autoeq.AutoEqParser
import com.example.audio.autoeq.AutoEqProfile
import com.example.audio.autoeq.KvCodec
import com.example.data.model.UserSettings

/** The kinds of audio output Mixtape keeps separate EQ settings for. */
enum class OutputKind(val key: String, val label: String) {
    SPEAKER("speaker", "Phone speaker"),
    WIRED("wired", "Wired headphones"),
    BLUETOOTH("bluetooth", "Bluetooth"),
    USB("usb", "USB DAC");

    companion object {
        fun fromKey(key: String?): OutputKind = values().firstOrNull { it.key == key } ?: SPEAKER
    }
}

/** One complete EQ setup, as stored in the settings (all text, so it survives restarts and works offline). */
data class EqProfile(
    val eqEnabled: Boolean = false,
    val eqPreset: String = "Acoustic Neutral",
    val preampDb: Float = 0f,
    val autoEqEnabled: Boolean = false,
    val autoEqName: String = "",
    /** Catalogue path of the AutoEq entry (lets the graph find its measurement); empty for imported profiles. */
    val autoEqPath: String = "",
    /** The AutoEq profile as ParametricEQ.txt text; empty = none. */
    val autoEqProfile: String = "",
    /** 0..100 */
    val autoEqStrength: Int = 100,
    val customEnabled: Boolean = false,
    /** The user's own parametric bands as ParametricEQ.txt text; empty = none. */
    val customEq: String = ""
) {
    /** Parses the stored texts into what the audio engine needs. Never throws; bad text simply means "off". */
    fun resolve(): ResolvedEq = ResolvedEq(
        eqEnabled = eqEnabled,
        eqPreset = eqPreset,
        preampDb = preampDb,
        autoEq = if (autoEqEnabled && autoEqProfile.isNotBlank()) AutoEqParser.parse(com.example.audio.autoeq.AutoEqTuning.strip(autoEqProfile), autoEqName).profile
            ?.let { com.example.audio.autoeq.AutoEqTuning.read(autoEqProfile).applyTo(it) } else null,
        autoEqStrength = autoEqStrength.coerceIn(0, 100) / 100f,
        custom = if (customEnabled && customEq.isNotBlank()) AutoEqParser.parse(customEq, "Custom").profile else null
    )

    internal fun toMap(prefix: String): Map<String, String> = mapOf(
        "$prefix.eqEnabled" to eqEnabled.toString(),
        "$prefix.eqPreset" to eqPreset,
        "$prefix.preampDb" to preampDb.toString(),
        "$prefix.autoEqEnabled" to autoEqEnabled.toString(),
        "$prefix.autoEqName" to autoEqName,
        "$prefix.autoEqPath" to autoEqPath,
        "$prefix.autoEqProfile" to autoEqProfile,
        "$prefix.autoEqStrength" to autoEqStrength.toString(),
        "$prefix.customEnabled" to customEnabled.toString(),
        "$prefix.customEq" to customEq
    )

    companion object {
        /** Null when the map holds nothing for [prefix]. Missing fields fall back to the defaults. */
        internal fun fromMap(prefix: String, m: Map<String, String>): EqProfile? {
            if (m.keys.none { it.startsWith("$prefix.") }) return null
            val d = EqProfile()
            return EqProfile(
                eqEnabled = m["$prefix.eqEnabled"]?.toBooleanStrictOrNull() ?: d.eqEnabled,
                eqPreset = m["$prefix.eqPreset"] ?: d.eqPreset,
                preampDb = m["$prefix.preampDb"]?.toFloatOrNull()?.takeIf { it.isFinite() } ?: d.preampDb,
                autoEqEnabled = m["$prefix.autoEqEnabled"]?.toBooleanStrictOrNull() ?: d.autoEqEnabled,
                autoEqName = m["$prefix.autoEqName"] ?: d.autoEqName,
                autoEqPath = m["$prefix.autoEqPath"] ?: d.autoEqPath,
                autoEqProfile = m["$prefix.autoEqProfile"] ?: d.autoEqProfile,
                autoEqStrength = (m["$prefix.autoEqStrength"]?.toIntOrNull() ?: d.autoEqStrength).coerceIn(0, 100),
                customEnabled = m["$prefix.customEnabled"]?.toBooleanStrictOrNull() ?: d.customEnabled,
                customEq = m["$prefix.customEq"] ?: d.customEq
            )
        }
    }
}

/** An [EqProfile] with its texts parsed; this is what the audio engine publisher and the graph consume. */
data class ResolvedEq(
    val eqEnabled: Boolean = false,
    val eqPreset: String = "Acoustic Neutral",
    val preampDb: Float = 0f,
    val autoEq: AutoEqProfile? = null,
    val autoEqStrength: Float = 1f,
    val custom: AutoEqProfile? = null
)

/** Which profile applies to which output. */
data class EqRouting(
    val default: ResolvedEq = ResolvedEq(),
    val devices: Map<OutputKind, ResolvedEq> = emptyMap(),
    /** True: follow the detected output. False: always use [manual] (the fallback when detection is wrong or unwanted). */
    val autoSwitch: Boolean = true,
    val manual: OutputKind = OutputKind.SPEAKER,
    /** A per-song EQ preset overrides the profile's preset (and switches the EQ on) for that song. */
    val songPreset: String? = null
) {
    fun activeKind(detected: OutputKind): OutputKind = if (autoSwitch) detected else manual

    fun resolve(detected: OutputKind): ResolvedEq {
        val base = devices[activeKind(detected)] ?: default
        return if (songPreset != null) base.copy(eqEnabled = true, eqPreset = songPreset) else base
    }
}

// ----------------------------------------------------------------------------- UserSettings <-> profiles
// The "All outputs" profile lives in the original settings fields (so nothing else in the app had to change);
// per-output overrides live in one encoded string.

fun UserSettings.defaultEqProfile(): EqProfile = EqProfile(
    eqEnabled = equalizerEnabled, eqPreset = equalizerPreset, preampDb = soundPreampDb,
    autoEqEnabled = autoEqEnabled, autoEqName = autoEqName, autoEqPath = autoEqPath, autoEqProfile = autoEqProfile,
    autoEqStrength = autoEqStrength, customEnabled = customEqEnabled, customEq = customEq
)

fun UserSettings.withDefaultEqProfile(p: EqProfile): UserSettings = copy(
    equalizerEnabled = p.eqEnabled, equalizerPreset = p.eqPreset, soundPreampDb = p.preampDb,
    autoEqEnabled = p.autoEqEnabled, autoEqName = p.autoEqName, autoEqPath = p.autoEqPath, autoEqProfile = p.autoEqProfile,
    autoEqStrength = p.autoEqStrength, customEqEnabled = p.customEnabled, customEq = p.customEq
)

fun UserSettings.deviceEqProfiles(): Map<OutputKind, EqProfile> {
    val m = KvCodec.decode(eqDeviceProfiles)
    val out = LinkedHashMap<OutputKind, EqProfile>()
    for (k in OutputKind.values()) EqProfile.fromMap(k.key, m)?.let { out[k] = it }
    return out
}

/** [p] == null removes that output's override, so it follows the "All outputs" profile again. */
fun UserSettings.withDeviceEqProfile(kind: OutputKind, p: EqProfile?): UserSettings {
    val updated = LinkedHashMap(deviceEqProfiles())
    if (p == null) updated.remove(kind) else updated[kind] = p
    return copy(eqDeviceProfiles = encodeProfiles(updated))
}

/** The profile being edited for [slot]; null = "All outputs". An output without an override shows the shared one. */
fun UserSettings.eqProfileFor(slot: OutputKind?): EqProfile =
    if (slot == null) defaultEqProfile() else deviceEqProfiles()[slot] ?: defaultEqProfile()

fun UserSettings.archivedDeviceEqProfiles(): Map<OutputKind, EqProfile> {
    val m = KvCodec.decode(eqDeviceArchive)
    val out = LinkedHashMap<OutputKind, EqProfile>()
    for (k in OutputKind.values()) EqProfile.fromMap(k.key, m)?.let { out[k] = it }
    return out
}

/** Canonical encoding (always in OutputKind order), so equal profile sets always produce equal strings. */
private fun encodeProfiles(map: Map<OutputKind, EqProfile>): String {
    val flat = LinkedHashMap<String, String>()
    for (k in OutputKind.values()) map[k]?.let { flat.putAll(it.toMap(k.key)) }
    return KvCodec.encode(flat)
}

/**
 * "Use shared settings" for [kind]: the output stops using its own profile, but the profile is MOVED to the archive,
 * never deleted, so it can be restored. The shared profile and every other output's profile are untouched.
 */
fun UserSettings.withDeviceEqProfileArchived(kind: OutputKind): UserSettings {
    val current = deviceEqProfiles()
    val profile = current[kind] ?: return this
    val archive = LinkedHashMap(archivedDeviceEqProfiles())
    archive[kind] = profile
    return copy(eqDeviceProfiles = encodeProfiles(current - kind), eqDeviceArchive = encodeProfiles(archive))
}

/** Undo of [withDeviceEqProfileArchived]. A profile the output has again meanwhile is kept, not overwritten. */
fun UserSettings.withDeviceEqProfileRestored(kind: OutputKind): UserSettings {
    val archive = archivedDeviceEqProfiles()
    val profile = archive[kind] ?: return this
    if (deviceEqProfiles().containsKey(kind)) return this
    return copy(
        eqDeviceProfiles = encodeProfiles(deviceEqProfiles() + (kind to profile)),
        eqDeviceArchive = encodeProfiles(archive - kind)
    )
}

fun UserSettings.withEqProfile(slot: OutputKind?, p: EqProfile): UserSettings =
    if (slot == null) withDefaultEqProfile(p) else withDeviceEqProfile(slot, p)

fun UserSettings.eqRouting(songPreset: String?): EqRouting = EqRouting(
    default = defaultEqProfile().resolve(),
    devices = deviceEqProfiles().mapValues { it.value.resolve() },
    autoSwitch = eqAutoSwitch,
    manual = OutputKind.fromKey(eqManualOutput),
    songPreset = songPreset
)
