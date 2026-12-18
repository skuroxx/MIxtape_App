// Parameter block shared between control threads and the audio thread (see param_mailbox.h).
#pragma once

#include <cmath>
#include <type_traits>

#include "dsp_types.h"

namespace mixtape::dsp {

constexpr uint32_t kFlagDirect = 1u << 0;     // Pure Direct / bit-perfect: samples must not be touched
constexpr uint32_t kFlagEqEnabled = 1u << 1;  // run the parametric EQ (and keep the limiter engaged)
constexpr uint32_t kKnownFlags = kFlagDirect | kFlagEqEnabled;

/** Filter shapes. Numeric values are part of the JNI ABI (they match AutoEq's PK / LSC / HSC). */
enum class BandType : uint32_t { kPeaking = 0, kLowShelf = 1, kHighShelf = 2 };
constexpr uint32_t kBandTypeCount = 3;

/** One EQ band: peaking, or low / high shelf (RBJ cookbook, shelf slope set by Q). */
struct Band {
    float freqHz = 1000.f;
    float gainDb = 0.f;
    float q = 1.f;
    uint32_t type = static_cast<uint32_t>(BandType::kPeaking);
};

/**
 * Plain-old-data on purpose: it is copied word-by-word through the lock-free mailbox.
 * Do not add pointers, std:: containers or non-trivial members.
 */
struct Params {
    uint32_t flags = 0;
    float gainDb = 0.f;  // preamp + loudness normalisation, summed by the caller
    uint32_t bandCount = 0;
    uint32_t reserved = 0;
    Band bands[kMaxBands];
};

static_assert(std::is_trivially_copyable_v<Params>, "Params travels through the lock-free mailbox");
static_assert(sizeof(Params) % sizeof(uint32_t) == 0, "Params must be a whole number of 32-bit words");

namespace detail {
inline float finiteOr(float v, float fallback) noexcept { return std::isfinite(v) ? v : fallback; }
inline float clampf(float v, float lo, float hi) noexcept { return v < lo ? lo : (v > hi ? hi : v); }
}  // namespace detail

/**
 * Forces every field into a range the stages are numerically safe for. Run on the control side, before
 * publishing, so the audio thread never sees a NaN gain or an unstable filter.
 */
inline void sanitize(Params& p) noexcept {
    using detail::clampf;
    using detail::finiteOr;
    p.flags &= kKnownFlags;
    p.reserved = 0;
    p.gainDb = clampf(finiteOr(p.gainDb, 0.f), -60.f, 30.f);
    if (p.bandCount > kMaxBands) p.bandCount = kMaxBands;
    for (uint32_t i = 0; i < kMaxBands; ++i) {
        Band& b = p.bands[i];
        if (i >= p.bandCount) {
            b = Band{};
            continue;
        }
        const bool ok = std::isfinite(b.freqHz) && std::isfinite(b.gainDb) && std::isfinite(b.q) &&
                        b.type < kBandTypeCount;
        b.freqHz = clampf(finiteOr(b.freqHz, 1000.f), 10.f, 40000.f);
        b.gainDb = ok ? clampf(b.gainDb, -24.f, 24.f) : 0.f;  // an invalid band is disabled, not guessed at
        b.q = clampf(finiteOr(b.q, 1.f), 0.1f, 20.f);
        if (b.type >= kBandTypeCount) b.type = static_cast<uint32_t>(BandType::kPeaking);
    }
}

}  // namespace mixtape::dsp
