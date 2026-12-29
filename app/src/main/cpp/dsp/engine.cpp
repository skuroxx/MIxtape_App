#include "engine.h"

#include <cmath>
#include <cstring>
#include <new>

#include "pcm_convert.h"

namespace mixtape::dsp {

bool Engine::wantsProcessing(const Params& p) const noexcept {
    if (p.flags & kFlagDirect) return false;
    // The final limiter is the last line of defence for everything upstream (effects, DJ filter, a hot preamp), so it
    // is engaged whenever the signal is allowed to be touched at all. It is bit-exact while nothing needs limiting.
    if (role_ == Role::kFinal) return true;
    return (p.flags & kFlagEqEnabled) != 0 || std::fabs(p.gainDb) >= 0.05f;
}

bool Engine::prepare(const StreamFormat& fmt, PcmEncoding outEncoding) noexcept {
    prepared_ = false;
    const PcmEncoding outEnc = outEncoding == PcmEncoding::kInvalid ? fmt.encoding : outEncoding;
    if (!fmt.valid() || bytesPerSample(outEnc) == 0 || !wet_.allocate(fmt.channels, kBlockFrames) ||
        !dry_.allocate(fmt.channels, kBlockFrames)) {
        wet_.release();
        dry_.release();
        return false;
    }
    fmt_ = fmt;
    outEnc_ = outEnc;
    outFrameBytes_ = static_cast<size_t>(fmt.channels) * bytesPerSample(outEnc);
    for (uint32_t i = 0; i < stageCount_; ++i) stages_[i]->prepare(fmt_);
    lookahead_ = role_ == Role::kFront ? 0 : limiter_.lookaheadFrames();
    const size_t fb = fmt_.frameBytes();
    dryRing_ = allocBytes(static_cast<size_t>(lookahead_ + 1) * fb);
    dryScratch_ = allocBytes(static_cast<size_t>(lookahead_ + kBlockFrames) * fb);
    dryBytes_ = allocBytes(static_cast<size_t>(kBlockFrames) * fb);
    if (!dryRing_ || !dryScratch_ || !dryBytes_) {
        dryRing_.reset();
        dryScratch_.reset();
        dryBytes_.reset();
        wet_.release();
        dry_.release();
        return false;
    }
    const double fadeFrames = std::fmax(1.0, 0.005 * fmt.sampleRate);  // 5 ms
    fadeStep_ = 1.0 / fadeFrames;
    lookaheadFrames_.store(lookahead_, std::memory_order_relaxed);
    ditherState_ = kDitherSeed;
    clearDryDelay();

    params_ = Params{};
    lastSeq_ = ParamMailbox::kNoSeq;
    if (mailbox_) mailbox_->tryRead(params_, lastSeq_);
    wantWet_ = wantsProcessing(params_);
    mix_ = wantWet_ ? 1.0 : 0.0;  // a fresh stream starts in its steady state: nothing to fade from
    for (uint32_t i = 0; i < stageCount_; ++i) stages_[i]->setParams(params_);
    resetStages();
    prepared_ = true;
    return true;
}

void Engine::clearDryDelay() noexcept {
    if (dryRing_) std::memset(dryRing_.get(), 0, static_cast<size_t>(lookahead_ + 1) * fmt_.frameBytes());
    fed_ = false;
}

void Engine::delayDry(const uint8_t* in, uint8_t* out, uint32_t frames) noexcept {
    const size_t fb = fmt_.frameBytes();
    const size_t hist = static_cast<size_t>(lookahead_) * fb;
    const size_t n = static_cast<size_t>(frames) * fb;
    uint8_t* s = dryScratch_.get();
    // history ++ new block; reading [in] before anything is written to [out] makes in-place calls safe
    std::memcpy(s, dryRing_.get(), hist);
    std::memcpy(s + hist, in, n);
    if (out) std::memcpy(out, s, n);
    std::memcpy(dryRing_.get(), s + n, hist);
}

void Engine::resetStages() noexcept {
    for (uint32_t i = 0; i < stageCount_; ++i) stages_[i]->reset();
    // A cleared chain is only "warm" if it is already in the output path (fresh stream / seek while processing).
    // Otherwise it must be primed for one look-ahead before the cross-fade into it begins.
    warm_ = mix_ > 0.0;
    primeFrames_ = 0;
    drained_ = false;
}

void Engine::reset() noexcept {
    if (!prepared_) return;
    mix_ = wantWet_ ? 1.0 : 0.0;
    ditherState_ = kDitherSeed;
    clearDryDelay();  // a seek must not leak audio from the old position
    resetStages();
}

void Engine::applyParams() noexcept {
    wantWet_ = wantsProcessing(params_);
    for (uint32_t i = 0; i < stageCount_; ++i) stages_[i]->setParams(params_);
    // While fully dry the wet chain is idle; keep it cold so it starts from a clean state when enabled.
    if (mix_ == 0.0) resetStages();
    bump(paramUpdates_, 1);
    activeFilters_.store(eq_.activeBands(), std::memory_order_relaxed);
}

void Engine::pollParams() noexcept {
    if (!mailbox_) return;
    switch (mailbox_->read(params_, lastSeq_)) {
        case ParamMailbox::ReadResult::kUpdated: applyParams(); break;
        case ParamMailbox::ReadResult::kContended: bump(paramMisses_, 1); break;
        default: break;
    }
}

void Engine::readStats(uint64_t* out) const noexcept {
    out[0] = framesIn_.load(std::memory_order_relaxed);
    out[1] = framesBypassed_.load(std::memory_order_relaxed);
    out[2] = framesProcessed_.load(std::memory_order_relaxed);
    out[3] = paramUpdates_.load(std::memory_order_relaxed);
    out[4] = paramMisses_.load(std::memory_order_relaxed);
    out[5] = fadeBlocks_.load(std::memory_order_relaxed);
    out[6] = mixPermille_.load(std::memory_order_relaxed);
    out[7] = activeFilters_.load(std::memory_order_relaxed);
    out[8] = unpreparedBytes_.load(std::memory_order_relaxed);
    out[9] = limiter_.grNowMilliDb();
    out[10] = limiter_.grHoldMilliDb();
    out[11] = lookaheadFrames_.load(std::memory_order_relaxed);  // constant: bypass is delayed too
}

size_t Engine::drain(uint8_t* out, size_t capacity) noexcept {
    const size_t bytes = pendingBytes();
    if (bytes == 0 || capacity < bytes || !out) return 0;
    // The tail of the delay is exactly what comes out when silence is pushed through. Keep the in/out counters
    // honest: the zeros are not audio the stream delivered.
    const uint64_t in0 = framesIn_.load(std::memory_order_relaxed);
    const uint64_t bp0 = framesBypassed_.load(std::memory_order_relaxed);
    const uint64_t pr0 = framesProcessed_.load(std::memory_order_relaxed);
    const size_t inFrameBytes = fmt_.frameBytes();
    for (size_t done = 0; done < lookahead_;) {
        const uint32_t n = static_cast<uint32_t>(lookahead_ - done < kBlockFrames ? lookahead_ - done : kBlockFrames);
        std::memset(dryBytes_.get(), 0, n * inFrameBytes);  // silence in; the delayed audio comes out
        processChunk(dryBytes_.get(), out + done * outFrameBytes_, n);
        done += n;
    }
    framesIn_.store(in0, std::memory_order_relaxed);
    framesBypassed_.store(bp0, std::memory_order_relaxed);
    framesProcessed_.store(pr0, std::memory_order_relaxed);
    drained_ = true;
    return bytes;
}

size_t Engine::process(const uint8_t* in, uint8_t* out, size_t bytes) noexcept {
    if (bytes == 0) return 0;
    if (!prepared_) {
        if (out != in) std::memmove(out, in, bytes);
        bump(unpreparedBytes_, bytes);
        return bytes;
    }
    const size_t frameBytes = fmt_.frameBytes();
    const size_t totalFrames = bytes / frameBytes;
    size_t done = 0;
    while (done < totalFrames) {
        const size_t n = totalFrames - done < kBlockFrames ? totalFrames - done : kBlockFrames;
        processChunk(in + done * frameBytes, out + done * outFrameBytes_, static_cast<uint32_t>(n));
        done += n;
    }
    size_t written = totalFrames * outFrameBytes_;
    const size_t tail = bytes - totalFrames * frameBytes;
    if (tail != 0 && outEnc_ == fmt_.encoding) {  // a partial frame cannot be converted; same encoding: hand it on as is
        if (out != in) std::memmove(out + written, in + done * frameBytes, tail);
        written += tail;
    }
    return written;
}

void Engine::processChunk(const uint8_t* in, uint8_t* out, uint32_t frames) noexcept {
    pollParams();
    bump(framesIn_, frames);
    const double target = wantWet_ ? 1.0 : 0.0;

    fed_ = true;

    // Steady-state bypass: exact bytes (no conversion, no rounding), delayed to match the processed path.
    if (mix_ == 0.0 && target == 0.0) {
        if (outEnc_ == fmt_.encoding) {
            delayDry(in, out, frames);
        } else {  // same samples, written in the output encoding (exact for 16 / 24-bit <-> float)
            delayDry(in, dryBytes_.get(), frames);
            BlockView d = dry_.view(fmt_.channels, frames);
            pcm::toPlanar(fmt_.encoding, dryBytes_.get(), d);
            pcm::fromPlanar(outEnc_, d, out);
        }
        bump(framesBypassed_, frames);
        mixPermille_.store(0, std::memory_order_relaxed);
        return;
    }
    bump(framesProcessed_, frames);
    drained_ = false;
    if (!warm_) {  // entering from bypass: run the chain hidden for one look-ahead first
        warm_ = true;
        primeFrames_ = lookahead_;
    }

    BlockView wet = wet_.view(fmt_.channels, frames);
    pcm::toPlanar(fmt_.encoding, in, wet);

    // The dry copy is the input delayed by the look-ahead, i.e. exactly the instant of audio the limiter is emitting
    // now. Mixing it with the wet path is therefore a cross-fade between aligned signals, never a comb filter.
    const bool blending = (mix_ != 1.0) || (target != 1.0);
    BlockView dry;
    if (blending) {
        delayDry(in, dryBytes_.get(), frames);
        dry = dry_.view(fmt_.channels, frames);
        pcm::toPlanar(fmt_.encoding, dryBytes_.get(), dry);
    } else {
        delayDry(in, nullptr, frames);  // keep the history current for the next fade
    }

    for (uint32_t i = 0; i < stageCount_; ++i) stages_[i]->process(wet);

    if (blending) {
        double m = mix_;
        const double step = target > m ? fadeStep_ : -fadeStep_;
        uint32_t prime = primeFrames_;
        for (uint32_t i = 0; i < frames; ++i) {
            if (prime > 0) {
                --prime;  // chain still filling its look-ahead: stay dry
            } else if (m != target) {
                m += step;
                if ((step > 0 && m >= target) || (step < 0 && m <= target)) m = target;
            }
            for (uint32_t c = 0; c < fmt_.channels; ++c) {
                const double d = dry.ch[c][i];
                const double w = wet.ch[c][i];
                wet.ch[c][i] = m >= 1.0 ? w : (m <= 0.0 ? d : d + (w - d) * m);
            }
        }
        mix_ = m;
        primeFrames_ = prime;
        bump(fadeBlocks_, 1);
    }
    mixPermille_.store(static_cast<uint32_t>(mix_ * 1000.0 + 0.5), std::memory_order_relaxed);

    if (outEnc_ == PcmEncoding::kPcm16) pcm::fromPlanarDither16(wet, out, ditherState_);
    else pcm::fromPlanar(outEnc_, wet, out);

    if (mix_ == 0.0 && target == 0.0) resetStages();  // fade-out finished: go cold
}

}  // namespace mixtape::dsp
