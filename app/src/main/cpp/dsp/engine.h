// The shared audio-processing core: PCM in -> planar double blocks -> stages -> PCM out.
//
// Thread contract
//   audio thread  : prepare(), reset(), process()      (one thread at a time; ExoPlayer's playback thread)
//   control thread: ParamMailbox::publish()            (any thread, any time)
// process() is real-time safe: no allocation, locks, syscalls, exceptions or JNI. All memory is sized in prepare().
//
// Behaviour
//   * Bypass (Pure Direct, or EQ off and ~0 dB gain) is a byte-exact copy of the input, delayed by the same fixed
//     latency as the processed path (see below). Not one sample value is changed.
//   * Entering / leaving processing is a ~5 ms linear dry/wet cross-fade, so toggling the EQ never clicks. Dry and wet
//     are time-aligned (both are late by exactly the look-ahead), so the fade mixes two copies of the SAME instant of
//     audio: no comb filtering, no skipped or repeated samples, on any toggle.
//   * Input of any length is accepted; it is cut into kBlockFrames blocks internally. Results do not depend
//     on how the caller slices the stream.
//   * A trailing partial frame is copied through unchanged. Audio is never dropped.
//   * Latency: ONE fixed latency, latencyFrames() (the limiter's 4 ms look-ahead), in every state while prepared.
//     The processed path needs it so the limiter's gain can arrive before a peak; the bypass path is delayed by the
//     same amount (a byte ring buffer, so bypass stays bit-exact) so that the two can be mixed without misalignment.
//     A latency that changed with the toggle would force either a repeated / skipped 4 ms or a cross-fade between
//     two copies 4 ms apart, which is a comb filter.
//       - The first latencyFrames() frames after prepare() / reset() are silence (the delay line is empty).
//       - Entering processing from bypass first runs the chain hidden for one look-ahead (the output stays dry),
//         so the wet path is fully primed before the 5 ms cross-fade begins and the toggle never dips.
//       - At the end of a stream, drain() hands out the audio still inside the delay. Nothing is dropped.
#pragma once

#include <atomic>
#include <memory>
#include <new>

#include "dsp_types.h"
#include "param_mailbox.h"
#include "planar_buffer.h"
#include "stages.h"

namespace mixtape::dsp {

class Engine {
public:
    /** [mailbox] must outlive the engine; null means "default parameters forever" (bypass). */
    explicit Engine(const ParamMailbox* mailbox, Role role = Role::kFull) noexcept : mailbox_(mailbox), role_(role) {
        switch (role) {
            case Role::kFront: stages_[0] = &gain_; stages_[1] = &eq_; stageCount_ = 2; break;
            case Role::kFinal: stages_[0] = &limiter_; stageCount_ = 1; break;
            default: stages_[0] = &gain_; stages_[1] = &eq_; stages_[2] = &limiter_; stageCount_ = 3; break;
        }
    }
    Engine(const Engine&) = delete;
    Engine& operator=(const Engine&) = delete;

    /**
     * Allocates every buffer. Not real-time. False (engine left unprepared, passing audio through) on bad format / OOM.
     * [fmt] is the INPUT format. [outEncoding] is what process() writes (kInvalid = same as the input); channels and
     * sample rate never change. A front engine writes float, a final engine writes the stream's original encoding.
     */
    bool prepare(const StreamFormat& fmt, PcmEncoding outEncoding = PcmEncoding::kInvalid) noexcept;
    Role role() const noexcept { return role_; }
    /** Bytes process() writes for [inBytes] of input (whole frames; a partial frame only passes through when the encodings match). */
    size_t outputBytesFor(size_t inBytes) const noexcept {
        if (!prepared_) return inBytes;
        const size_t whole = inBytes / fmt_.frameBytes();
        return whole * outFrameBytes_ + (outEnc_ == fmt_.encoding ? inBytes - whole * fmt_.frameBytes() : 0);
    }
    /** Seek / flush: clears all history and snaps to the current parameters (no fade). */
    void reset() noexcept;

    /** Frames the output is late by: the limiter's look-ahead, in every state (bypass and processing alike). 0 if unprepared. */
    uint32_t latencyFrames() const noexcept { return prepared_ ? lookahead_ : 0; }
    /** OUTPUT bytes drain() will produce: audio still held in the delay (0 before any audio arrived, or after a drain). */
    size_t pendingBytes() const noexcept {
        return (prepared_ && fed_ && !drained_) ? static_cast<size_t>(lookahead_) * outFrameBytes_ : 0;
    }
    /**
     * End of stream: writes the audio still inside the look-ahead delay to [out] and returns the bytes written
     * (pendingBytes(), or 0 if [capacity] is too small). Call once, after the last process().
     */
    size_t drain(uint8_t* out, size_t capacity) noexcept;
    /** The limiter, for metering (gain reduction in dB) and tests. Audio thread, or any thread after it stopped. */
    const PeakLimiter& limiter() const noexcept { return limiter_; }

    /**
     * Processes [bytes] of interleaved PCM from [in] to [out]. Returns the bytes written: outputBytesFor(bytes), which
     * equals [bytes] unless the output encoding differs. In-place is allowed only when the encodings match.
     */
    size_t process(const uint8_t* in, uint8_t* out, size_t bytes) noexcept;

    bool prepared() const noexcept { return prepared_; }
    const StreamFormat& format() const noexcept { return fmt_; }
    /** Number of parameter snapshots applied so far (audio-thread / test use). */
    uint64_t paramUpdates() const noexcept { return paramUpdates_.load(std::memory_order_relaxed); }

    /**
     * Copies kStatCount diagnostics counters into [out] (any thread; relaxed atomics, never blocks the audio thread):
     *   0 frames in      1 frames bypassed (exact copy)   2 frames processed   3 parameter snapshots applied
     *   4 parameter reads that met a writer (retried next block)   5 blocks cross-fading
     *   6 current wet mix in per-mille   7 filters currently active   8 bytes passed through while unprepared
     *   9 limiter gain reduction now, thousandths of a dB   10 deepest limiter gain reduction over the last 1-2 s,
     *   thousandths of a dB   11 latency in frames (the look-ahead; constant while prepared)
     */
    void readStats(uint64_t* out) const noexcept;

private:
    void pollParams() noexcept;
    void applyParams() noexcept;
    void resetStages() noexcept;
    void processChunk(const uint8_t* in, uint8_t* out, uint32_t frames) noexcept;
    /** Pushes [frames] of [in] into the byte delay line; if [out] is non-null, writes the same number of frames delayed by lookahead_. */
    void delayDry(const uint8_t* in, uint8_t* out, uint32_t frames) noexcept;
    void clearDryDelay() noexcept;
    bool wantsProcessing(const Params& p) const noexcept;

    const ParamMailbox* mailbox_;
    StreamFormat fmt_{};
    bool prepared_ = false;

    PlanarBuffer wet_;
    PlanarBuffer dry_;

    // Signal flow: source -> gain (loudness normalisation + user preamp) -> EQ / AutoEq -> limiter -> output.
    // The gain comes first so the EQ sees the level the listener asked for, and the limiter (the only non-linear
    // stage) sees the final level of everything before it.
    ParametricEq eq_;
    Gain gain_;
    PeakLimiter limiter_;
    Stage* stages_[3] = {nullptr, nullptr, nullptr};  // this role's stages, in signal order
    uint32_t stageCount_ = 0;
    const Role role_;
    PcmEncoding outEnc_ = PcmEncoding::kInvalid;
    size_t outFrameBytes_ = 0;

    // Bypass / dry path: exact bytes, delayed by lookahead_ frames so it stays time-aligned with the wet path.
    uint32_t lookahead_ = 0;
    // Same allocation style as PlanarBuffer (aligned, nothrow): prepare() reports failure instead of throwing.
    struct RawFree { void operator()(uint8_t* p) const noexcept { ::operator delete(p, std::align_val_t{64}); } };
    using ByteBlock = std::unique_ptr<uint8_t, RawFree>;
    static ByteBlock allocBytes(size_t n) noexcept {
        return ByteBlock(static_cast<uint8_t*>(::operator new(n, std::align_val_t{64}, std::nothrow)));
    }
    ByteBlock dryRing_;     // lookahead_ (+1) frames of history
    ByteBlock dryScratch_;  // (lookahead_ + kBlockFrames) frames: history followed by the new block
    ByteBlock dryBytes_;    // kBlockFrames frames: the delayed block, to be blended with the wet path
    bool fed_ = false;                       // audio has arrived since prepare() / reset()
    Params params_{};
    uint32_t lastSeq_ = ParamMailbox::kNoSeq;
    // Single writer (the audio thread); relaxed atomics so any thread can read them for diagnostics.
    std::atomic<uint64_t> paramUpdates_{0};
    std::atomic<uint64_t> framesIn_{0}, framesBypassed_{0}, framesProcessed_{0}, paramMisses_{0}, fadeBlocks_{0},
        unpreparedBytes_{0};
    std::atomic<uint32_t> mixPermille_{0}, activeFilters_{0}, lookaheadFrames_{0};
    static void bump(std::atomic<uint64_t>& c, uint64_t n) noexcept { c.store(c.load(std::memory_order_relaxed) + n, std::memory_order_relaxed); }

    bool wantWet_ = false;  // parameters ask for processing
    bool warm_ = false;     // the wet chain has been fed since it was last cleared
    bool drained_ = false;  // drain() ran; nothing is pending until new audio arrives
    uint32_t primeFrames_ = 0;  // frames still to run hidden before the cross-fade into the wet path may start
    double mix_ = 0.0;      // 0 = dry (bypass), 1 = fully processed
    double fadeStep_ = 1.0;
    static constexpr uint32_t kDitherSeed = 0x9E3779B9u;  // any non-zero value
    uint32_t ditherState_ = kDitherSeed;
};

}  // namespace mixtape::dsp
