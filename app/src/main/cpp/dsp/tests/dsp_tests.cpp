// Host-side tests for the native DSP core. No framework needed:  ./run_tests.sh
#include <algorithm>
#include <array>
#include <atomic>
#include <chrono>
#include <cmath>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <memory>
#include <new>
#include <random>
#include <thread>
#include <vector>

#include "../engine.h"
#include "../pcm_convert.h"

using namespace mixtape::dsp;

// ---- allocation counter: proves process() never touches the heap -------------------------------------------
static std::atomic<long> g_allocs{0};
static std::atomic<bool> g_counting{false};
void* operator new(std::size_t n) {
    if (g_counting.load(std::memory_order_relaxed)) g_allocs.fetch_add(1);
    void* p = std::malloc(n ? n : 1);
    if (!p) throw std::bad_alloc();
    return p;
}
void* operator new[](std::size_t n) { return operator new(n); }
void operator delete(void* p) noexcept { std::free(p); }
void operator delete[](void* p) noexcept { std::free(p); }
void operator delete(void* p, std::size_t) noexcept { std::free(p); }
void operator delete[](void* p, std::size_t) noexcept { std::free(p); }

static int g_failures = 0, g_checks = 0;
#define CHECK(cond)                                                                   \
    do {                                                                              \
        ++g_checks;                                                                   \
        if (!(cond)) { ++g_failures; std::printf("  FAIL %s:%d  %s\n", __FILE__, __LINE__, #cond); } \
    } while (0)
#define TEST(name) static void name(); static struct Reg_##name { Reg_##name() { reg(#name, name); } } reg_##name; static void name()

struct Case { const char* name; void (*fn)(); };
static std::vector<Case>& cases() { static std::vector<Case> c; return c; }
static void reg(const char* n, void (*f)()) { cases().push_back({n, f}); }

static const PcmEncoding kAllEnc[] = {PcmEncoding::kPcm16, PcmEncoding::kPcm24, PcmEncoding::kPcm32, PcmEncoding::kFloat32};

// ---- helpers -------------------------------------------------------------------------------------------------
static Params eqOn(float gainDb = 0.f, std::initializer_list<Band> bands = {}) {
    Params p;
    p.flags = kFlagEqEnabled;
    p.gainDb = gainDb;
    for (const Band& b : bands) p.bands[p.bandCount++] = b;
    return p;
}

// Independent encoder (does not use the library writer) for building test input.
static void encode(PcmEncoding e, uint8_t* p, double v) {
    switch (e) {
        case PcmEncoding::kPcm16: { int16_t s = (int16_t)std::lround(v * 32767.0); std::memcpy(p, &s, 2); break; }
        case PcmEncoding::kPcm24: { int32_t s = (int32_t)std::lround(v * 8388607.0); p[0] = s & 255; p[1] = (s >> 8) & 255; p[2] = (s >> 16) & 255; break; }
        case PcmEncoding::kPcm32: { int32_t s = (int32_t)std::llround(v * 2147483647.0); std::memcpy(p, &s, 4); break; }
        default: { float f = (float)v; std::memcpy(p, &f, 4); }
    }
}
static double decode(PcmEncoding e, const uint8_t* p) {
    switch (e) {
        case PcmEncoding::kPcm16: { int16_t s; std::memcpy(&s, p, 2); return s / 32768.0; }
        case PcmEncoding::kPcm24: { int32_t s = p[0] | (p[1] << 8) | (p[2] << 16); if (s & 0x800000) s -= 0x1000000; return s / 8388608.0; }
        case PcmEncoding::kPcm32: { int32_t s; std::memcpy(&s, p, 4); return s / 2147483648.0; }
        default: { float f; std::memcpy(&f, p, 4); return f; }
    }
}
static std::vector<uint8_t> makeSignal(PcmEncoding e, uint32_t ch, size_t frames, double amp, uint32_t sr, double hz) {
    std::vector<uint8_t> v(frames * ch * bytesPerSample(e));
    uint8_t* p = v.data();
    for (size_t i = 0; i < frames; ++i)
        for (uint32_t c = 0; c < ch; ++c) {
            encode(e, p, amp * std::sin(2.0 * M_PI * hz * (c + 1) * i / sr + c));
            p += bytesPerSample(e);
        }
    return v;
}
static std::vector<uint8_t> run(Engine& eng, const std::vector<uint8_t>& in, const std::vector<size_t>& slicesBytes = {}) {
    std::vector<uint8_t> out(in.size());
    size_t pos = 0, k = 0;
    while (pos < in.size()) {
        size_t n = slicesBytes.empty() ? in.size() - pos : std::min(slicesBytes[k++ % slicesBytes.size()], in.size() - pos);
        eng.process(in.data() + pos, out.data() + pos, n);
        pos += n;
    }
    return out;
}
// Processes [in], then drains the look-ahead tail: returns latencyFrames() + N frames, the first latency frames being
// the delay's pre-fill. Slicing as in run(). Use [alignedTo] to compare against the input.
static std::vector<uint8_t> runAndDrain(Engine& eng, const std::vector<uint8_t>& in, const std::vector<size_t>& slicesBytes = {}) {
    std::vector<uint8_t> out = run(eng, in, slicesBytes);
    std::vector<uint8_t> tail(eng.pendingBytes());
    CHECK(eng.drain(tail.data(), tail.size()) == tail.size());
    out.insert(out.end(), tail.begin(), tail.end());
    return out;
}
// What a transparent engine (bypass, or processing with nothing to apply) must output for [in]: the same bytes, delayed
// by [latencyFrames] of silence, cut to the input's length (the tail stays in the delay until drain()).
static std::vector<uint8_t> delayedRef(const std::vector<uint8_t>& in, size_t latencyFrames, size_t frameBytes) {
    std::vector<uint8_t> out(in.size(), 0);
    const size_t lead = std::min(in.size(), latencyFrames * frameBytes);
    std::copy(in.begin(), in.end() - lead, out.begin() + lead);
    return out;
}
static StreamFormat fmt(uint32_t sr, uint32_t ch, PcmEncoding e) { StreamFormat f; f.sampleRate = sr; f.channels = ch; f.encoding = e; return f; }

// ---- tests ---------------------------------------------------------------------------------------------------

TEST(pcm_roundtrip_is_exact) {
    uint8_t b[4];
    for (int v = -32768; v <= 32767; ++v) {
        int16_t s = (int16_t)v, r;
        std::memcpy(b, &s, 2);
        pcm::writeSample<PcmEncoding::kPcm16>(b, pcm::readSample<PcmEncoding::kPcm16>(b));
        std::memcpy(&r, b, 2);
        if (r != s) { CHECK(r == s); break; }
    }
    bool ok24 = true;
    for (int v = -8388608; v <= 8388607; ++v) {
        b[0] = v & 255; b[1] = (v >> 8) & 255; b[2] = (v >> 16) & 255;
        uint8_t o[3] = {b[0], b[1], b[2]};
        pcm::writeSample<PcmEncoding::kPcm24>(b, pcm::readSample<PcmEncoding::kPcm24>(b));
        if (std::memcmp(o, b, 3)) { ok24 = false; break; }
    }
    CHECK(ok24);
    std::mt19937 rng(1);
    bool ok32 = true;
    int32_t specials[] = {INT32_MIN, INT32_MAX, 0, 1, -1};
    for (int i = 0; i < 2000000 && ok32; ++i) {
        int32_t s = i < 5 ? specials[i] : (int32_t)rng(), r;
        std::memcpy(b, &s, 4);
        pcm::writeSample<PcmEncoding::kPcm32>(b, pcm::readSample<PcmEncoding::kPcm32>(b));
        std::memcpy(&r, b, 4);
        ok32 = r == s;
    }
    CHECK(ok32);
    bool okf = true;
    for (int i = 0; i < 1000000 && okf; ++i) {
        float f = (float)((int32_t)rng() / 2147483648.0), r;
        std::memcpy(b, &f, 4);
        pcm::writeSample<PcmEncoding::kFloat32>(b, pcm::readSample<PcmEncoding::kFloat32>(b));
        std::memcpy(&r, b, 4);
        okf = std::memcmp(&r, &f, 4) == 0;
    }
    CHECK(okf);
}

TEST(pcm16_dither_keeps_exact_samples_and_preserves_sub_lsb_level) {
    constexpr uint32_t n = 200000;
    std::vector<double> data(n);
    std::vector<uint8_t> out(n * 2);
    BlockView v;
    v.ch[0] = data.data(); v.channels = 1; v.frames = n;
    uint32_t state = 1;
    for (uint32_t i = 0; i < n; ++i) data[i] = (static_cast<int>(i % 65536) - 32768) / 32768.0;
    pcm::fromPlanarDither16(v, out.data(), state);
    bool exact = true;
    for (uint32_t i = 0; i < n; ++i) {
        int16_t q; std::memcpy(&q, &out[i * 2], 2);
        exact = exact && q == static_cast<int>(i % 65536) - 32768;
    }
    CHECK(exact);
    // 0.25 LSB rounds to silence without dither; with it the average keeps the level and stays within +-1 LSB
    for (auto& x : data) x = 0.25 / 32768.0;
    pcm::fromPlanarDither16(v, out.data(), state);
    double sum = 0; int peak = 0;
    for (uint32_t i = 0; i < n; ++i) {
        int16_t q; std::memcpy(&q, &out[i * 2], 2);
        sum += q; peak = std::max(peak, std::abs(static_cast<int>(q)));
    }
    CHECK(std::fabs(sum / n - 0.25) < 0.01);
    CHECK(peak <= 1);
}

TEST(pcm_writer_saturates_and_survives_nan) {
    uint8_t b[4];
    pcm::writeSample<PcmEncoding::kPcm16>(b, 5.0);  int16_t s; std::memcpy(&s, b, 2); CHECK(s == 32767);
    pcm::writeSample<PcmEncoding::kPcm16>(b, -5.0); std::memcpy(&s, b, 2); CHECK(s == -32768);
    pcm::writeSample<PcmEncoding::kPcm16>(b, NAN);  std::memcpy(&s, b, 2); CHECK(s == 0);
    int32_t t;
    pcm::writeSample<PcmEncoding::kPcm32>(b, 9.0);  std::memcpy(&t, b, 4); CHECK(t == INT32_MAX);
    pcm::writeSample<PcmEncoding::kPcm32>(b, -9.0); std::memcpy(&t, b, 4); CHECK(t == INT32_MIN);
    pcm::writeSample<PcmEncoding::kPcm32>(b, INFINITY); std::memcpy(&t, b, 4); CHECK(t == INT32_MAX);
    pcm::writeSample<PcmEncoding::kPcm24>(b, 3.0); CHECK(decode(PcmEncoding::kPcm24, b) == 8388607 / 8388608.0);
    float f = NAN; std::memcpy(b, &f, 4);
    CHECK(pcm::readSample<PcmEncoding::kFloat32>(b) == 0.0);
}

TEST(prepare_validates_format) {
    Engine e(nullptr);
    CHECK(!e.prepare(fmt(44100, 0, PcmEncoding::kPcm16)));
    CHECK(!e.prepare(fmt(44100, 9, PcmEncoding::kPcm16)));
    CHECK(!e.prepare(fmt(0, 2, PcmEncoding::kPcm16)));
    CHECK(!e.prepare(fmt(44100, 2, PcmEncoding::kInvalid)));
    CHECK(!e.prepare(fmt(10000000, 2, PcmEncoding::kPcm16)));
    // unprepared engine passes audio through untouched
    std::vector<uint8_t> in(1001), out(1001);
    for (size_t i = 0; i < in.size(); ++i) in[i] = (uint8_t)(i * 7);
    CHECK(e.process(in.data(), out.data(), in.size()) == in.size());
    CHECK(in == out);
    CHECK(e.prepare(fmt(44100, 2, PcmEncoding::kPcm16)));
}

TEST(bypass_is_byte_exact_for_any_bytes) {
    // Bypass changes no byte; it only delays the stream by the fixed latency (the same as the processed path).
    std::mt19937 rng(7);
    for (PcmEncoding enc : kAllEnc)
        for (uint32_t ch : {1u, 2u, 6u, 8u}) {
            ParamMailbox box;  // default params => bypass
            Engine e(&box);
            CHECK(e.prepare(fmt(48000, ch, enc)));
            const size_t fb = ch * bytesPerSample(enc);
            std::vector<uint8_t> in(1237 * fb);
            for (auto& b : in) b = (uint8_t)rng();  // arbitrary bits incl. NaN patterns
            auto out = run(e, in, {977 * fb, 5 * fb, 4000 * fb, 1 * fb});
            CHECK(out == delayedRef(in, e.latencyFrames(), fb));
            // the rest of the stream arrives with drain(): every byte, in order
            std::vector<uint8_t> tail(e.pendingBytes());
            CHECK(tail.size() == e.latencyFrames() * fb);
            CHECK(e.drain(tail.data(), tail.size()) == tail.size());
            out.insert(out.end(), tail.begin(), tail.end());
            CHECK(std::equal(in.begin(), in.end(), out.begin() + e.latencyFrames() * fb));
        }
    // A trailing partial frame is never dropped or altered.
    ParamMailbox box;
    Engine e(&box);
    CHECK(e.prepare(fmt(48000, 2, PcmEncoding::kPcm16)));
    std::vector<uint8_t> in(10 * 4 + 3, 0);
    for (size_t i = 0; i < in.size(); ++i) in[i] = (uint8_t)(i * 7 + 1);
    auto out = run(e, in);
    CHECK(std::equal(in.end() - 3, in.end(), out.end() - 3));
}

TEST(direct_flag_is_byte_exact_even_with_eq_and_gain) {
    ParamMailbox box;
    Params p = eqOn(6.f, {{1000.f, 12.f, 1.f}});
    p.flags |= kFlagDirect;
    box.publish(p);
    Engine e(&box);
    CHECK(e.prepare(fmt(44100, 2, PcmEncoding::kPcm16)));
    auto in = makeSignal(PcmEncoding::kPcm16, 2, 5000, 0.99, 44100, 440);
    CHECK(run(e, in) == delayedRef(in, e.latencyFrames(), 4));  // untouched samples, one fixed latency
}

TEST(active_path_at_unity_is_transparent) {
    for (PcmEncoding enc : kAllEnc) {
        ParamMailbox box;
        box.publish(eqOn());  // processing on, nothing to apply
        Engine e(&box);
        CHECK(e.prepare(fmt(44100, 2, enc)));
        auto in = makeSignal(enc, 2, 4000, 0.8, 44100, 1234);
        // Processing at unity changes nothing but time: the same bytes, one look-ahead later, and nothing lost.
        const size_t lat = e.latencyFrames(), fb = 2 * bytesPerSample(enc);
        CHECK(lat == 176);  // 4 ms at 44.1 kHz
        auto full = runAndDrain(e, in);
        CHECK(full.size() == in.size() + lat * fb);
        CHECK(std::all_of(full.begin(), full.begin() + lat * fb, [](uint8_t b) { return b == 0; }));
        CHECK(std::equal(in.begin(), in.end(), full.begin() + lat * fb));
    }
}

TEST(output_independent_of_call_slicing) {
    for (PcmEncoding enc : kAllEnc) {
        ParamMailbox box;
        box.publish(eqOn(-3.f, {{80.f, 9.f, 0.8f}, {1000.f, -6.f, 1.f}, {9000.f, 7.f, 2.f}}));
        Engine a(&box), b(&box);
        CHECK(a.prepare(fmt(44100, 2, enc)));
        CHECK(b.prepare(fmt(44100, 2, enc)));
        auto in = makeSignal(enc, 2, 30000, 1.6 > 1 ? 0.95 : 0.9, 44100, 220);  // loud: engages the limiter too
        size_t fb = 2 * bytesPerSample(enc);
        auto whole = run(a, in);
        auto sliced = run(b, in, {fb, 7 * fb, 513 * fb, 1024 * fb, 3 * fb, 4097 * fb, 511 * fb});
        CHECK(whole == sliced);
    }
}

// Independent reference for EQ -> preamp (a straight port of the previous Kotlin PCM processor loop, minus the
// limiter, which has its own tests below). Returns the processed signal; no limiting.
static std::vector<double> referenceChain(const std::vector<double>& in, uint32_t ch, uint32_t sr, double preampDb,
                                          const std::vector<Band>& bands) {
    const size_t frames = in.size() / ch;
    std::vector<double> out(in.size());
    std::vector<std::array<double, 5>> co;
    for (const Band& bd : bands) {
        double a = std::pow(10.0, bd.gainDb / 40.0), w0 = 2 * M_PI * bd.freqHz / sr, al = std::sin(w0) / (2 * bd.q), cw = std::cos(w0), n = 1 + al / a;
        co.push_back({(1 + al * a) / n, (-2 * cw) / n, (1 - al * a) / n, (-2 * cw) / n, (1 - al / a) / n});
    }
    std::vector<std::vector<double>> z1(bands.size(), std::vector<double>(ch, 0)), z2 = z1;
    double pre = std::pow(10.0, preampDb / 20.0);
    for (size_t f = 0; f < frames; ++f)
        for (uint32_t c = 0; c < ch; ++c) {
            double x = in[f * ch + c];
            for (size_t b = 0; b < bands.size(); ++b) {
                double y = co[b][0] * x + z1[b][c];
                z1[b][c] = co[b][1] * x - co[b][3] * y + z2[b][c];
                z2[b][c] = co[b][2] * x - co[b][4] * y;
                x = y;
            }
            out[f * ch + c] = x * pre;
        }
    return out;
}

TEST(matches_previous_kotlin_processor) {
    const uint32_t sr = 48000, ch = 2;
    std::vector<Band> bands = {{31.5f, 5.f, 1.f}, {250.f, -3.f, 1.f}, {2000.f, 4.f, 1.f}, {16000.f, 6.f, 1.f}};
    ParamMailbox box;
    box.publish(eqOn(2.f, {bands[0], bands[1], bands[2], bands[3]}));
    Engine e(&box);
    CHECK(e.prepare(fmt(sr, ch, PcmEncoding::kFloat32)));
    std::mt19937 rng(3);
    std::uniform_real_distribution<double> d(-0.5, 0.5);
    auto sine = makeSignal(PcmEncoding::kFloat32, ch, 48000, 0.12, sr, 330);  // quiet enough that the limiter stays idle
    std::vector<double> ref_in;
    for (size_t i = 0; i < sine.size() / 4; ++i) {
        double v = decode(PcmEncoding::kFloat32, &sine[i * 4]) + d(rng) * 0.2;
        encode(PcmEncoding::kFloat32, &sine[i * 4], v);
        ref_in.push_back(decode(PcmEncoding::kFloat32, &sine[i * 4]));  // post-float-rounding, exactly what the engine reads
    }
    auto ref = referenceChain(ref_in, ch, sr, 2.0, bands);
    double refPeak = 0;
    for (double v : ref) refPeak = std::max(refPeak, std::fabs(v));
    CHECK(refPeak < 0.97);  // the premise of this test: the limiter has nothing to do
    const size_t lat = e.latencyFrames();
    auto got = runAndDrain(e, sine);
    double maxErr = 0;
    for (size_t i = 0; i < ref.size(); ++i)
        maxErr = std::max(maxErr, std::fabs(ref[i] - decode(PcmEncoding::kFloat32, &got[(i + lat * ch) * 4])));
    std::printf("  max |native - reference| = %.3e (float32 output rounding is ~6e-8), look-ahead %zu frames\n", maxErr, lat);
    CHECK(maxErr < 2e-7);
}

static double rms(const std::vector<uint8_t>& v, PcmEncoding e, uint32_t ch, size_t from) {
    double s = 0; size_t n = 0;
    for (size_t i = from; i < v.size() / bytesPerSample(e) / ch; ++i) { double x = decode(e, &v[i * ch * bytesPerSample(e)]); s += x * x; ++n; }
    return std::sqrt(s / n);
}

TEST(eq_has_the_requested_gain_at_band_centre) {
    const uint32_t sr = 48000;
    for (float g : {6.f, -6.f, 12.f}) {
        ParamMailbox box;
        box.publish(eqOn(0.f, {{1000.f, g, 1.f}}));
        Engine e(&box);
        CHECK(e.prepare(fmt(sr, 1, PcmEncoding::kFloat32)));
        auto in = makeSignal(PcmEncoding::kFloat32, 1, 48000, 0.05, sr, 1000);
        auto out = run(e, in);
        double dB = 20 * std::log10(rms(out, PcmEncoding::kFloat32, 1, 9600) / rms(in, PcmEncoding::kFloat32, 1, 9600));
        CHECK(std::fabs(dB - g) < 0.05);
        auto far = makeSignal(PcmEncoding::kFloat32, 1, 48000, 0.05, sr, 60);
        Engine e2(&box);
        CHECK(e2.prepare(fmt(sr, 1, PcmEncoding::kFloat32)));
        double dFar = 20 * std::log10(rms(run(e2, far), PcmEncoding::kFloat32, 1, 9600) / rms(far, PcmEncoding::kFloat32, 1, 9600));
        CHECK(std::fabs(dFar) < 0.6);  // far from the band: close to flat
    }
}

TEST(limiter_never_exceeds_ceiling_and_recovers) {
    ParamMailbox box;
    box.publish(eqOn());
    Engine e(&box);
    CHECK(e.prepare(fmt(44100, 2, PcmEncoding::kFloat32)));
    auto loud = makeSignal(PcmEncoding::kFloat32, 2, 44100, 4.0, 44100, 300);
    auto out = run(e, loud);
    double mx = 0;
    for (size_t i = 0; i < out.size() / 4; ++i) mx = std::max(mx, std::fabs(decode(PcmEncoding::kFloat32, &out[i * 4])));
    CHECK(mx <= 0.98 + 1e-6);
    auto quiet = makeSignal(PcmEncoding::kFloat32, 2, 44100 * 3, 0.1, 44100, 300);
    auto q = run(e, quiet);
    double tail = rms(std::vector<uint8_t>(q.end() - 44100 * 8, q.end()), PcmEncoding::kFloat32, 2, 0);
    double expect = rms(std::vector<uint8_t>(quiet.end() - 44100 * 8, quiet.end()), PcmEncoding::kFloat32, 2, 0);
    CHECK(std::fabs(tail / expect - 1.0) < 0.005);
}

// A tone at fs/4 sampled 45 degrees off its crests: every sample is 3 dB below the real peak.
TEST(limiter_true_peak_catches_inter_sample_overs_only_when_processing) {
    for (bool processing : {false, true}) {
        static PeakLimiter lim;
        StreamFormat fmt{48000, 1, PcmEncoding::kFloat32};
        lim.prepare(fmt);
        Params p;
        p.gainDb = processing ? 1.f : 0.f;
        lim.setParams(p);
        static double buf[4800];
        for (int i = 0; i < 4800; ++i) buf[i] = 1.3 * std::sin(1.5707963267948966 * i + 0.7853981633974483);
        BlockView v;
        v.ch[0] = buf;
        v.channels = 1;
        v.frames = 4800;
        lim.process(v);
        double top = 0.0;
        for (int i = 2000; i < 4800; ++i) top = std::fmax(top, std::fabs(buf[i]));
        const double truePeak = top * 1.4142135623730951;
        if (processing) CHECK(truePeak <= 1.0);
        else CHECK(std::fabs(top - 1.3 * 0.7071067811865476) < 1e-9);
    }
}

TEST(limiter_flat_equalizer_does_not_count_as_processing) {
    static PeakLimiter lim;
    StreamFormat fmt{48000, 1, PcmEncoding::kFloat32};
    for (float bandGain : {0.f, -3.f, 3.f}) {
        lim.prepare(fmt);
        Params p;
        p.flags = kFlagEqEnabled;
        p.bandCount = 10;
        p.bands[4].gainDb = bandGain;
        lim.setParams(p);
        static double buf[4800];
        for (int i = 0; i < 4800; ++i) buf[i] = 1.3 * std::sin(1.5707963267948966 * i + 0.7853981633974483);
        BlockView v;
        v.ch[0] = buf;
        v.channels = 1;
        v.frames = 4800;
        lim.process(v);
        double top = 0.0;
        for (int i = 2000; i < 4800; ++i) top = std::fmax(top, std::fabs(buf[i]));
        if (bandGain > 0.f) CHECK(top * 1.4142135623730951 <= 1.0);
        else CHECK(std::fabs(top - 1.3 * 0.7071067811865476) < 1e-9);
    }
}

TEST(non_finite_input_cannot_poison_state) {
    ParamMailbox box;
    box.publish(eqOn(1.f, {{100.f, 8.f, 1.f}, {5000.f, -8.f, 1.f}}));
    auto clean = makeSignal(PcmEncoding::kFloat32, 2, 8000, 0.5, 44100, 500);
    auto dirty = clean;
    float bad[] = {NAN, INFINITY, -INFINITY, NAN};
    float zero = 0;
    for (int i = 0; i < 4; ++i) {
        std::memcpy(&dirty[(1000 + i * 37) * 4], &bad[i], 4);
        std::memcpy(&clean[(1000 + i * 37) * 4], &zero, 4);
    }
    Engine a(&box), b(&box);
    a.prepare(fmt(44100, 2, PcmEncoding::kFloat32));
    b.prepare(fmt(44100, 2, PcmEncoding::kFloat32));
    auto oa = run(a, dirty), ob = run(b, clean);
    CHECK(oa == ob);  // non-finite == silence, and everything after it is unaffected
    bool finite = true;
    for (size_t i = 0; i < oa.size() / 4; ++i) finite &= std::isfinite(decode(PcmEncoding::kFloat32, &oa[i * 4]));
    CHECK(finite);
}

TEST(all_channel_counts_and_rates_behave) {
    const uint32_t rates[] = {8000, 22050, 44100, 48000, 96000, 192000};
    for (uint32_t sr : rates)
        for (uint32_t ch = 1; ch <= 8; ++ch)
            for (PcmEncoding enc : kAllEnc) {
                ParamMailbox box;
                box.publish(eqOn(1.5f, {{31.5f, 4.f, 1.f}, {1000.f, -4.f, 1.f}, {16000.f, 5.f, 1.f}}));
                Engine e(&box);
                CHECK(e.prepare(fmt(sr, ch, enc)));
                // only channel 0 carries signal; the rest must stay exactly silent (no cross-channel leakage)
                std::vector<uint8_t> in(1500 * ch * bytesPerSample(enc), 0);
                for (size_t i = 0; i < 1500; ++i) encode(enc, &in[i * ch * bytesPerSample(enc)], 0.5 * std::sin(i * 0.1));
                auto out = run(e, in, {997 * ch * bytesPerSample(enc)});
                bool quiet = true;
                for (size_t i = 0; i < 1500 && quiet; ++i)
                    for (uint32_t c = 1; c < ch; ++c) quiet &= decode(enc, &out[(i * ch + c) * bytesPerSample(enc)]) == 0.0;
                CHECK(quiet);
            }
}

TEST(entering_processing_fades_without_a_step) {
    const uint32_t sr = 48000;
    ParamMailbox box;
    Engine e(&box);
    CHECK(e.prepare(fmt(sr, 1, PcmEncoding::kFloat32)));
    std::vector<uint8_t> in(4800 * 4);
    for (size_t i = 0; i < 4800; ++i) encode(PcmEncoding::kFloat32, &in[i * 4], 0.5);
    auto o1 = run(e, in);
    CHECK(o1 == delayedRef(in, e.latencyFrames(), 4));
    box.publish(eqOn(-6.0206f));  // halves the level
    auto o2 = run(e, in);
    double prev = 0.5, maxStep = 0;
    bool mono = true;
    for (size_t i = 0; i < 4800; ++i) {
        double v = decode(PcmEncoding::kFloat32, &o2[i * 4]);
        mono &= v <= prev + 1e-12;
        maxStep = std::max(maxStep, prev - v);
        prev = v;
    }
    CHECK(mono);
    CHECK(maxStep < 0.25 / (0.005 * sr) * 1.05);  // no step bigger than the planned ramp slope
    CHECK(std::fabs(prev - 0.25) < 1e-4);
    // and back out: fade, then byte-exact bypass again
    box.publish(Params{});
    run(e, in);
    auto o3 = run(e, in);
    CHECK(o3 == in);
}

TEST(reset_restores_a_fresh_engine) {
    ParamMailbox box;
    box.publish(eqOn(0.f, {{200.f, 10.f, 1.f}}));
    Engine a(&box), b(&box);
    a.prepare(fmt(44100, 2, PcmEncoding::kPcm16));
    b.prepare(fmt(44100, 2, PcmEncoding::kPcm16));
    auto in = makeSignal(PcmEncoding::kPcm16, 2, 6000, 0.7, 44100, 200);
    run(a, in);  // dirty the state
    a.reset();
    CHECK(run(a, in) == run(b, in));
}

TEST(process_never_allocates) {
    ParamMailbox box;
    box.publish(eqOn(1.f, {{100.f, 6.f, 1.f}, {3000.f, -4.f, 1.f}}));
    Engine e(&box);
    CHECK(e.prepare(fmt(44100, 2, PcmEncoding::kPcm24)));
    auto in = makeSignal(PcmEncoding::kPcm24, 2, 9000, 0.9, 44100, 440);
    std::vector<uint8_t> out(in.size());
    e.process(in.data(), out.data(), in.size());
    g_allocs = 0;
    g_counting = true;
    for (int i = 0; i < 300; ++i) {
        if (i % 25 == 0) { Params p = eqOn(float(i % 5), {{100.f * (1 + i % 7), float(i % 9) - 4.f, 1.f}}); box.publish(p); }
        e.process(in.data(), out.data(), in.size() - (i % 13) * 6 - (i % 3));
    }
    box.publish(Params{});  // fade-out path
    for (int i = 0; i < 20; ++i) e.process(in.data(), out.data(), in.size());
    g_counting = false;
    CHECK(g_allocs.load() == 0);
}

TEST(mailbox_never_yields_a_torn_snapshot) {
    ParamMailbox box;
    std::atomic<bool> stop{false}, torn{false};
    std::atomic<long> reads{0};
    auto consistent = [](const Params& p) {
        for (uint32_t i = 0; i < p.bandCount; ++i)
            if (p.bands[i].gainDb != p.gainDb || p.bands[i].freqHz != 100.f + p.gainDb + i || p.bands[i].type != i % 3) return false;
        return p.bandCount == kMaxBands || p.bandCount == 0;
    };
    std::thread writer([&] {
        for (int k = 0; !stop; ++k) {
            Params p;
            float v = float(k % 20);
            p.gainDb = v;
            p.bandCount = (k & 1) ? kMaxBands : 0;
            for (uint32_t i = 0; i < p.bandCount; ++i) { p.bands[i].gainDb = v; p.bands[i].freqHz = 100.f + v + i; p.bands[i].type = i % 3; }
            box.publish(p);
        }
    });
    std::vector<std::thread> readers;
    for (int r = 0; r < 3; ++r)
        readers.emplace_back([&] {
            Params p; uint32_t last = ParamMailbox::kNoSeq;
            while (!stop) if (box.tryRead(p, last)) { ++reads; if (!consistent(p)) torn = true; }
        });
    // an engine reading the same mailbox from yet another thread, processing live audio
    std::thread audio([&] {
        Engine e(&box);
        e.prepare(fmt(44100, 2, PcmEncoding::kPcm16));
        auto in = makeSignal(PcmEncoding::kPcm16, 2, 2048, 0.5, 44100, 300);
        std::vector<uint8_t> out(in.size());
        while (!stop) e.process(in.data(), out.data(), in.size());
    });
    std::this_thread::sleep_for(std::chrono::milliseconds(1500));
    stop = true;
    writer.join(); audio.join();
    for (auto& t : readers) t.join();
    std::printf("  %ld consistent snapshots read\n", reads.load());
    CHECK(!torn.load());
    CHECK(reads.load() > 10);
}

TEST(sanitize_makes_hostile_params_safe) {
    Params p;
    p.gainDb = NAN; p.bandCount = 99; p.flags = 0xFFFFFFFF;
    p.bands[0] = {NAN, 3.f, 1.f};
    p.bands[1] = {1000.f, 500.f, -4.f};
    p.bands[2] = {INFINITY, INFINITY, INFINITY};
    sanitize(p);
    CHECK(p.gainDb == 0.f && p.bandCount == kMaxBands && (p.flags & ~kKnownFlags) == 0);
    CHECK(p.bands[0].gainDb == 0.f);                     // invalid band disabled, not guessed
    CHECK(p.bands[1].gainDb == 24.f && p.bands[1].q == 0.1f);
    CHECK(p.bands[2].gainDb == 0.f);
}

TEST(benchmark_ten_bands) {
    ParamMailbox box;
    Params p = eqOn(1.f);
    const float f[] = {31.5f, 63, 125, 250, 500, 1000, 2000, 4000, 8000, 16000};
    for (float hz : f) p.bands[p.bandCount++] = {hz, 3.f, 1.f};
    box.publish(p);
    Engine e(&box);
    e.prepare(fmt(48000, 2, PcmEncoding::kPcm16));
    auto in = makeSignal(PcmEncoding::kPcm16, 2, 48000, 0.5, 48000, 440);
    std::vector<uint8_t> out(in.size());
    auto t0 = std::chrono::steady_clock::now();
    for (int i = 0; i < 60; ++i) e.process(in.data(), out.data(), in.size());
    double sec = std::chrono::duration<double>(std::chrono::steady_clock::now() - t0).count();
    std::printf("  60 s of 48 kHz stereo, 10 bands: %.3f s on this host (%.0fx real time)\n", sec, 60.0 / sec);
    CHECK(sec < 60.0);
}

// ---- shelves / AutoEq-style profiles -----------------------------------------------------------------------

static double gainDbAt(const Params& p, double hz, uint32_t sr = 48000) {
    ParamMailbox box;
    box.publish(p);
    Engine e(&box);
    e.prepare(fmt(sr, 1, PcmEncoding::kFloat32));
    auto in = makeSignal(PcmEncoding::kFloat32, 1, sr * 2, 0.05, sr, hz);
    auto out = run(e, in);
    size_t settle = sr / 2;
    return 20 * std::log10(rms(out, PcmEncoding::kFloat32, 1, settle) / rms(in, PcmEncoding::kFloat32, 1, settle));
}

TEST(shelves_follow_theory) {
    Params lo = eqOn(0.f);
    lo.bands[lo.bandCount++] = {105.f, 6.f, 0.7f, (uint32_t)BandType::kLowShelf};
    CHECK(std::fabs(gainDbAt(lo, 20) - 6.0) < 0.2);     // far below the corner: full gain
    CHECK(std::fabs(gainDbAt(lo, 105) - 3.0) < 0.2);    // at the corner: half the gain in dB
    CHECK(std::fabs(gainDbAt(lo, 8000) - 0.0) < 0.1);   // far above: untouched
    Params hi = eqOn(0.f);
    hi.bands[hi.bandCount++] = {10000.f, -4.f, 0.7f, (uint32_t)BandType::kHighShelf};
    CHECK(std::fabs(gainDbAt(hi, 100) - 0.0) < 0.1);
    CHECK(std::fabs(gainDbAt(hi, 10000) + 2.0) < 0.25);
    CHECK(std::fabs(gainDbAt(hi, 21000) + 4.0) < 0.3);  // up near Nyquist: full gain
    // boost and cut cancel exactly when stacked
    Params both = eqOn(0.f);
    both.bands[both.bandCount++] = {200.f, 7.f, 0.7f, (uint32_t)BandType::kLowShelf};
    both.bands[both.bandCount++] = {200.f, -7.f, 0.7f, (uint32_t)BandType::kLowShelf};
    CHECK(std::fabs(gainDbAt(both, 50)) < 0.01);
}

TEST(autoeq_style_profile_end_to_end) {
    // Same shape as AutoEq output for a Sennheiser HD 650: Preamp -6.3 dB, LSC 105 Hz +6.3 dB, PK 8800 Hz +5.1 dB.
    Params p = eqOn(-6.3f);
    p.bands[p.bandCount++] = {105.f, 6.3f, 0.7f, (uint32_t)BandType::kLowShelf};
    p.bands[p.bandCount++] = {8800.f, 5.1f, 1.42f, (uint32_t)BandType::kPeaking};
    CHECK(std::fabs(gainDbAt(p, 20) - 0.0) < 0.2);          // bass: +6.3 shelf cancelled by the preamp
    CHECK(std::fabs(gainDbAt(p, 1000) + 6.3) < 0.25);       // mids: preamp only
    CHECK(std::fabs(gainDbAt(p, 8800) - (-6.3 + 5.1)) < 0.2);
    // loud full-scale material through the cut preamp + boosts must never exceed the limiter ceiling
    ParamMailbox box; box.publish(p);
    Engine e(&box); e.prepare(fmt(44100, 2, PcmEncoding::kPcm16));
    auto in = makeSignal(PcmEncoding::kPcm16, 2, 44100, 0.99, 44100, 90);
    auto out = run(e, in);
    int worst = 0;
    for (size_t i = 0; i < out.size() / 2; ++i) { int16_t v; std::memcpy(&v, &out[i * 2], 2); worst = std::max(worst, std::abs((int)v)); }
    CHECK(worst <= (int)(0.98 * 32768) + 1);
}

TEST(unknown_band_type_is_disabled_not_misapplied) {
    Params p = eqOn(0.f);
    p.bands[0] = {1000.f, 12.f, 1.f, 7};  // invalid type
    p.bandCount = 1;
    sanitize(p);
    CHECK(p.bands[0].gainDb == 0.f && p.bands[0].type == 0);
    CHECK(std::fabs(gainDbAt(p, 1000)) < 0.01);
}

TEST(many_bands_profile_plus_preset_runs_clean) {
    Params p = eqOn(-4.f);
    for (uint32_t i = 0; i < kMaxBands; ++i)
        p.bands[p.bandCount++] = {60.f * (1 + i) * (1 + i % 5), (i % 2 ? 3.f : -3.f), 1.f + i * 0.1f, i % 3};
    CHECK(p.bandCount == kMaxBands);
    for (uint32_t ch : {1u, 2u, 8u}) {
        ParamMailbox box; box.publish(p);
        Engine e(&box);
        CHECK(e.prepare(fmt(44100, ch, PcmEncoding::kFloat32)));
        auto in = makeSignal(PcmEncoding::kFloat32, ch, 20000, 0.9, 44100, 300);
        auto out = run(e, in, {777 * ch * 4});
        bool ok = true; double mx = 0;
        for (size_t i = 0; i < out.size() / 4; ++i) { double v = decode(PcmEncoding::kFloat32, &out[i * 4]); ok &= std::isfinite(v); mx = std::max(mx, std::fabs(v)); }
        CHECK(ok);
        CHECK(mx <= 0.98 + 1e-6);
    }
}

TEST(random_valid_params_never_break_the_engine) {
    std::mt19937 rng(99);
    auto U = [&](double a, double b) { return std::uniform_real_distribution<double>(a, b)(rng); };
    ParamMailbox box;
    Engine e(&box);
    e.prepare(fmt(48000, 2, PcmEncoding::kPcm24));
    auto in = makeSignal(PcmEncoding::kPcm24, 2, 1500, 0.95, 48000, 440);
    std::vector<uint8_t> out(in.size());
    bool good = true;
    for (int iter = 0; iter < 3000; ++iter) {
        Params p;
        p.flags = (rng() % 4 == 0) ? kFlagDirect : kFlagEqEnabled;
        p.gainDb = (float)U(-80, 40);
        p.bandCount = rng() % (kMaxBands + 3);
        for (uint32_t i = 0; i < kMaxBands; ++i)
            p.bands[i] = {(float)U(-100, 60000), (float)U(-60, 60), (float)U(-1, 40), (uint32_t)(rng() % 6)};
        if (iter % 50 == 0) p.bands[0].freqHz = NAN;
        box.publish(p);
        e.process(in.data(), out.data(), in.size());
        for (size_t i = 0; i < out.size() / 3; ++i) good &= std::fabs(decode(PcmEncoding::kPcm24, &out[i * 3])) <= 1.0;
    }
    CHECK(good);
}

TEST(stats_count_what_happened) {
    ParamMailbox box;
    Engine e(&box);
    e.prepare(fmt(44100, 2, PcmEncoding::kPcm16));
    auto in = makeSignal(PcmEncoding::kPcm16, 2, 1000, 0.5, 44100, 440);
    uint64_t s[kStatCount];
    run(e, in);                                   // default params: bypass
    e.readStats(s);
    CHECK(s[0] == 1000 && s[1] == 1000 && s[2] == 0 && s[7] == 0 && s[6] == 0);
    Params p = eqOn(0.f, {{1000.f, 6.f, 1.f}, {200.f, -3.f, 1.f}});
    box.publish(p);
    run(e, in);                                   // fade in
    run(e, in);
    e.readStats(s);
    CHECK(s[0] == 3000 && s[1] == 1000 && s[2] == 2000);
    CHECK(s[3] == 1 && s[5] >= 1 && s[6] == 1000 && s[7] == 2);   // 1 snapshot after prepare, a fading block, fully wet, 2 filters
    Engine cold(nullptr);
    std::vector<uint8_t> a(100, 7), b(100);
    cold.process(a.data(), b.data(), a.size());
    cold.readStats(s);
    CHECK(s[8] == 100);                           // unprepared passthrough is counted, not hidden
}

// =====================================================================================================================
// Limiter: look-ahead, programme-dependent release, gain-reduction metering
// =====================================================================================================================
//
// Method. The limiter is driven directly with synthetic programme material. A constant 1e-3 "tracer" channel rides
// along (it is far too quiet to influence the detector), so out/1e-3 is the gain the limiter applied, exactly, for any
// material. oldLimiterGain() is a model of the limiter this replaces (instant attack, 120 ms fixed release, linked), so
// every scenario also shows how the old design behaved; the tests that claim an improvement check it against that.
namespace limtest {
using Sig = std::vector<std::vector<double>>;  // [channel][frame]
constexpr double kTracer = 1e-3;
constexpr double kCeil = PeakLimiter::kCeiling;
static double toDb(double gain) { return -20.0 * std::log10(gain); }  // reduction, positive

struct Run {
    std::vector<double> gain;  // gain applied to each INPUT frame (look-ahead already compensated)
    Sig out;                   // limited audio, aligned with the input
    uint32_t lookahead = 0;
    PeakLimiter::Meter meter;
    double nowFromTracer = 0;  // reduction (dB) at the final processed frame, read from the tracer
    uint64_t clamps = 0;
    double maxAbs = 0;
};

static Run runLimiter(const Sig& sig, uint32_t sr, size_t block = 512) {
    auto lim = std::make_unique<PeakLimiter>();
    StreamFormat f; f.sampleRate = sr; f.channels = (uint32_t)sig.size() + 1; f.encoding = PcmEncoding::kFloat32;
    lim->prepare(f);
    const size_t n = sig[0].size(), L = lim->lookaheadFrames(), ch = sig.size() + 1;
    Sig in = sig;
    in.push_back(std::vector<double>(n, kTracer));
    for (auto& c : in) c.resize(n + L, 0.0);  // zeros after the end flush the look-ahead
    Sig outAll(ch, std::vector<double>(n + L));
    for (size_t pos = 0; pos < n + L; pos += block) {
        const size_t k = std::min(block, n + L - pos);
        Sig tmp(ch);
        BlockView b; b.channels = (uint32_t)ch; b.frames = (uint32_t)k;
        for (size_t c = 0; c < ch; ++c) { tmp[c].assign(in[c].begin() + pos, in[c].begin() + pos + k); b.ch[c] = tmp[c].data(); }
        lim->process(b);
        for (size_t c = 0; c < ch; ++c) std::copy(tmp[c].begin(), tmp[c].end(), outAll[c].begin() + pos);
    }
    Run r; r.lookahead = (uint32_t)L; r.gain.resize(n); r.out.assign(sig.size(), std::vector<double>(n));
    for (size_t i = 0; i < n; ++i) {
        r.gain[i] = outAll[ch - 1][i + L] / kTracer;
        for (size_t c = 0; c < sig.size(); ++c) { r.out[c][i] = outAll[c][i + L]; r.maxAbs = std::max(r.maxAbs, std::fabs(r.out[c][i])); }
    }
    r.meter = lim->meter(); r.clamps = lim->safetyClamps();
    r.nowFromTracer = toDb(outAll[ch - 1][n + L - 1] / kTracer);
    return r;
}

// The limiter this replaces: gain = ceiling / linked peak, applied instantly; recovery is a fixed 120 ms exponential.
static std::vector<double> oldLimiterGain(const Sig& sig, uint32_t sr) {
    const size_t n = sig[0].size();
    std::vector<double> g(n);
    double env = 1.0;
    const double rel = 1.0 - std::exp(-1.0 / (0.120 * sr));
    for (size_t i = 0; i < n; ++i) {
        double p = 0; for (auto& c : sig) p = std::max(p, std::fabs(c[i]));
        const double t = p > kCeil ? kCeil / p : 1.0;
        env = t < env ? t : env + (t - env) * rel;
        g[i] = env;
    }
    return g;
}

static double maxStep(const std::vector<double>& g, size_t from = 1) {
    double m = 0; for (size_t i = from; i < g.size(); ++i) m = std::max(m, std::fabs(g[i] - g[i - 1])); return m;
}
static double meanDb(const std::vector<double>& g, size_t a, size_t b) {
    double s = 0; for (size_t i = a; i < b; ++i) s += toDb(g[i]); return s / (double)(b - a);
}

// ---- programme material (all deterministic) ------------------------------------------------------------------
// A kick drum (60 Hz, 60 ms decay) twice a second over a 1 kHz bed. Returns {signal, kick period in frames}.
static Sig kickTrain(uint32_t sr, double kickAmp, double bedAmp, double seconds, double rate = 2.0) {
    const size_t n = (size_t)(sr * seconds);
    Sig x(2, std::vector<double>(n));
    for (size_t i = 0; i < n; ++i) {
        const double t = (double)i / sr, ph = std::fmod(t * rate, 1.0) / rate;
        const double k = kickAmp * std::exp(-ph / 0.060) * std::sin(2 * M_PI * 60 * ph), b = bedAmp * std::sin(2 * M_PI * 1000 * t);
        x[0][i] = k + b; x[1][i] = k + 0.9 * b;
    }
    return x;
}
static Sig bassTone(uint32_t sr, double amp, double hz, double bed, double seconds) {
    const size_t n = (size_t)(sr * seconds);
    Sig x(2, std::vector<double>(n));
    for (size_t i = 0; i < n; ++i) {
        const double t = (double)i / sr, v = amp * std::sin(2 * M_PI * hz * t) + bed * std::sin(2 * M_PI * 1000 * t);
        x[0][i] = x[1][i] = v;
    }
    return x;
}
// Dense "loud chorus": walking bass + octave, four-on-the-floor kick, band-limited noise as the mid body, and hats.
static Sig loudChorus(uint32_t sr, double drive, double seconds) {
    const size_t n = (size_t)(sr * seconds);
    Sig x(2, std::vector<double>(n));
    std::mt19937 rng(1); std::normal_distribution<double> nd(0, 1);
    double lp = 0, lp2 = 0;
    for (size_t i = 0; i < n; ++i) {
        const double t = (double)i / sr, beat = std::fmod(t * 2.0, 1.0) / 2.0;
        const double kick = 0.9 * std::exp(-beat / 0.07) * std::sin(2 * M_PI * 55 * beat);
        const double notes[4] = {55, 65.4, 49, 73.4}, f = notes[(int)t % 4];
        const double bass = 0.35 * std::sin(2 * M_PI * f * t) + 0.12 * std::sin(2 * M_PI * 2 * f * t);
        const double w = nd(rng); lp += 0.08 * (w - lp); lp2 += 0.5 * (w - lp2);
        const double mid = 1.35 * lp, hat = 0.10 * (lp2 - lp) * std::exp(-std::fmod(t * 4.0, 1.0) / 4.0 / 0.03);
        const double s = (kick + bass + mid + hat) * drive;
        x[0][i] = s; x[1][i] = 0.92 * s + 0.005 * drive * lp2;
    }
    return x;
}

}  // namespace limtest

TEST(limiter_sustained_bass_holds_ceiling_and_does_not_pump) {
    using namespace limtest;
    const uint32_t sr = 48000;
    for (double hz : {30.0, 50.0, 80.0, 120.0})
        for (double amp : {1.2, 1.6}) {
            Sig x = bassTone(sr, amp, hz, 0.15, 6.0);
            Run r = runLimiter(x, sr);
            auto old = oldLimiterGain(x, sr);
            CHECK(r.maxAbs <= kCeil + 1e-9);
            CHECK(r.clamps == 0);  // the ceiling held by construction, not because the safety clamp caught it
            // Steady state (last 2 s): the gain must sit still. A release fast enough to follow the bass cycle
            // would amplitude-modulate everything else at the bass frequency.
            double lo = 1e9, hi = 0;
            for (size_t i = 4 * sr; i < 6 * sr; ++i) { lo = std::min(lo, toDb(r.gain[i])); hi = std::max(hi, toDb(r.gain[i])); }
            CHECK(hi - lo < 1.0);  // dB peak-to-peak (old design: ~0.2-0.6)
            // and it does not take MORE out of a bass line than needed: never deeper on average than the old design
            const double mn = meanDb(r.gain, 4 * sr, 6 * sr), mo = meanDb(old, 4 * sr, 6 * sr);
            CHECK(mn <= mo + 0.05);
            // the reduction a sine this far over the ceiling genuinely needs is ~20log10(peak/0.98)
            CHECK(std::fabs(mn - toDb(kCeil / (amp + 0.15))) < 0.45);
        }
}

TEST(limiter_kick_transients_ramp_in_before_the_peak) {
    using namespace limtest;
    const uint32_t sr = 48000;
    // A single kick with a hard onset (full level on its first sample, like a click or rim shot) over a quiet bed:
    // where does the gain move?
    const size_t n = sr, S = sr / 2;
    Sig x(2, std::vector<double>(n));
    for (size_t i = 0; i < n; ++i) {
        const double bed = 0.1 * std::sin(2 * M_PI * 1000.0 * i / sr);
        const double k = i >= S ? 2.0 * std::exp(-(double)(i - S) / (0.06 * sr)) * std::cos(2 * M_PI * 60.0 * (i - S) / sr) : 0.0;  // hard onset
        x[0][i] = x[1][i] = bed + k;
    }
    Run r = runLimiter(x, sr);
    const size_t L = r.lookahead;
    CHECK(L == 192);  // 4 ms at 48 kHz
    double peak = 0; size_t at = 0;
    for (size_t i = 0; i < n; ++i) if (std::fabs(x[0][i]) > peak) { peak = std::fabs(x[0][i]); at = i; }
    const double need = kCeil / peak;
    CHECK(r.gain[S - L - 2] == 1.0);                 // nothing happens earlier than the look-ahead
    CHECK(r.gain[S - L / 2] < 1.0);                  // but it is already easing down before the kick lands
    CHECK(r.gain[at] <= need * (1 + 1e-12));         // and it has arrived exactly when the peak does
    CHECK(r.maxAbs <= kCeil + 1e-9 && r.clamps == 0);
    // The ramp is bounded: no frame-to-frame jump bigger than (1 - need) / (look-ahead + 1). The old design jumped
    // the whole way in one frame.
    const double stepNew = maxStep(r.gain), stepOld = maxStep(oldLimiterGain(x, sr));
    std::printf("  single kick: max gain step new %.5f (bound %.5f) vs old %.5f\n", stepNew, (1 - need) / (L + 1), stepOld);
    CHECK(stepNew <= (1 - need) / (double)(L + 1) * 1.001 + 1e-12);
    CHECK(stepNew * 50 < stepOld);  // the old design took the whole drop in one frame

    // A kick train over a bed: after each kick the bed must come straight back.
    for (double amp : {1.2, 1.5, 2.0, 3.0}) {
        Sig t = kickTrain(sr, amp, 0.25, 8.0);
        Run kr = runLimiter(t, sr);
        auto old = oldLimiterGain(t, sr);
        const size_t per = sr / 2;
        double bedNew = 0, bedOld = 0, recNew = 0, recOld = 0; int cnt = 0;
        for (size_t k = 4; k < 15; ++k) {
            const size_t s = k * per;
            bedNew += meanDb(kr.gain, s + sr * 150 / 1000, s + sr * 450 / 1000);
            bedOld += meanDb(old, s + sr * 150 / 1000, s + sr * 450 / 1000);
            auto lastAbove = [&](const std::vector<double>& g) {  // last ms after the kick with the bed >0.5 dB down
                long l = 0;
                for (size_t i = s + sr / 50; i < s + per - sr / 100; ++i) if (toDb(g[i]) > 0.5) l = (long)(i - s);
                return l * 1000.0 / sr;
            };
            recNew += lastAbove(kr.gain); recOld += lastAbove(old); ++cnt;
        }
        bedNew /= cnt; bedOld /= cnt; recNew /= cnt; recOld /= cnt;
        std::printf("  kick %.1f: bed ducking 150-450 ms after the kick %.2f dB (old %.2f), back within 0.5 dB after %.0f ms (old %.0f)\n",
                    amp, bedNew, bedOld, recNew, recOld);
        CHECK(kr.maxAbs <= kCeil + 1e-9 && kr.clamps == 0);
        CHECK(bedNew < 0.15);                  // the bed is not left ducked
        CHECK(bedNew * 3 < bedOld);            // and that is a real improvement over the fixed 120 ms release
        CHECK(recNew < 170.0 && recNew < recOld * 0.75);
    }
}

TEST(limiter_loud_chorus_is_limited_cleanly_and_not_crushed_more_than_before) {
    using namespace limtest;
    const uint32_t sr = 48000;
    for (double drive : {0.8, 1.2, 1.6, 2.2}) {
        Sig x = loudChorus(sr, drive, 10.0);
        Run r = runLimiter(x, sr);
        auto old = oldLimiterGain(x, sr);
        const double mn = meanDb(r.gain, 2 * sr, 10 * sr), mo = meanDb(old, 2 * sr, 10 * sr);
        std::printf("  chorus drive %.1f: mean gain reduction %.2f dB (old %.2f dB), out peak %.5f\n", drive, mn, mo, r.maxAbs);
        CHECK(r.maxAbs <= kCeil + 1e-9);
        CHECK(r.clamps == 0);
        bool finite = true; for (auto& c : r.out) for (double v : c) finite &= std::isfinite(v);
        CHECK(finite);
        CHECK(mn <= mo + 0.02);                          // never deeper on average than the design it replaces
        if (drive < 1.0) CHECK(mn < 0.65 * mo);          // moderate overs: a clear gain in loudness kept
    }
    // Channel-linked detection: a loud left channel against a quiet right channel pulls BOTH down by the same gain,
    // so the stereo image does not shift.
    const size_t n = sr * 2;
    Sig st(2, std::vector<double>(n));
    for (size_t i = 0; i < n; ++i) { st[0][i] = 2.4 * std::sin(2 * M_PI * 70.0 * i / sr); st[1][i] = 0.1 * std::sin(2 * M_PI * 1500.0 * i / sr + 1.0); }
    Run lr = runLimiter(st, sr);
    CHECK(lr.maxAbs <= kCeil + 1e-9);
    double worst = 0; int compared = 0;
    for (size_t i = sr / 2; i < n; ++i) {
        if (std::fabs(st[1][i]) < 0.02) continue;  // skip near-zero crossings where the ratio is ill-conditioned
        worst = std::max(worst, std::fabs(lr.out[1][i] / st[1][i] - lr.gain[i])); ++compared;
    }
    CHECK(compared > 1000 && worst < 1e-9);
    CHECK(toDb(lr.gain[sr]) > 6.0);  // and the quiet right channel really was pulled down with the left
}

TEST(limiter_recovers_after_peaks_and_returns_to_bit_exact_pass_through) {
    using namespace limtest;
    const uint32_t sr = 48000;
    // 1 kHz at 0.2 (well under the ceiling), interrupted at t = 1 s by a burst of loud bass of the given length.
    for (double lenMs : {5.0, 30.0, 100.0, 300.0, 1000.0}) {
        const size_t n = sr * 5, b0 = sr, b1 = b0 + (size_t)(lenMs * sr / 1000);
        Sig x(2, std::vector<double>(n));
        for (size_t i = 0; i < n; ++i) {
            double v = 0.2 * std::sin(2 * M_PI * 1000.0 * i / sr);
            if (i >= b0 && i < b1) v += 3.0 * std::sin(2 * M_PI * 60.0 * i / sr);
            x[0][i] = x[1][i] = v;
        }
        Run r = runLimiter(x, sr);
        auto old = oldLimiterGain(x, sr);
        auto settle = [&](const std::vector<double>& g, double th) { long l = 0; for (size_t i = b1; i < n; ++i) if (toDb(g[i]) > th) l = (long)(i - b1); return l * 1000.0 / sr; };
        const double n05 = settle(r.gain, 0.5), n01 = settle(r.gain, 0.1), o05 = settle(old, 0.5), o01 = settle(old, 0.1);
        std::printf("  burst %4.0f ms: back within 0.5 dB after %3.0f ms (old %3.0f), within 0.1 dB after %3.0f ms (old %3.0f)\n", lenMs, n05, o05, n01, o01);
        CHECK(r.maxAbs <= kCeil + 1e-9 && r.clamps == 0);
        if (lenMs <= 30.0) { CHECK(n05 < 100.0); CHECK(n01 < 150.0); }   // an isolated peak: gone within a blink
        else { CHECK(n05 < 260.0); CHECK(n01 < 400.0); }                  // sustained: smooth, but quicker than before
        CHECK(n05 < o05 && n01 < o01);
        // Afterwards the limiter is out of the way completely: gain exactly 1 and the audio bit-identical.
        size_t exactAt = n;
        for (size_t i = n; i-- > b1;) { if (r.gain[i] == 1.0 && r.out[0][i] == x[0][i]) exactAt = i; else break; }
        std::printf("              bit-exact pass-through again %.0f ms after the burst\n", (double)(exactAt - b1) * 1000.0 / sr);
        const size_t from = b1 + (size_t)(2.0 * sr);
        bool exact = true;
        for (size_t i = from; i < n; ++i) exact &= (r.gain[i] == 1.0) && (r.out[0][i] == x[0][i]);
        CHECK(exact);
    }
}

TEST(limiter_measures_gain_reduction_in_db) {
    using namespace limtest;
    const uint32_t sr = 44100;
    // quiet programme: no reduction anywhere, and the meter says so
    Sig quiet = bassTone(sr, 0.3, 100.0, 0.1, 2.0);
    Run q = runLimiter(quiet, sr);
    CHECK(q.meter.peakDb == 0.0 && q.meter.nowDb == 0.0 && q.meter.holdDb == 0.0 && q.meter.engagedFrames == 0);
    // a hot sine: the deepest reduction is exactly what the loudest sample needs
    Sig hot = bassTone(sr, 3.0, 440.0, 0.0, 2.0);
    Run h = runLimiter(hot, sr);
    double peak = 0, minGain = 1.0;
    for (double v : hot[0]) peak = std::max(peak, std::fabs(v));
    for (double g : h.gain) minGain = std::min(minGain, g);
    const double expectDb = 20.0 * std::log10(peak / kCeil);
    std::printf("  hot sine: peak %.4f needs %.3f dB; meter peak %.3f dB; independent (tracer) %.3f dB\n", peak, expectDb, h.meter.peakDb, toDb(minGain));
    CHECK(std::fabs(h.meter.peakDb - expectDb) < 0.01);       // the meter reads what the signal needs...
    CHECK(std::fabs(h.meter.peakDb - toDb(minGain)) < 1e-6);  // ...and agrees with the gain actually applied
    CHECK(std::fabs(h.meter.nowDb - h.nowFromTracer) < 1e-6);  // "now" is the gain at the last frame processed
    CHECK(h.meter.engagedFrames > hot[0].size() / 2 && h.meter.totalFrames > hot[0].size());
    // The held reading falls back after the loud part has gone; the since-reset peak does not.
    const size_t n = sr * 6;
    Sig burst(2, std::vector<double>(n));
    for (size_t i = 0; i < n; ++i) burst[0][i] = burst[1][i] = (i < sr / 2 ? 2.5 : 0.2) * std::sin(2 * M_PI * 200.0 * i / sr);
    Run b = runLimiter(burst, sr);
    CHECK(b.meter.peakDb > 8.0);
    CHECK(b.meter.holdDb == 0.0 && b.meter.nowDb == 0.0);
}

TEST(limiter_preamp_boost_does_not_crush_the_track) {
    using namespace limtest;
    // The complaint this answers: boosting the preamp should not turn the whole track down. Engine-level: EQ off,
    // +6 dB preamp, a mix with dynamics (quiet bed, a loud kick twice a second).
    const uint32_t sr = 48000;
    const double boost = std::pow(10.0, 6.0206 / 20.0);  // x2
    auto build = [&](double kickAmp) { return kickTrain(sr, kickAmp, 0.2, 8.0); };
    // lock-in amplitude of the 1 kHz bed over [a, b) frames of an interleaved float stereo stream
    auto bedAmp = [&](const std::vector<uint8_t>& o, size_t shift, size_t a, size_t b) {
        double si = 0, co = 0;
        for (size_t i = a; i < b; ++i) {
            const double v = decode(PcmEncoding::kFloat32, &o[((i + shift) * 2) * 4]), ph = 2 * M_PI * 1000.0 * i / sr;
            si += v * std::sin(ph); co += v * std::cos(ph);
        }
        return 2.0 * std::sqrt(si * si + co * co) / (double)(b - a);
    };
    for (double kickAmp : {0.2, 0.7}) {
        Sig x = build(kickAmp);
        std::vector<uint8_t> in(x[0].size() * 8);
        for (size_t i = 0; i < x[0].size(); ++i) { encode(PcmEncoding::kFloat32, &in[i * 8], x[0][i]); encode(PcmEncoding::kFloat32, &in[i * 8 + 4], x[1][i]); }
        ParamMailbox box; box.publish(eqOn(6.0206f));
        Engine e(&box);
        CHECK(e.prepare(fmt(sr, 2, PcmEncoding::kFloat32)));
        const size_t lat = e.latencyFrames();
        auto out = runAndDrain(e, in);
        const double expectBed = 0.2 * boost, per = sr / 2.0;
        double worstDuck = 0;
        for (int k = 4; k < 15; ++k) {  // bed between 150 and 450 ms after each kick, vs where a plain +6 dB would put it
            const double a = bedAmp(out, lat, (size_t)(k * per + sr * 150 / 1000), (size_t)(k * per + sr * 450 / 1000));
            worstDuck = std::max(worstDuck, 20.0 * std::log10(expectBed / a));
        }
        const double peakDb = e.limiter().meter().peakDb;
        // what the old limiter would have done to the same bed in the same window
        Sig boosted = x; for (auto& c : boosted) for (double& v : c) v *= boost;
        auto old = oldLimiterGain(boosted, sr);
        double oldDuck = 0; for (int k = 4; k < 15; ++k) oldDuck = std::max(oldDuck, meanDb(old, (size_t)(k * per + sr * 150 / 1000), (size_t)(k * per + sr * 450 / 1000)));
        std::printf("  +6 dB preamp, kick %.1f (-> %.1f): limiter peak %.2f dB; bed ducked at worst %.3f dB (old design %.2f dB)\n",
                    kickAmp, kickAmp * boost, peakDb, worstDuck, oldDuck);
        if (kickAmp * boost + 0.25 * boost < kCeil) {
            CHECK(peakDb == 0.0);                       // enough headroom: the limiter never touches the signal
            CHECK(worstDuck < 0.01);
        } else {
            CHECK(peakDb > 1.0);                        // the kick really is limited...
            CHECK(worstDuck < 0.15);                    // ...but the track is not
            CHECK(oldDuck > 0.3);                       // (and this scenario did crush the old design)
        }
        bool underCeiling = true;
        for (size_t i = 0; i < out.size() / 4; ++i) underCeiling &= std::fabs(decode(PcmEncoding::kFloat32, &out[i * 4])) <= kCeil + 1e-6;
        CHECK(underCeiling);
    }
}

TEST(engine_lookahead_latency_and_drain_lose_no_audio) {
    for (uint32_t sr : {44100u, 48000u, 96000u, 192000u}) {
        const size_t expectL = (size_t)std::floor(0.004 * sr + 0.5);
        for (PcmEncoding enc : {PcmEncoding::kPcm16, PcmEncoding::kFloat32}) {
            ParamMailbox box; box.publish(eqOn());
            Engine e(&box);
            CHECK(e.prepare(fmt(sr, 2, enc)));
            CHECK(e.latencyFrames() == expectL);
            const size_t fb = 2 * bytesPerSample(enc);
            auto in = makeSignal(enc, 2, 20000, 0.5, sr, 333);
            auto full = runAndDrain(e, in, {7 * fb, 1500 * fb, 513 * fb, 31 * fb});
            CHECK(full.size() == in.size() + expectL * fb);
            CHECK(std::equal(in.begin(), in.end(), full.begin() + expectL * fb));  // every frame arrives, one look-ahead late
            CHECK(e.pendingBytes() == 0);                                           // drained
            // a seek while processing must not leak the old position's audio
            Engine f(&box);
            f.prepare(fmt(sr, 2, enc));
            run(f, in);
            f.reset();
            std::vector<uint8_t> quiet(expectL * fb, 0), o(quiet.size());
            f.process(quiet.data(), o.data(), quiet.size());
            CHECK(o == quiet);
        }
        // bypassed: the SAME latency as processing (so toggling never shifts or combs the audio); nothing pending
        // before any audio arrived, and a drain with no room refuses rather than truncating
        ParamMailbox off;
        Engine b(&off);
        CHECK(b.prepare(fmt(sr, 2, PcmEncoding::kPcm16)));
        CHECK(b.latencyFrames() == expectL && b.pendingBytes() == 0);
        uint8_t dummy[8];
        CHECK(b.drain(dummy, sizeof dummy) == 0);
        auto bin = makeSignal(PcmEncoding::kPcm16, 2, 3000, 0.5, sr, 211);
        auto bfull = runAndDrain(b, bin, {64 * 4, 999 * 4});
        CHECK(bfull.size() == bin.size() + expectL * 4);
        CHECK(std::equal(bin.begin(), bin.end(), bfull.begin() + expectL * 4));  // nothing dropped, nothing altered
        CHECK(b.pendingBytes() == 0);
    }
}

TEST(engine_toggling_processing_never_clicks) {
    const uint32_t sr = 48000;
    ParamMailbox box;
    Engine e(&box);
    CHECK(e.prepare(fmt(sr, 1, PcmEncoding::kFloat32)));
    const size_t n = sr / 4;
    std::vector<uint8_t> in(n * 4);
    for (size_t i = 0; i < n; ++i) encode(PcmEncoding::kFloat32, &in[i * 4], 0.5 * std::sin(2 * M_PI * 440.0 * i / sr));
    const double inputStep = 0.5 * 2 * M_PI * 440.0 / sr;
    std::vector<uint8_t> all;
    auto feed = [&]() { auto o = run(e, in); all.insert(all.end(), o.begin(), o.end()); };
    feed();                          // bypass
    box.publish(eqOn());             // processing on (unity): primed for one look-ahead, then 5 ms cross-fade
    feed(); feed();
    box.publish(Params{});           // and back off
    feed(); feed();
    double worst = 0;
    for (size_t i = 1; i < all.size() / 4; ++i)
        worst = std::max(worst, std::fabs(decode(PcmEncoding::kFloat32, &all[i * 4]) - decode(PcmEncoding::kFloat32, &all[(i - 1) * 4])));
    std::printf("  largest sample-to-sample step across both toggles %.4f (the sine's own is %.4f)\n", worst, inputStep);
    CHECK(worst < inputStep * 1.6);  // a splice or a dip-and-return would be several times larger
    CHECK(e.latencyFrames() == 192);  // the latency never moved
}

// The comb-filter regression test. With unity processing, dry and wet are the same signal, so ANY cross-fade between
// time-aligned paths returns that signal bit for bit. A cross-fade between paths a look-ahead apart (the old design)
// would mix two different instants of the audio and the result would differ from it by about the signal's own level.
TEST(engine_toggling_never_mixes_misaligned_copies_so_no_comb_filter) {
    std::mt19937 rng(99);
    for (uint32_t sr : {44100u, 48000u, 96000u})
        for (PcmEncoding enc : {PcmEncoding::kPcm16, PcmEncoding::kPcm24, PcmEncoding::kFloat32}) {
            ParamMailbox box;
            Engine e(&box);
            CHECK(e.prepare(fmt(sr, 2, enc)));
            const size_t fb = 2 * bytesPerSample(enc), L = e.latencyFrames();
            // broadband noise: the worst case for a misaligned mix (a comb filter with notches everywhere)
            std::vector<uint8_t> in(sr / 8 * fb);
            for (size_t i = 0; i < in.size() / fb; ++i)
                for (uint32_t c = 0; c < 2; ++c) {
                    double v = 0.6 * (std::uniform_real_distribution<double>(-1.0, 1.0)(rng));
                    encode(enc, &in[i * fb + c * bytesPerSample(enc)], v);
                }
            std::vector<uint8_t> src, out;
            auto feed = [&](size_t slice) {
                auto o = run(e, in, {slice * fb});
                src.insert(src.end(), in.begin(), in.end());
                out.insert(out.end(), o.begin(), o.end());
            };
            feed(512);                                  // bypass
            box.publish(eqOn()); feed(300);             // enter processing (prime, then fade in)
            feed(1024);                                 // steady processing
            box.publish(Params{}); feed(97);            // leave processing (fade out)
            box.publish(eqOn()); feed(64);              // and straight back in, mid-stream
            box.publish(Params{}); feed(4096);
            Params direct = eqOn(); direct.flags |= kFlagDirect;
            box.publish(direct); feed(512);             // Original quality / Pure Direct switched on and off
            box.publish(Params{}); feed(512);
            std::vector<uint8_t> tail(e.pendingBytes());
            CHECK(e.drain(tail.data(), tail.size()) == tail.size());
            out.insert(out.end(), tail.begin(), tail.end());
            // every output frame is exactly the input frame L earlier, across every toggle
            CHECK(out.size() == src.size() + L * fb);
            CHECK(std::all_of(out.begin(), out.begin() + L * fb, [](uint8_t b) { return b == 0; }));
            CHECK(std::equal(src.begin(), src.end(), out.begin() + L * fb));
        }
}

// Time alignment, seen from the other side: one impulse must come out as ONE impulse exactly latencyFrames() later, at
// full height, no matter where in a toggle (priming, fading in, steady, fading out) it falls. A misaligned cross-fade
// would split it into two partial impulses a look-ahead apart.
TEST(engine_impulse_stays_single_and_on_time_through_every_phase_of_a_toggle) {
    const uint32_t sr = 48000;
    for (size_t offset = 0; offset < 700; offset += 13)
        for (bool entering : {true, false}) {
            ParamMailbox box;
            if (!entering) box.publish(eqOn());
            Engine e(&box);
            CHECK(e.prepare(fmt(sr, 1, PcmEncoding::kFloat32)));
            const size_t L = e.latencyFrames();
            std::vector<uint8_t> quiet(2000 * 4, 0);
            run(e, quiet);
            box.publish(entering ? eqOn() : Params{});  // start the toggle
            std::vector<uint8_t> in(2000 * 4, 0);
            encode(PcmEncoding::kFloat32, &in[offset * 4], 0.5);
            auto out = run(e, in, {64 * 4});
            std::vector<uint8_t> tail(e.pendingBytes());
            e.drain(tail.data(), tail.size());
            out.insert(out.end(), tail.begin(), tail.end());
            int nonzero = 0; size_t at = 0; double height = 0;
            for (size_t i = 0; i < out.size() / 4; ++i) {
                double v = decode(PcmEncoding::kFloat32, &out[i * 4]);
                if (v != 0.0) { ++nonzero; at = i; height = v; }
            }
            CHECK(nonzero == 1);
            CHECK(at == offset + L);
            CHECK(std::fabs(height - 0.5) < 1e-6);
        }
}

TEST(engine_reports_gain_reduction_and_latency_in_stats) {
    ParamMailbox box;
    box.publish(eqOn(12.f));  // +12 dB on a loud signal: heavy limiting
    Engine e(&box);
    CHECK(e.prepare(fmt(48000, 2, PcmEncoding::kPcm16)));
    auto in = makeSignal(PcmEncoding::kPcm16, 2, 24000, 0.6, 48000, 90);
    run(e, in);
    uint64_t s[kStatCount];
    e.readStats(s);
    std::printf("  stats: gain reduction now %.3f dB, held %.3f dB, latency %llu frames\n", s[9] / 1000.0, s[10] / 1000.0, (unsigned long long)s[11]);
    CHECK(s[9] > 6000 && s[10] >= s[9] - 1);   // 0.6 x 4 = 2.4 -> ~7.8 dB
    CHECK(s[11] == 192);
    CHECK(std::fabs(s[10] / 1000.0 - e.limiter().meter().holdDb) < 0.001);
    Engine off(nullptr);
    off.prepare(fmt(48000, 2, PcmEncoding::kPcm16));
    run(off, in);
    off.readStats(s);
    CHECK(s[9] == 0 && s[10] == 0);  // bypass: no reduction
    CHECK(s[11] == 192);             // ...and the same constant latency as processing
}

// ---- split chain: front (gain + EQ) -> effects -> ONE final limiter -------------------------------------------------

// Runs [in] through front -> [effect on the float stream] -> final and returns the final output (drained).
static std::vector<uint8_t> runSplitChain(Engine& front, Engine& fin, const std::vector<uint8_t>& in, double effectGain,
                                          size_t sliceBytes = 0) {
    std::vector<uint8_t> out;
    const size_t slice = sliceBytes ? sliceBytes : in.size();
    for (size_t pos = 0; pos < in.size(); pos += slice) {
        const size_t n = std::min(slice, in.size() - pos);
        std::vector<uint8_t> mid(front.outputBytesFor(n));
        CHECK(front.process(in.data() + pos, mid.data(), n) == mid.size());
        for (size_t i = 0; i + 4 <= mid.size(); i += 4) {
            float f; std::memcpy(&f, &mid[i], 4);
            f = (float)(f * effectGain);   // an effect that raises the level above full scale
            std::memcpy(&mid[i], &f, 4);
        }
        std::vector<uint8_t> o(fin.outputBytesFor(mid.size()));
        CHECK(fin.process(mid.data(), o.data(), mid.size()) == o.size());
        out.insert(out.end(), o.begin(), o.end());
    }
    std::vector<uint8_t> tail(fin.pendingBytes());
    CHECK(fin.drain(tail.data(), tail.size()) == tail.size());
    out.insert(out.end(), tail.begin(), tail.end());
    return out;
}

TEST(front_role_has_no_latency_and_no_limiter_and_writes_float) {
    ParamMailbox box; box.publish(eqOn(12.f));   // +12 dB
    Engine front(&box, Role::kFront);
    CHECK(front.prepare(fmt(48000, 2, PcmEncoding::kPcm16), PcmEncoding::kFloat32));
    CHECK(front.latencyFrames() == 0 && front.pendingBytes() == 0);
    auto in = makeSignal(PcmEncoding::kPcm16, 2, 4800, 0.9, 48000, 440);
    CHECK(front.outputBytesFor(in.size()) == in.size() * 2);   // 16-bit -> 32-bit float
    std::vector<uint8_t> out(in.size() * 2);
    CHECK(front.process(in.data(), out.data(), in.size()) == out.size());
    double peak = 0;
    for (size_t i = 0; i < out.size() / 4; ++i) peak = std::max(peak, std::fabs(decode(PcmEncoding::kFloat32, &out[i * 4])));
    CHECK(peak > 3.0);   // 0.9 * 4 = 3.6: nothing clipped or limited here; that is the final limiter's job
    uint8_t d[8];
    CHECK(front.drain(d, sizeof d) == 0);
}

TEST(final_role_limits_everything_upstream_in_one_place) {
    for (PcmEncoding orig : {PcmEncoding::kPcm16, PcmEncoding::kPcm24, PcmEncoding::kFloat32}) {
        ParamMailbox box;                       // default params: no EQ, no gain: the limiter still protects the effects
        Engine front(&box, Role::kFront), fin(&box, Role::kFinal);
        CHECK(front.prepare(fmt(48000, 2, orig), PcmEncoding::kFloat32));
        CHECK(fin.prepare(fmt(48000, 2, PcmEncoding::kFloat32), orig));
        CHECK(fin.latencyFrames() == 192);
        auto in = makeSignal(orig, 2, 24000, 0.9, 48000, 220);
        auto out = runSplitChain(front, fin, in, 4.0, 1000 * 2 * bytesPerSample(orig));   // effects: x4 = 3.6 peak
        const size_t fb = 2 * bytesPerSample(orig);
        CHECK(out.size() == in.size() + 192 * fb);
        double peak = 0; size_t atFullScale = 0;
        for (size_t i = 0; i < out.size() / bytesPerSample(orig); ++i) {
            double v = std::fabs(decode(orig, &out[i * bytesPerSample(orig)]));
            peak = std::max(peak, v);
            if (v >= 0.9999) ++atFullScale;
        }
        CHECK(peak <= 0.98 + 1e-4);       // under the ceiling...
        CHECK(atFullScale == 0);          // ...and never hard-clipped on the way (no flat tops at full scale)
        CHECK(peak > 0.9);                // and not crushed either: loud, just under the ceiling
    }
}

TEST(split_chain_is_bit_exact_when_direct) {
    for (PcmEncoding orig : {PcmEncoding::kPcm16, PcmEncoding::kPcm24, PcmEncoding::kFloat32}) {
        ParamMailbox box;
        Params p = eqOn(6.f, {{1000.f, 12.f, 1.f}}); p.flags |= kFlagDirect; box.publish(p);
        Engine front(&box, Role::kFront), fin(&box, Role::kFinal);
        CHECK(front.prepare(fmt(44100, 2, orig), PcmEncoding::kFloat32));
        CHECK(fin.prepare(fmt(44100, 2, PcmEncoding::kFloat32), orig));
        std::vector<uint8_t> in(6000 * 2 * bytesPerSample(orig));
        std::mt19937 rng(5);
        for (size_t i = 0; i < in.size() / bytesPerSample(orig); ++i)
            encode(orig, &in[i * bytesPerSample(orig)], std::uniform_real_distribution<double>(-1.0, 0.999)(rng));
        auto out = runSplitChain(front, fin, in, 1.0, 777 * 2 * bytesPerSample(orig));
        const size_t fb = 2 * bytesPerSample(orig), L = fin.latencyFrames();
        CHECK(out.size() == in.size() + L * fb);
        CHECK(std::equal(in.begin(), in.end(), out.begin() + L * fb));   // int -> float -> int loses nothing
    }
}

TEST(final_role_is_transparent_below_the_ceiling_and_aligned_through_a_direct_toggle) {
    ParamMailbox box;
    Engine fin(&box, Role::kFinal);
    CHECK(fin.prepare(fmt(48000, 2, PcmEncoding::kFloat32), PcmEncoding::kFloat32));
    std::mt19937 rng(8);
    std::vector<uint8_t> src, out;
    auto feed = [&](size_t frames) {
        std::vector<uint8_t> in(frames * 8);
        for (size_t i = 0; i < frames * 2; ++i) encode(PcmEncoding::kFloat32, &in[i * 4], std::uniform_real_distribution<double>(-0.7, 0.7)(rng));
        std::vector<uint8_t> o(in.size());
        fin.process(in.data(), o.data(), in.size());
        src.insert(src.end(), in.begin(), in.end()); out.insert(out.end(), o.begin(), o.end());
    };
    feed(3000);
    Params d; d.flags = kFlagDirect; box.publish(d); feed(3000);     // Original quality on
    box.publish(Params{}); feed(3000);                               // and off again
    std::vector<uint8_t> tail(fin.pendingBytes()); fin.drain(tail.data(), tail.size());
    out.insert(out.end(), tail.begin(), tail.end());
    const size_t L = fin.latencyFrames();
    CHECK(out.size() == src.size() + L * 8);
    CHECK(std::equal(src.begin(), src.end(), out.begin() + L * 8));  // exact, across both toggles
}

TEST(prepare_rejects_a_bad_output_encoding_and_roles_report_their_latency) {
    ParamMailbox box;
    Engine e(&box, Role::kFinal);
    CHECK(!e.prepare(fmt(48000, 2, PcmEncoding::kFloat32), (PcmEncoding)77));
    CHECK(e.prepare(fmt(48000, 2, PcmEncoding::kFloat32)));      // same encoding in and out
    CHECK(e.outputBytesFor(800) == 800 && e.role() == Role::kFinal);
    Engine f(&box, Role::kFront);
    CHECK(f.prepare(fmt(96000, 6, PcmEncoding::kPcm24), PcmEncoding::kFloat32));
    CHECK(f.latencyFrames() == 0 && f.outputBytesFor(6 * 3 * 10) == 6 * 4 * 10);
}

int main(int argc, char** argv) {
    for (const Case& c : cases()) {
        if (argc > 1 && !std::strstr(c.name, argv[1])) continue;
        int before = g_failures;
        std::printf("[ RUN  ] %s\n", c.name);
        c.fn();
        std::printf("[ %s ] %s\n", g_failures == before ? " OK " : "FAIL", c.name);
    }
    std::printf("\n%d checks, %d failures\n", g_checks, g_failures);
    return g_failures ? 1 : 0;
}
