// Mixtape native DSP core: shared types.
//
// Threading vocabulary used across this directory:
//   * "audio thread"   - the single thread that calls Engine::prepare / reset / process
//                        (ExoPlayer's playback thread). Real-time rules apply to process().
//   * "control thread" - any other thread (UI, coroutines). May only call ParamMailbox::publish.
//
// Real-time rules for everything reachable from Engine::process():
//   no heap allocation, no locks, no syscalls, no exceptions, no JNI, no logging, bounded work.
#pragma once

#include <cstddef>
#include <cstdint>

#if !defined(__BYTE_ORDER__) || (__BYTE_ORDER__ != __ORDER_LITTLE_ENDIAN__)
#error "mixtape_dsp assumes a little-endian target (every Android ABI is)"
#endif

namespace mixtape::dsp {

/** Bumped whenever the JNI surface changes; Kotlin refuses to use a library with a different value. */
constexpr uint32_t kAbiVersion = 5;

/**
 * Which part of the signal chain an Engine instance is. Numeric values are part of the JNI ABI.
 *   kFull   gain -> EQ -> limiter in one engine (host tests, and a fallback).
 *   kFront  gain (ReplayGain + preamp) -> EQ / AutoEq. No limiter, no latency. Normally outputs float so the
 *           effects that follow have headroom above full scale.
 *   kFinal  the ONE limiter, last in the chain after every other effect. Fixed look-ahead latency, always on unless
 *           Pure Direct; normally reads float and writes the stream's original encoding.
 */
enum class Role : uint32_t { kFull = 0, kFront = 1, kFinal = 2 };
constexpr uint32_t kRoleCount = 3;

constexpr uint32_t kMaxChannels = 8;
/** Frames processed per internal block. Bounds the working set and the per-call latency of the stages. */
constexpr uint32_t kBlockFrames = 512;
constexpr uint32_t kMaxBands = 48;  // AutoEq (16) + custom (16) + 10-band preset, with headroom
/** Number of values nativeGetStats fills; the order is documented at Engine::readStats. */
constexpr uint32_t kStatCount = 12;
constexpr uint32_t kMinSampleRate = 8000;
constexpr uint32_t kMaxSampleRate = 768000;

/** Interleaved little-endian PCM layouts. Numeric values are part of the JNI ABI. */
enum class PcmEncoding : int32_t {
    kInvalid = 0,
    kPcm16 = 1,    // int16
    kPcm24 = 2,    // packed 3-byte int24
    kPcm32 = 3,    // int32
    kFloat32 = 4,  // IEEE float
};

constexpr uint32_t bytesPerSample(PcmEncoding e) noexcept {
    switch (e) {
        case PcmEncoding::kPcm16: return 2;
        case PcmEncoding::kPcm24: return 3;
        case PcmEncoding::kPcm32: return 4;
        case PcmEncoding::kFloat32: return 4;
        default: return 0;
    }
}

struct StreamFormat {
    uint32_t sampleRate = 0;
    uint32_t channels = 0;
    PcmEncoding encoding = PcmEncoding::kInvalid;

    constexpr bool valid() const noexcept {
        return sampleRate >= kMinSampleRate && sampleRate <= kMaxSampleRate && channels >= 1 &&
               channels <= kMaxChannels && bytesPerSample(encoding) != 0;
    }
    constexpr size_t frameBytes() const noexcept {
        return static_cast<size_t>(channels) * bytesPerSample(encoding);
    }
};

/** Non-owning planar view: ch[c][i] is frame i of channel c, in double precision, nominal range [-1, 1]. */
struct BlockView {
    double* ch[kMaxChannels] = {};
    uint32_t channels = 0;
    uint32_t frames = 0;
};

}  // namespace mixtape::dsp
