// DSP stages. All methods are noexcept and allocation-free; state is fixed-size and lives inside the object.
// setParams() / process() / reset() are audio-thread calls. prepare() is also made from the audio thread but
// only at (re)configuration time.
#pragma once

#include <atomic>
#include <cmath>

#include "dsp_types.h"
#include "params.h"

namespace mixtape::dsp {

class Stage {
public:
    virtual ~Stage() = default;
    virtual void prepare(const StreamFormat& fmt) noexcept = 0;
    /** Clear all history (seek / flush / cold start). Gains snap to their targets. */
    virtual void reset() noexcept = 0;
    virtual void setParams(const Params& p) noexcept = 0;
    virtual void process(const BlockView& block) noexcept = 0;
};

/** Cascade of peaking biquads (RBJ cookbook), transposed direct form II, double precision. */
class ParametricEq final : public Stage {
public:
    void prepare(const StreamFormat& fmt) noexcept override;
    void reset() noexcept override;
    void setParams(const Params& p) noexcept override;
    void process(const BlockView& block) noexcept override;
    /** Number of bands currently doing work (enabled, below Nyquist, not flat). */
    uint32_t activeBands() const noexcept {
        uint32_t n = 0;
        for (const Coef& c : coef_) n += c.on ? 1u : 0u;
        return n;
    }

private:
    struct Coef {
        double b0 = 1, b1 = 0, b2 = 0, a1 = 0, a2 = 0;
        bool on = false;
    };
    static Coef design(BandType type, double freqHz, double gainDb, double q, double sampleRate) noexcept;
    // Slot-stable: band i always owns slot i, so toggling one band never shifts another band's history.
    Coef coef_[kMaxBands];
    double z1_[kMaxBands][kMaxChannels] = {};
    double z2_[kMaxBands][kMaxChannels] = {};
    uint32_t sampleRate_ = 0;
};

/** Linear gain with a short ramp, so level changes do not click. */
class Gain final : public Stage {
public:
    void prepare(const StreamFormat& fmt) noexcept override;
    void reset() noexcept override;
    void setParams(const Params& p) noexcept override;
    void process(const BlockView& block) noexcept override;

private:
    double target_ = 1.0;
    double current_ = 1.0;
    double step_ = 0.0;
    uint32_t remaining_ = 0;
    uint32_t rampFrames_ = 1;
};

/**
 * Look-ahead peak limiter, channel-linked, programme-dependent release.
 *
 * Detection   One linked peak per frame (max |x| over all channels), so a loud left channel pulls the right one
 *             down by the same amount and the stereo image never shifts.
 * Look-ahead  The audio is delayed by kLookaheadSeconds (4 ms). The gain needed for each frame is known that long
 *             before the frame is heard, so it is reached by a smooth ramp that arrives exactly on the peak instead
 *             of being slammed down on it. Construction: sliding minimum of the required gain over the look-ahead
 *             window, then a moving average of the same length. A moving average of a window-minimum can never be
 *             above the requirement of any sample it covers, so |output| <= kCeiling holds by construction, and the
 *             gain moves by at most (1 - requirement) / (lookahead + 1) per frame.
 * Release     The recovery after the window passes is an exponential whose speed depends on the programme: a short
 *             time constant (kFastReleaseSeconds) after isolated transients such as a kick, so the track is back at
 *             full level within a few tens of ms, easing to kSlowReleaseSeconds (never slower than the 120 ms it
 *             replaces) while the limiter has been working most of the recent past (dense choruses, sustained
 *             bass), where fast recovery would modulate the gain at the bass frequency. The release can only slow
 *             the recovery down, never raise the gain above what the look-ahead allows.
 * Metering    Gain reduction in dB is measured on the gain actually applied (see Meter).
 *
 * True peak   While the signal is being boosted (positive gain or EQ band) the detector also reads the waveform BETWEEN
 *             samples (4x interpolation), which is what a DAC or lossy Bluetooth codec reconstructs and can clip on.
 *             The reading for an interval arrives kDetectorDelay frames late, so the moving average is then that
 *             much shorter than the minimum window: every frame's gain still honours it, and latency is unchanged.
 *             Untouched audio is detected on sample peaks only, so it stays bit-exact.
 *
 * Latency: lookaheadFrames() frames. The Engine accounts for it (priming, drain); see engine.h.
 */
class PeakLimiter final : public Stage {
public:
    static constexpr double kCeiling = 0.98;
    static constexpr double kLookaheadSeconds = 0.004;
    static constexpr uint32_t kMaxLookahead = 3072;  // 4 ms at kMaxSampleRate
    static constexpr double kFastReleaseSeconds = 0.025;
    static constexpr double kSlowReleaseSeconds = 0.100;
    // "How busy has the limiter been": a one-pole average of "gain reduction was needed", slow to rise (so a
    // single kick does not count as sustained) and slower to fall.
    static constexpr double kBusyRiseSeconds = 0.150;
    static constexpr double kBusyFallSeconds = 0.300;
    static constexpr double kBusyLow = 0.12;   // at or below: fast release
    static constexpr double kBusyHigh = 0.55;  // at or above: slow release
    static_assert(kLookaheadSeconds * kMaxSampleRate <= kMaxLookahead, "look-ahead buffer too small");

    /** Gain-reduction readings, all in dB, all >= 0 (0 = untouched). */
    struct Meter {
        double nowDb = 0.0;      // gain being applied at the end of the last block
        double blockPeakDb = 0.0;  // deepest reduction inside the last block
        double peakDb = 0.0;     // deepest reduction since reset()
        double holdDb = 0.0;     // deepest reduction over roughly the last 1-2 s (for a meter that falls back)
        uint64_t engagedFrames = 0;  // frames whose applied gain was below ~0.01 dB of reduction
        uint64_t totalFrames = 0;
    };

    void prepare(const StreamFormat& fmt) noexcept override;
    void reset() noexcept override;
    void setParams(const Params& p) noexcept override {
        // Only a change that can RAISE the level counts: an equalizer that is on but flat leaves audio as it was.
        bool boosted = p.gainDb >= 0.05f;
        if ((p.flags & kFlagEqEnabled) != 0)
            for (uint32_t i = 0; i < p.bandCount; ++i) boosted = boosted || p.bands[i].gainDb >= 0.05f;
        truePeak_ = (p.flags & kFlagDirect) == 0 && boosted;
        resizeAverage();
    }
    void process(const BlockView& block) noexcept override;

    static constexpr uint32_t kTaps = 12;
    static constexpr uint32_t kPhases = 3;  // 1/4, 1/2, 3/4 between two samples
    static constexpr uint32_t kDetectorDelay = kTaps / 2;

    uint32_t lookaheadFrames() const noexcept { return lookahead_; }
    const Meter& meter() const noexcept { return meter_; }
    /** Samples that the final safety clamp had to cut by more than 1e-9. Stays 0 unless the maths is broken. */
    uint64_t safetyClamps() const noexcept { return safetyClamps_; }
    /** Thread-safe readouts for diagnostics (any thread), in thousandths of a dB. */
    uint32_t grNowMilliDb() const noexcept { return grNowMilli_.load(std::memory_order_relaxed); }
    uint32_t grHoldMilliDb() const noexcept { return grHoldMilli_.load(std::memory_order_relaxed); }

private:
    void resizeAverage() noexcept;

    uint32_t lookahead_ = 1;  // L: audio delay in frames
    uint32_t window_ = 2;     // W = L + 1
    uint32_t channels_ = 0;
    uint32_t sampleRate_ = 0;

    // Delayed audio (ring of L frames per channel).
    double audio_[kMaxChannels][kMaxLookahead];
    uint32_t audioPos_ = 0;
    // Sliding minimum of the required gain over the last W frames (monotonic deque, ring of W entries).
    double dqValue_[kMaxLookahead + 1];
    uint64_t dqIndex_[kMaxLookahead + 1];
    uint32_t dqHead_ = 0, dqCount_ = 0;
    // True-peak detector: the last kTaps input samples per channel, stored twice so a read never wraps.
    bool truePeak_ = false;
    double history_[kMaxChannels][2 * kTaps] = {};
    uint32_t historyPos_ = 0;
    double phase_[kPhases][kTaps] = {};

    // Moving average of that minimum: length A = W, or W - kDetectorDelay while reading true peaks.
    uint32_t average_ = 1;
    double avgRing_[kMaxLookahead + 1];
    uint32_t avgPos_ = 0;
    double avgSum_ = 0.0;
    uint64_t frame_ = 0;

    // Release / programme dependence.
    double gain_ = 1.0;  // gain applied to the most recent output frame
    double busy_ = 0.0;
    double fastCoef_ = 0.0, slowCoef_ = 0.0, busyRiseCoef_ = 0.0, busyFallCoef_ = 0.0;

    // Metering.
    Meter meter_{};
    uint32_t holdFrames_ = 1, holdCount_ = 0;
    double holdCurrent_ = 0.0, holdPrevious_ = 0.0;
    uint64_t safetyClamps_ = 0;
    std::atomic<uint32_t> grNowMilli_{0}, grHoldMilli_{0};
};

}  // namespace mixtape::dsp
