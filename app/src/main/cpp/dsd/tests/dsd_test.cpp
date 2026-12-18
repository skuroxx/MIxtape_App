// Host test: DC and Nyquist bitstreams must decimate to +/-full-scale and silence.
#include <cassert>
#include <cmath>
#include <cstdint>
#include <cstdio>
#include <vector>
#include "DsdDecimator.h"

static float settled(std::uint8_t byte) {
    lastwave::dsd::DsdDecimator dec(1, 16, false);  // DSD64 -> 176.4 kHz
    std::vector<std::uint8_t> in(4096, byte);
    std::vector<float> out(dec.maxOutputFrames(in.size()));
    const std::size_t n = dec.processInterleaved(in.data(), in.size(), out.data());
    assert(n > 64);
    return out[n - 1];
}

int main() {
    const float hi = settled(0xFF), lo = settled(0x00), mid = settled(0xAA);
    std::printf("hi=%f lo=%f mid=%f\n", hi, lo, mid);
    assert(hi > 0.5f && lo < -0.5f);
    assert(std::fabs(mid) < 0.05f);
    return 0;
}
