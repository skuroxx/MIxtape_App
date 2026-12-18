// Control thread(s) -> audio thread parameter hand-off.
//
// A seqlock whose reader NEVER blocks and NEVER spins:
//   * publish():  serialised by a mutex (control threads only; the audio thread never touches it).
//   * tryRead():  a single wait-free attempt. If a writer is mid-update, or finished between our two sequence
//                 reads, it returns false and the caller simply keeps its previous parameters until the next
//                 block. A torn snapshot is therefore impossible, and the audio thread can never be stalled
//                 by a preempted writer.
// The payload is stored as relaxed atomic words so the protocol is free of C++ data races (TSan-clean).
// Any number of Engines (e.g. both crossfade decks) can read one mailbox concurrently.
#pragma once

#include <atomic>
#include <cstring>
#include <mutex>

#include "params.h"

namespace mixtape::dsp {

class ParamMailbox {
public:
    static constexpr uint32_t kWords = sizeof(Params) / sizeof(uint32_t);
    /** Odd, so it can never equal a stable (even) sequence number: the first tryRead always succeeds. */
    static constexpr uint32_t kNoSeq = 0xFFFFFFFFu;

    ParamMailbox() noexcept {
        Params def;
        uint32_t w[kWords];
        std::memcpy(w, &def, sizeof(w));
        for (uint32_t i = 0; i < kWords; ++i) words_[i].store(w[i], std::memory_order_relaxed);
    }
    ParamMailbox(const ParamMailbox&) = delete;
    ParamMailbox& operator=(const ParamMailbox&) = delete;

    /** Control threads. Sanitises, then publishes. Never called from the audio thread. */
    void publish(Params p) {
        sanitize(p);
        uint32_t w[kWords];
        std::memcpy(w, &p, sizeof(w));
        std::lock_guard<std::mutex> lock(writeMutex_);
        const uint32_t s = seq_.load(std::memory_order_relaxed);
        seq_.store(s + 1, std::memory_order_relaxed);        // odd: update in progress
        std::atomic_thread_fence(std::memory_order_release);
        for (uint32_t i = 0; i < kWords; ++i) words_[i].store(w[i], std::memory_order_relaxed);
        seq_.store(s + 2, std::memory_order_release);        // even: stable
    }

    enum class ReadResult { kNoChange, kUpdated, kContended };

    /**
     * Audio thread. Wait-free. kUpdated: [out] holds a new, consistent snapshot. kNoChange: nothing new.
     * kContended: a writer was mid-update, so the caller keeps its previous parameters until the next block.
     */
    ReadResult read(Params& out, uint32_t& lastSeq) const noexcept {
        const uint32_t s1 = seq_.load(std::memory_order_acquire);
        if (s1 == lastSeq) return ReadResult::kNoChange;
        if (s1 & 1u) return ReadResult::kContended;
        uint32_t w[kWords];
        for (uint32_t i = 0; i < kWords; ++i) w[i] = words_[i].load(std::memory_order_relaxed);
        std::atomic_thread_fence(std::memory_order_acquire);
        if (seq_.load(std::memory_order_relaxed) != s1) return ReadResult::kContended;  // raced a writer
        std::memcpy(&out, w, sizeof(Params));
        lastSeq = s1;
        return ReadResult::kUpdated;
    }

    /** True only if [out] now holds a new, consistent snapshot. */
    bool tryRead(Params& out, uint32_t& lastSeq) const noexcept { return read(out, lastSeq) == ReadResult::kUpdated; }

private:
    std::atomic<uint32_t> seq_{0};
    std::atomic<uint32_t> words_[kWords];
    std::mutex writeMutex_;
};

}  // namespace mixtape::dsp
