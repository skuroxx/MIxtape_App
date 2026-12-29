#include "stages.h"

#include <cmath>

namespace mixtape::dsp {

namespace {
constexpr double kPi = 3.14159265358979323846;

/**
 * IIR history decays towards zero during silence and would eventually enter the denormal range, which is
 * very slow on some ARM cores. Flushing tiny values (-400 dB re full scale) avoids that portably, without
 * touching the FPU control register. NaN / Inf (which fail both comparisons) are flushed too, so a numeric
 * accident can never latch the filter into a permanent bad state.
 */
inline double cleanState(double s) noexcept {
    const double a = std::fabs(s);
    return (a >= 1e-20 && a < 1e100) ? s : 0.0;
}
}  // namespace

// ------------------------------------------------------------------ ParametricEq

// RBJ "Audio EQ Cookbook" biquads, normalised so a0 == 1. Shelves use the Q form (alpha = sin(w0) / 2Q), which is
// what AutoEq's LSC / HSC filters and Equalizer APO use, so AutoEq profiles load exactly.
ParametricEq::Coef ParametricEq::design(BandType type, double freqHz, double gainDb, double q,
                                        double sampleRate) noexcept {
    const double a = std::pow(10.0, gainDb / 40.0);
    const double w0 = 2.0 * kPi * freqHz / sampleRate;
    const double cw = std::cos(w0);
    const double alpha = std::sin(w0) / (2.0 * q);
    double b0, b1, b2, a0, a1, a2;
    switch (type) {
        case BandType::kLowShelf: {
            const double beta = 2.0 * std::sqrt(a) * alpha;
            b0 = a * ((a + 1.0) - (a - 1.0) * cw + beta);
            b1 = 2.0 * a * ((a - 1.0) - (a + 1.0) * cw);
            b2 = a * ((a + 1.0) - (a - 1.0) * cw - beta);
            a0 = (a + 1.0) + (a - 1.0) * cw + beta;
            a1 = -2.0 * ((a - 1.0) + (a + 1.0) * cw);
            a2 = (a + 1.0) + (a - 1.0) * cw - beta;
            break;
        }
        case BandType::kHighShelf: {
            const double beta = 2.0 * std::sqrt(a) * alpha;
            b0 = a * ((a + 1.0) + (a - 1.0) * cw + beta);
            b1 = -2.0 * a * ((a - 1.0) + (a + 1.0) * cw);
            b2 = a * ((a + 1.0) + (a - 1.0) * cw - beta);
            a0 = (a + 1.0) - (a - 1.0) * cw + beta;
            a1 = 2.0 * ((a - 1.0) - (a + 1.0) * cw);
            a2 = (a + 1.0) - (a - 1.0) * cw - beta;
            break;
        }
        default: {  // peaking
            b0 = 1.0 + alpha * a;
            b1 = -2.0 * cw;
            b2 = 1.0 - alpha * a;
            a0 = 1.0 + alpha / a;
            a1 = -2.0 * cw;
            a2 = 1.0 - alpha / a;
            break;
        }
    }
    Coef k;
    k.b0 = b0 / a0;
    k.b1 = b1 / a0;
    k.b2 = b2 / a0;
    k.a1 = a1 / a0;
    k.a2 = a2 / a0;
    k.on = true;
    return k;
}

void ParametricEq::prepare(const StreamFormat& fmt) noexcept {
    sampleRate_ = fmt.sampleRate;
    for (auto& c : coef_) c = Coef{};
    reset();
}

void ParametricEq::reset() noexcept {
    for (uint32_t b = 0; b < kMaxBands; ++b)
        for (uint32_t c = 0; c < kMaxChannels; ++c) z1_[b][c] = z2_[b][c] = 0.0;
}

void ParametricEq::setParams(const Params& p) noexcept {
    const bool eq = (p.flags & kFlagEqEnabled) != 0 && (p.flags & kFlagDirect) == 0;
    for (uint32_t i = 0; i < kMaxBands; ++i) {
        Coef& k = coef_[i];
        const Band& band = p.bands[i];
        const bool on = eq && i < p.bandCount && sampleRate_ > 0 &&
                        static_cast<double>(band.freqHz) < sampleRate_ * 0.45 &&  // stay well below Nyquist
                        std::fabs(band.gainDb) >= 0.05f;                           // a flat band is a no-op
        if (!on) {
            k = Coef{};
            for (uint32_t c = 0; c < kMaxChannels; ++c) z1_[i][c] = z2_[i][c] = 0.0;
            continue;
        }
        k = design(static_cast<BandType>(band.type), band.freqHz, band.gainDb, band.q, sampleRate_);
    }
}

void ParametricEq::process(const BlockView& blk) noexcept {
    for (uint32_t b = 0; b < kMaxBands; ++b) {
        const Coef& k = coef_[b];
        if (!k.on) continue;
        for (uint32_t c = 0; c < blk.channels; ++c) {
            double* x = blk.ch[c];
            double s1 = z1_[b][c];
            double s2 = z2_[b][c];
            for (uint32_t i = 0; i < blk.frames; ++i) {
                const double in = x[i];
                const double y = k.b0 * in + s1;
                s1 = k.b1 * in - k.a1 * y + s2;
                s2 = k.b2 * in - k.a2 * y;
                x[i] = y;
            }
            z1_[b][c] = cleanState(s1);
            z2_[b][c] = cleanState(s2);
        }
    }
}

// ------------------------------------------------------------------ Gain

void Gain::prepare(const StreamFormat& fmt) noexcept {
    rampFrames_ = static_cast<uint32_t>(fmt.sampleRate * 0.010);  // 10 ms
    if (rampFrames_ < 1) rampFrames_ = 1;
    target_ = current_ = 1.0;
    remaining_ = 0;
    step_ = 0.0;
}

void Gain::reset() noexcept {
    current_ = target_;
    remaining_ = 0;
    step_ = 0.0;
}

void Gain::setParams(const Params& p) noexcept {
    double t = std::pow(10.0, static_cast<double>(p.gainDb) / 20.0);
    if (std::fabs(t - 1.0) < 1e-6) t = 1.0;
    if (t == target_) return;
    target_ = t;
    remaining_ = rampFrames_;
    step_ = (target_ - current_) / static_cast<double>(remaining_);
}

void Gain::process(const BlockView& blk) noexcept {
    uint32_t i = 0;
    while (remaining_ > 0 && i < blk.frames) {
        current_ += step_;
        if (--remaining_ == 0) current_ = target_;
        for (uint32_t c = 0; c < blk.channels; ++c) blk.ch[c][i] *= current_;
        ++i;
    }
    if (current_ == 1.0 || i >= blk.frames) return;
    for (uint32_t c = 0; c < blk.channels; ++c) {
        double* x = blk.ch[c];
        for (uint32_t j = i; j < blk.frames; ++j) x[j] *= current_;
    }
}

// ------------------------------------------------------------------ PeakLimiter

namespace {
inline double smoothingCoef(double seconds, double sampleRate) noexcept {
    return 1.0 - std::exp(-1.0 / (seconds * sampleRate));
}
inline uint32_t toMilliDb(double db) noexcept {
    const double m = db * 1000.0 + 0.5;
    return m <= 0.0 ? 0u : (m >= 4.0e9 ? 4000000000u : static_cast<uint32_t>(m));
}
}  // namespace

void PeakLimiter::prepare(const StreamFormat& fmt) noexcept {
    sampleRate_ = fmt.sampleRate;
    channels_ = fmt.channels;
    double l = std::floor(kLookaheadSeconds * fmt.sampleRate + 0.5);
    if (l < 1.0) l = 1.0;
    if (l > static_cast<double>(kMaxLookahead)) l = static_cast<double>(kMaxLookahead);
    lookahead_ = static_cast<uint32_t>(l);
    window_ = lookahead_ + 1;
    average_ = (truePeak_ && window_ > kDetectorDelay) ? window_ - kDetectorDelay : window_;
    // Hann-windowed sinc, each phase normalised to unity gain at DC.
    constexpr double kPi = 3.14159265358979323846;
    for (uint32_t ph = 0; ph < kPhases; ++ph) {
        const double centre = static_cast<double>(kDetectorDelay - 1) + (ph + 1) / 4.0;
        double sum = 0.0;
        for (uint32_t k = 0; k < kTaps; ++k) {
            const double t = static_cast<double>(k) - centre;
            const double window = 0.5 + 0.5 * std::cos(kPi * t / (kTaps / 2.0 + 0.5));
            phase_[ph][k] = std::sin(kPi * t) / (kPi * t) * window;
            sum += phase_[ph][k];
        }
        for (uint32_t k = 0; k < kTaps; ++k) phase_[ph][k] /= sum;
    }
    fastCoef_ = smoothingCoef(kFastReleaseSeconds, fmt.sampleRate);
    slowCoef_ = smoothingCoef(kSlowReleaseSeconds, fmt.sampleRate);
    busyRiseCoef_ = smoothingCoef(kBusyRiseSeconds, fmt.sampleRate);
    busyFallCoef_ = smoothingCoef(kBusyFallSeconds, fmt.sampleRate);
    holdFrames_ = fmt.sampleRate;  // one second per hold window
    reset();
}

void PeakLimiter::resizeAverage() noexcept {
    const uint32_t next = (truePeak_ && window_ > kDetectorDelay) ? window_ - kDetectorDelay : window_;
    if (next == average_) return;
    // Restart from the lowest value in the old ring: the gain can only go down, never past a pending peak.
    double low = 1.0;
    for (uint32_t i = 0; i < average_; ++i)
        if (avgRing_[i] < low) low = avgRing_[i];
    average_ = next;
    for (uint32_t i = 0; i < average_; ++i) avgRing_[i] = low;
    avgPos_ = 0;
    avgSum_ = low * static_cast<double>(average_);
}

void PeakLimiter::reset() noexcept {
    for (uint32_t c = 0; c < kMaxChannels; ++c)
        for (uint32_t i = 0; i < lookahead_; ++i) audio_[c][i] = 0.0;
    audioPos_ = 0;
    dqHead_ = dqCount_ = 0;
    for (uint32_t i = 0; i < average_; ++i) avgRing_[i] = 1.0;
    avgPos_ = 0;
    avgSum_ = static_cast<double>(average_);
    for (uint32_t c = 0; c < kMaxChannels; ++c)
        for (uint32_t i = 0; i < 2 * kTaps; ++i) history_[c][i] = 0.0;
    historyPos_ = 0;
    frame_ = 0;
    gain_ = 1.0;
    busy_ = 0.0;
    meter_ = Meter{};
    holdCount_ = 0;
    holdCurrent_ = holdPrevious_ = 0.0;
    safetyClamps_ = 0;
    grNowMilli_.store(0, std::memory_order_relaxed);
    grHoldMilli_.store(0, std::memory_order_relaxed);
}

void PeakLimiter::process(const BlockView& blk) noexcept {
    const uint32_t chans = blk.channels < channels_ ? blk.channels : channels_;
    const uint32_t W = window_;
    const uint32_t L = lookahead_;
    const uint32_t A = average_;
    const double invA = 1.0 / static_cast<double>(A);
    double minGain = 1.0;
    uint32_t engaged = 0;

    for (uint32_t i = 0; i < blk.frames; ++i) {
        // 1. Linked peak of the incoming frame and the gain it needs.
        double peak = 0.0;
        for (uint32_t c = 0; c < chans; ++c) {
            const double a = std::fabs(blk.ch[c][i]);
            if (a > peak) peak = a;
            history_[c][historyPos_] = history_[c][historyPos_ + kTaps] = blk.ch[c][i];
        }
        historyPos_ = (historyPos_ + 1 == kTaps) ? 0 : historyPos_ + 1;
        if (truePeak_) {
            for (uint32_t c = 0; c < chans; ++c) {
                const double* x = &history_[c][historyPos_];  // oldest first
                for (uint32_t ph = 0; ph < kPhases; ++ph) {
                    double y = 0.0;
                    for (uint32_t k = 0; k < kTaps; ++k) y += phase_[ph][k] * x[k];
                    const double a = std::fabs(y);
                    if (a > peak) peak = a;
                }
            }
        }
        const double need = peak > kCeiling ? kCeiling / peak : 1.0;

        // 2. Sliding minimum of `need` over the last W frames (monotonic deque; amortised O(1)).
        while (dqCount_ > 0) {
            const uint32_t back = (dqHead_ + dqCount_ - 1) % W;
            if (dqValue_[back] >= need) --dqCount_; else break;
        }
        const uint32_t tail = (dqHead_ + dqCount_) % W;
        dqValue_[tail] = need;
        dqIndex_[tail] = frame_;
        ++dqCount_;
        if (dqIndex_[dqHead_] + W <= frame_) {
            dqHead_ = (dqHead_ + 1 == W) ? 0 : dqHead_ + 1;
            --dqCount_;
        }
        const double windowMin = dqValue_[dqHead_];

        // 3. Moving average of the minimum over A <= W frames: a ramp that lands exactly on the peak.
        avgSum_ += windowMin - avgRing_[avgPos_];
        avgRing_[avgPos_] = windowMin;
        if (++avgPos_ == A) {
            avgPos_ = 0;
            double exact = 0.0;  // resync once per revolution so rounding error can never accumulate
            for (uint32_t k = 0; k < A; ++k) exact += avgRing_[k];
            avgSum_ = exact;
        }
        double lookGain = avgSum_ * invA;
        if (lookGain > 1.0) lookGain = 1.0;

        // 4. Programme-dependent release on top of the look-ahead gain (it can only hold the gain lower).
        const bool needed = lookGain < 0.9995;
        busy_ += ((needed ? 1.0 : 0.0) - busy_) * (needed ? busyRiseCoef_ : busyFallCoef_);
        double slow = (busy_ - kBusyLow) / (kBusyHigh - kBusyLow);
        slow = slow < 0.0 ? 0.0 : (slow > 1.0 ? 1.0 : slow);
        const double coef = fastCoef_ + (slowCoef_ - fastCoef_) * slow;
        double g = gain_ + (1.0 - gain_) * coef;
        if (lookGain < g) g = lookGain;
        // Settle exactly onto unity so quiet passages are bit-untouched. Only when nothing is pending in the window:
        // then every frame about to be output is already under the ceiling, so any gain <= 1 is safe, and a gain
        // within 1e-6 (-120 dB) of unity is far below anything audible.
        if (lookGain >= 1.0 - 1e-9 && g >= 1.0 - 1e-6) g = 1.0;
        gain_ = g;
        if (g < minGain) minGain = g;
        if (g < 0.99884) ++engaged;  // 0.01 dB

        // 5. Swap the incoming frame for the one from L frames ago, and apply the gain to that one.
        for (uint32_t c = 0; c < chans; ++c) {
            double* slot = &audio_[c][audioPos_];
            const double delayed = *slot;
            *slot = blk.ch[c][i];
            double v = delayed * g;
            if (v > kCeiling) { if (v > kCeiling + 1e-9) ++safetyClamps_; v = kCeiling; }
            else if (v < -kCeiling) { if (v < -kCeiling - 1e-9) ++safetyClamps_; v = -kCeiling; }
            blk.ch[c][i] = v;
        }
        audioPos_ = (audioPos_ + 1 == L) ? 0 : audioPos_ + 1;
        ++frame_;
    }

    // Metering (once per block: one log10, nothing per sample).
    const double blockPeak = minGain < 1.0 ? -20.0 * std::log10(minGain) : 0.0;
    meter_.nowDb = gain_ < 1.0 ? -20.0 * std::log10(gain_) : 0.0;
    meter_.blockPeakDb = blockPeak;
    if (blockPeak > meter_.peakDb) meter_.peakDb = blockPeak;
    if (blockPeak > holdCurrent_) holdCurrent_ = blockPeak;
    holdCount_ += blk.frames;
    if (holdCount_ >= holdFrames_) {
        holdPrevious_ = holdCurrent_;
        holdCurrent_ = 0.0;
        holdCount_ = 0;
    }
    meter_.holdDb = holdCurrent_ > holdPrevious_ ? holdCurrent_ : holdPrevious_;
    meter_.engagedFrames += engaged;
    meter_.totalFrames += blk.frames;
    grNowMilli_.store(toMilliDb(meter_.nowDb), std::memory_order_relaxed);
    grHoldMilli_.store(toMilliDb(meter_.holdDb), std::memory_order_relaxed);
}

}  // namespace mixtape::dsp
