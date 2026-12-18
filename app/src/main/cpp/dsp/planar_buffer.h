// Cache-line aligned planar double buffer. Allocated once in Engine::prepare (never on the audio path).
#pragma once

#include <cstring>
#include <new>

#include "dsp_types.h"

namespace mixtape::dsp {

class PlanarBuffer {
public:
    PlanarBuffer() = default;
    ~PlanarBuffer() { release(); }
    PlanarBuffer(const PlanarBuffer&) = delete;
    PlanarBuffer& operator=(const PlanarBuffer&) = delete;

    /** Not real-time. Returns false (and holds nothing) if the allocation fails. */
    bool allocate(uint32_t channels, uint32_t frames) noexcept {
        release();
        if (channels == 0 || channels > kMaxChannels || frames == 0) return false;
        constexpr size_t kDoublesPerLine = 64 / sizeof(double);
        stride_ = (static_cast<size_t>(frames) + kDoublesPerLine - 1) / kDoublesPerLine * kDoublesPerLine;
        const size_t bytes = stride_ * channels * sizeof(double);
        data_ = static_cast<double*>(::operator new(bytes, std::align_val_t{64}, std::nothrow));
        if (!data_) return false;
        std::memset(data_, 0, bytes);
        channels_ = channels;
        frames_ = frames;
        return true;
    }

    void release() noexcept {
        if (data_) ::operator delete(data_, std::align_val_t{64});
        data_ = nullptr;
        stride_ = 0;
        channels_ = frames_ = 0;
    }

    /** View of the first [frames] frames of the first [channels] channels. Never allocates. */
    BlockView view(uint32_t channels, uint32_t frames) noexcept {
        BlockView v;
        if (!data_ || channels > channels_ || frames > frames_) return v;  // empty view; callers pass valid sizes
        v.channels = channels;
        v.frames = frames;
        for (uint32_t c = 0; c < channels; ++c) v.ch[c] = data_ + c * stride_;
        return v;
    }

private:
    double* data_ = nullptr;
    size_t stride_ = 0;
    uint32_t channels_ = 0;
    uint32_t frames_ = 0;
};

}  // namespace mixtape::dsp
