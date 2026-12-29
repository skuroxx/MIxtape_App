// PCM I/O: interleaved little-endian PCM (16/24/32-bit int, float32) <-> planar double.
//
// Properties the tests pin down:
//   * int -> double -> int is bit-exact for every representable value (double has 53 mantissa bits).
//   * Reads use memcpy (no unaligned-access UB); 24-bit is sign-extended without signed shifts.
//   * Non-finite float input is mapped to 0 on the way in, so a decoder glitch can never poison IIR state.
//   * Writes saturate and round half away from zero; NaN maps to 0. No libm calls, no FP-environment changes.
#pragma once

#include <cmath>
#include <cstring>

#include "dsp_types.h"

namespace mixtape::dsp::pcm {

template <PcmEncoding E> inline double readSample(const uint8_t* p) noexcept;
template <PcmEncoding E> inline void writeSample(uint8_t* p, double v) noexcept;

template <> inline double readSample<PcmEncoding::kPcm16>(const uint8_t* p) noexcept {
    int16_t v;
    std::memcpy(&v, p, sizeof(v));
    return static_cast<double>(v) * (1.0 / 32768.0);
}
template <> inline double readSample<PcmEncoding::kPcm24>(const uint8_t* p) noexcept {
    const uint32_t u = static_cast<uint32_t>(p[0]) | (static_cast<uint32_t>(p[1]) << 8) |
                       (static_cast<uint32_t>(p[2]) << 16);
    const int32_t v = static_cast<int32_t>((u ^ 0x800000u) - 0x800000u);  // sign-extend 24 -> 32
    return static_cast<double>(v) * (1.0 / 8388608.0);
}
template <> inline double readSample<PcmEncoding::kPcm32>(const uint8_t* p) noexcept {
    int32_t v;
    std::memcpy(&v, p, sizeof(v));
    return static_cast<double>(v) * (1.0 / 2147483648.0);
}
template <> inline double readSample<PcmEncoding::kFloat32>(const uint8_t* p) noexcept {
    float f;
    std::memcpy(&f, p, sizeof(f));
    const double d = static_cast<double>(f);
    return std::isfinite(d) ? d : 0.0;
}

/** Scale, saturate to [lo, hi], round half away from zero. NaN -> 0. */
inline int32_t quantize(double v, double scale, double lo, double hi) noexcept {
    const double s = v * scale;
    if (s != s) return 0;
    if (s >= hi) return static_cast<int32_t>(hi);
    if (s <= lo) return static_cast<int32_t>(lo);
    return static_cast<int32_t>(s >= 0.0 ? s + 0.5 : s - 0.5);
}

template <> inline void writeSample<PcmEncoding::kPcm16>(uint8_t* p, double v) noexcept {
    const int16_t s = static_cast<int16_t>(quantize(v, 32768.0, -32768.0, 32767.0));
    std::memcpy(p, &s, sizeof(s));
}
template <> inline void writeSample<PcmEncoding::kPcm24>(uint8_t* p, double v) noexcept {
    const uint32_t u = static_cast<uint32_t>(quantize(v, 8388608.0, -8388608.0, 8388607.0));
    p[0] = static_cast<uint8_t>(u & 0xFFu);
    p[1] = static_cast<uint8_t>((u >> 8) & 0xFFu);
    p[2] = static_cast<uint8_t>((u >> 16) & 0xFFu);
}
template <> inline void writeSample<PcmEncoding::kPcm32>(uint8_t* p, double v) noexcept {
    const int32_t s = quantize(v, 2147483648.0, -2147483648.0, 2147483647.0);
    std::memcpy(p, &s, sizeof(s));
}
template <> inline void writeSample<PcmEncoding::kFloat32>(uint8_t* p, double v) noexcept {
    const float f = static_cast<float>(v);
    std::memcpy(p, &f, sizeof(f));
}

template <PcmEncoding E>
inline void toPlanarT(const uint8_t* src, const BlockView& dst) noexcept {
    constexpr size_t kBps = bytesPerSample(E);
    const uint32_t channels = dst.channels;
    for (uint32_t i = 0; i < dst.frames; ++i) {
        for (uint32_t c = 0; c < channels; ++c) {
            dst.ch[c][i] = readSample<E>(src);
            src += kBps;
        }
    }
}

template <PcmEncoding E>
inline void fromPlanarT(const BlockView& src, uint8_t* dst) noexcept {
    constexpr size_t kBps = bytesPerSample(E);
    const uint32_t channels = src.channels;
    for (uint32_t i = 0; i < src.frames; ++i) {
        for (uint32_t c = 0; c < channels; ++c) {
            writeSample<E>(dst, src.ch[c][i]);
            dst += kBps;
        }
    }
}

/** De-interleave [dst.frames] frames from [src] into [dst]. */
inline void toPlanar(PcmEncoding e, const uint8_t* src, const BlockView& dst) noexcept {
    switch (e) {
        case PcmEncoding::kPcm16: toPlanarT<PcmEncoding::kPcm16>(src, dst); break;
        case PcmEncoding::kPcm24: toPlanarT<PcmEncoding::kPcm24>(src, dst); break;
        case PcmEncoding::kPcm32: toPlanarT<PcmEncoding::kPcm32>(src, dst); break;
        case PcmEncoding::kFloat32: toPlanarT<PcmEncoding::kFloat32>(src, dst); break;
        default: break;
    }
}

/** Interleave [src.frames] frames from [src] into [dst]. */
inline void fromPlanar(PcmEncoding e, const BlockView& src, uint8_t* dst) noexcept {
    switch (e) {
        case PcmEncoding::kPcm16: fromPlanarT<PcmEncoding::kPcm16>(src, dst); break;
        case PcmEncoding::kPcm24: fromPlanarT<PcmEncoding::kPcm24>(src, dst); break;
        case PcmEncoding::kPcm32: fromPlanarT<PcmEncoding::kPcm32>(src, dst); break;
        case PcmEncoding::kFloat32: fromPlanarT<PcmEncoding::kFloat32>(src, dst); break;
        default: break;
    }
}

/** Uniform value in [0, 1) from a xorshift32 state (which must not be 0). */
inline double uniform(uint32_t& state) noexcept {
    state ^= state << 13;
    state ^= state >> 17;
    state ^= state << 5;
    return static_cast<double>(state) * (1.0 / 4294967296.0);
}

/**
 * 16-bit output with TPDF dither (+-1 LSB), so processed audio does not pick up rounding distortion in quiet passages.
 * A sample that already is an exact 16-bit value (silence, untouched audio) is written as is.
 */
inline void fromPlanarDither16(const BlockView& src, uint8_t* dst, uint32_t& state) noexcept {
    for (uint32_t i = 0; i < src.frames; ++i) {
        for (uint32_t c = 0; c < src.channels; ++c) {
            double s = src.ch[c][i] * 32768.0;
            if (s > -32768.0 && s < 32767.0 && s != static_cast<double>(static_cast<int32_t>(s))) {
                const double a = uniform(state);
                s += a - uniform(state);
            }
            writeSample<PcmEncoding::kPcm16>(dst, s * (1.0 / 32768.0));
            dst += 2;
        }
    }
}

}  // namespace mixtape::dsp::pcm
