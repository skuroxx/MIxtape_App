// Throughput / latency-jitter benchmark of the native DSP engine on the HOST (not a phone).
//   g++ -std=c++17 -O2 -pthread dsp_bench.cpp ../engine.cpp ../stages.cpp -o /tmp/dsp_bench && /tmp/dsp_bench
// Reports, per scenario: real-time factor (seconds of audio processed per second of CPU) and the slowest blocks.
#include <algorithm>
#include <chrono>
#include <cmath>
#include <cstdio>
#include <cstring>
#include <random>
#include <vector>

#include "../engine.h"

using namespace mixtape::dsp;
using Clock = std::chrono::steady_clock;

static StreamFormat fmt(uint32_t sr, uint32_t ch, PcmEncoding e) { StreamFormat f; f.sampleRate = sr; f.channels = ch; f.encoding = e; return f; }
static size_t bps(PcmEncoding e) { switch (e) { case PcmEncoding::kPcm16: return 2; case PcmEncoding::kPcm24: return 3; default: return 4; } }

static void fill(std::vector<uint8_t>& buf, PcmEncoding e, uint32_t seed) {
    std::mt19937 rng(seed);
    std::uniform_real_distribution<float> d(-0.9f, 0.9f);
    const size_t n = buf.size() / bps(e);
    for (size_t i = 0; i < n; ++i) {
        const float v = d(rng);
        uint8_t* p = &buf[i * bps(e)];
        if (e == PcmEncoding::kPcm16) { int16_t s = (int16_t)std::lrintf(v * 32767.f); std::memcpy(p, &s, 2); }
        else if (e == PcmEncoding::kPcm24) { int s = (int)std::lrintf(v * 8388607.f); p[0] = s & 255; p[1] = (s >> 8) & 255; p[2] = (s >> 16) & 255; }
        else if (e == PcmEncoding::kPcm32) { int32_t s = (int32_t)(v * 2147483000.f); std::memcpy(p, &s, 4); }
        else std::memcpy(p, &v, 4);
    }
}

struct Result { double xrt; double worstUs; double p999Us; double budgetUs; };

static Result run(const char* name, uint32_t sr, uint32_t ch, PcmEncoding enc, bool direct, int eqBands, float gainDb, double seconds) {
    ParamMailbox box;
    Params p;
    p.flags = (direct ? kFlagDirect : 0) | (eqBands > 0 ? kFlagEqEnabled : 0);
    p.gainDb = gainDb;
    for (int i = 0; i < eqBands && i < (int)kMaxBands; ++i) {
        Band b; b.freqHz = 40.f * std::pow(1.55f, (float)i); b.gainDb = (i % 2 ? -3.f : 4.f); b.q = 1.2f;
        p.bands[p.bandCount++] = b;
    }
    box.publish(p);
    Engine front(&box, Role::kFront), fin(&box, Role::kFinal);
    if (!front.prepare(fmt(sr, ch, enc), PcmEncoding::kFloat32) || !fin.prepare(fmt(sr, ch, PcmEncoding::kFloat32), enc)) { std::printf("%s: prepare failed\n", name); return {}; }

    const size_t frames = 1024;                       // one typical audio-sink buffer
    std::vector<uint8_t> in(frames * ch * bps(enc)), mid(frames * ch * 4), out(in.size());
    fill(in, enc, 1);
    const size_t blocks = (size_t)(seconds * sr / frames);
    std::vector<double> t; t.reserve(blocks);
    for (size_t i = 0; i < 64; ++i) { front.process(in.data(), mid.data(), in.size()); fin.process(mid.data(), out.data(), mid.size()); } // warm up
    const auto t0 = Clock::now();
    for (size_t i = 0; i < blocks; ++i) {
        const auto b0 = Clock::now();
        front.process(in.data(), mid.data(), in.size());
        fin.process(mid.data(), out.data(), mid.size());
        t.push_back(std::chrono::duration<double, std::micro>(Clock::now() - b0).count());
    }
    const double wall = std::chrono::duration<double>(Clock::now() - t0).count();
    std::sort(t.begin(), t.end());
    Result r;
    r.xrt = (blocks * frames / (double)sr) / wall;
    r.worstUs = t.back();
    r.p999Us = t[(size_t)(t.size() * 0.999)];
    r.budgetUs = frames * 1e6 / sr;
    std::printf("%-34s %8.0fx real time  | 1-core load %5.2f%%  | p99.9 %6.1f us  worst %7.1f us  (buffer = %.0f us)\n",
                name, r.xrt, 100.0 / r.xrt, r.p999Us, r.worstUs, r.budgetUs);
    return r;
}

int main() {
    std::printf("Native DSP host benchmark (front + final stage, 1024-frame blocks, host CPU, -O2)\n");
    run("44.1k stereo 16-bit, 10 EQ, +12dB", 44100, 2, PcmEncoding::kPcm16, false, 10, 12.f, 60);
    run("48k stereo 16-bit, 10 EQ, +12dB", 48000, 2, PcmEncoding::kPcm16, false, 10, 12.f, 60);
    run("96k stereo 24-bit, 10 EQ, +12dB", 96000, 2, PcmEncoding::kPcm24, false, 10, 12.f, 60);
    run("192k stereo float, 16 EQ, +12dB", 192000, 2, PcmEncoding::kFloat32, false, 16, 12.f, 30);
    run("48k 8ch 16-bit, 10 EQ", 48000, 8, PcmEncoding::kPcm16, false, 10, 6.f, 30);
    run("48k stereo 16-bit, no EQ (limiter)", 48000, 2, PcmEncoding::kPcm16, false, 0, 0.f, 60);
    run("48k stereo 16-bit, Pure Direct", 48000, 2, PcmEncoding::kPcm16, true, 10, 12.f, 60);
    return 0;
}
