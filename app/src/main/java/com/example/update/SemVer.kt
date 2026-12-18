package com.example.update

/**
 * Semantic version parser and comparator for release tags (e.g. `v1.5.0`, `1.5.1`, `v1.6.0-beta.1`).
 * Pre-release tags (any `-suffix`) are parsed with [isStable] = `false` so Stable-channel checks never
 * notify or prompt for beta/RC builds.
 */
data class SemVer(
    val major: Int,
    val minor: Int,
    val patch: Int,
    val preRelease: String? = null
) : Comparable<SemVer> {

    val isStable: Boolean get() = preRelease.isNullOrBlank()

    fun normalized(): String = buildString {
        append(major).append('.').append(minor).append('.').append(patch)
        if (!preRelease.isNullOrBlank()) append('-').append(preRelease)
    }

    override fun compareTo(other: SemVer): Int {
        if (major != other.major) return major.compareTo(other.major)
        if (minor != other.minor) return minor.compareTo(other.minor)
        if (patch != other.patch) return patch.compareTo(other.patch)
        if (isStable && !other.isStable) return 1
        if (!isStable && other.isStable) return -1
        return (preRelease ?: "").compareTo(other.preRelease ?: "", ignoreCase = true)
    }

    companion object {
        private val regex = Regex("""^[vV]?(\d+)(?:\.(\d+))?(?:\.(\d+))?(?:\+\S+)?(?:-([0-9A-Za-z.\-]+))?$""")

        fun parse(raw: String?): SemVer? {
            val cleaned = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
            // Strip build metadata (+123) before optional pre-release suffix (-beta.1) if ordered differently.
            val withoutBuild = cleaned.substringBefore('+')
            val m = regex.matchEntire(withoutBuild) ?: return null
            val maj = m.groupValues[1].toIntOrNull() ?: return null
            val min = m.groupValues[2].toIntOrNull() ?: 0
            val pat = m.groupValues[3].toIntOrNull() ?: 0
            val pre = m.groupValues[4].takeIf { it.isNotBlank() }
            return SemVer(maj, min, pat, pre)
        }

        /** True only when [candidateRaw] parses as a stable version strictly newer than [installedRaw]. */
        fun isNewerStable(candidateRaw: String?, installedRaw: String?): Boolean {
            val candidate = parse(candidateRaw) ?: return false
            if (!candidate.isStable) return false
            val installed = parse(installedRaw) ?: return false
            return candidate > installed
        }
    }
}
