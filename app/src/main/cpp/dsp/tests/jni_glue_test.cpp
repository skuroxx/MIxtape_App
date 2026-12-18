// Exercises the JNI entry points against a fake JNIEnv (see run_tests.sh; uses a stand-in jni.h).
#include <jni.h>
#include <algorithm>
#include <cstdio>
#include <cstring>
#include <vector>

extern "C" {
jint Java_com_example_player_dsp_NativeDspJni_nativeAbiVersion(JNIEnv*, jclass);
jlong Java_com_example_player_dsp_NativeDspJni_nativeCreate(JNIEnv*, jclass, jint);
void Java_com_example_player_dsp_NativeDspJni_nativeDestroy(JNIEnv*, jclass, jlong);
jboolean Java_com_example_player_dsp_NativeDspJni_nativePrepare(JNIEnv*, jclass, jlong, jint, jint, jint, jint);
void Java_com_example_player_dsp_NativeDspJni_nativeReset(JNIEnv*, jclass, jlong);
jint Java_com_example_player_dsp_NativeDspJni_nativeProcess(JNIEnv*, jclass, jlong, jobject, jint, jint, jobject);
jboolean Java_com_example_player_dsp_NativeDspJni_nativePublishParams(JNIEnv*, jclass, jint, jfloat, jfloatArray, jint);
jint Java_com_example_player_dsp_NativeDspJni_nativeGetStats(JNIEnv*, jclass, jlong, jlongArray);
jint Java_com_example_player_dsp_NativeDspJni_nativePendingBytes(JNIEnv*, jclass, jlong);
jint Java_com_example_player_dsp_NativeDspJni_nativeDrain(JNIEnv*, jclass, jlong, jobject, jint);
}

struct FakeBuf : _jobject { void* addr; jlong cap; };
struct FakeArr : _jobject { std::vector<float> v; };
struct FakeLongs : _jobject { std::vector<jlong> v; };
struct Env : JNIEnv {
    void SetLongArrayRegion(jlongArray a, jsize s, jsize n, const jlong* b) override { auto* f = static_cast<FakeLongs*>(a); for (jsize i = 0; i < n; ++i) f->v[s + i] = b[i]; }
    void* GetDirectBufferAddress(jobject o) override { return static_cast<FakeBuf*>(o)->addr; }
    jlong GetDirectBufferCapacity(jobject o) override { return static_cast<FakeBuf*>(o)->cap; }
    jsize GetArrayLength(jarray a) override { if (auto* l = dynamic_cast<FakeLongs*>(a)) return (jsize)l->v.size(); return (jsize)static_cast<FakeArr*>(a)->v.size(); }
    void GetFloatArrayRegion(jfloatArray a, jsize s, jsize n, jfloat* b) override { std::memcpy(b, static_cast<FakeArr*>(a)->v.data() + s, n * 4); }
};
static int fails = 0;
#define CHECK(c) do { if (!(c)) { ++fails; std::printf("FAIL line %d: %s\n", __LINE__, #c); } } while (0)

int main() {
    Env env; jclass cls = nullptr;
    using namespace std;
    CHECK(Java_com_example_player_dsp_NativeDspJni_nativeAbiVersion(&env, cls) == 5);
    CHECK(Java_com_example_player_dsp_NativeDspJni_nativeCreate(&env, cls, 3) == 0);    // bad role
    CHECK(Java_com_example_player_dsp_NativeDspJni_nativeCreate(&env, cls, -1) == 0);
    jlong h = Java_com_example_player_dsp_NativeDspJni_nativeCreate(&env, cls, 0);       // role 0: the full chain
    CHECK(h != 0);
    CHECK(!Java_com_example_player_dsp_NativeDspJni_nativePrepare(&env, cls, h, 44100, 2, 99, 0));   // bad encoding
    CHECK(!Java_com_example_player_dsp_NativeDspJni_nativePrepare(&env, cls, 0, 44100, 2, 1, 0));    // null handle
    CHECK(!Java_com_example_player_dsp_NativeDspJni_nativePrepare(&env, cls, h, 44100, 2, 1, 9));   // bad output encoding
    CHECK(Java_com_example_player_dsp_NativeDspJni_nativePrepare(&env, cls, h, 44100, 2, 1, 0));

    std::vector<int16_t> in(2000), out(2000, 7);
    for (size_t i = 0; i < in.size(); ++i) in[i] = (int16_t)(i * 31);
    FakeBuf bi, bo; bi.addr = in.data(); bi.cap = in.size() * 2; bo.addr = out.data(); bo.cap = out.size() * 2;
    auto P = [&](jlong hh, jobject i, jint off, jint n, jobject o) { return Java_com_example_player_dsp_NativeDspJni_nativeProcess(&env, cls, hh, i, off, n, o); };

    CHECK(P(h, &bi, 0, 4000, &bo) == 4000);
    // bypass: exact bytes, delayed by the fixed 4 ms (176 frames = 352 int16 at 44.1 kHz stereo), same as processing
    CHECK(std::all_of(out.begin(), out.begin() + 352, [](int16_t v) { return v == 0; }));
    CHECK(std::equal(in.begin(), in.end() - 352, out.begin() + 352));
    CHECK(P(h, &bi, 400, 400, &bo) == 400);              // offset honoured: the next 100 frames are the ones the delay still held
    CHECK(std::memcmp(out.data(), (char*)in.data() + (1000 - 176) * 4, 400) == 0);
    CHECK(P(0, &bi, 0, 4, &bo) == -1);                   // bad handle
    CHECK(P(h, nullptr, 0, 4, &bo) == -1);
    CHECK(P(h, &bi, -1, 4, &bo) == -1);
    CHECK(P(h, &bi, 0, -4, &bo) == -1);
    FakeBuf heap; heap.addr = nullptr; heap.cap = -1;     // what JNI reports for a non-direct buffer
    CHECK(P(h, &heap, 0, 4, &bo) == -2);
    CHECK(P(h, &bi, 0, 4, &heap) == -2);
    CHECK(P(h, &bi, 3000, 2000, &bo) == -3);             // input overrun
    CHECK(P(h, &bi, 0, 4001, &bo) == -3);                // exceeds input capacity
    FakeBuf small; small.addr = out.data(); small.cap = 100;
    CHECK(P(h, &bi, 0, 200, &small) == -3);              // output too small
    CHECK(P(h, &bi, 0, 0, &bo) == 0);                    // empty is fine

    // publish: bad array, oversize count, and a real update that switches processing on
    FakeArr arr; arr.v = {1000.f, 6.f, 1.f, 0.f};
    CHECK(Java_com_example_player_dsp_NativeDspJni_nativePublishParams(&env, cls, 2, 0.f, &arr, 1));
    CHECK(!Java_com_example_player_dsp_NativeDspJni_nativePublishParams(&env, cls, 2, 0.f, &arr, 2));  // array too short (needs 8 floats)
    CHECK(!Java_com_example_player_dsp_NativeDspJni_nativePublishParams(&env, cls, 2, 0.f, nullptr, 1));
    CHECK(Java_com_example_player_dsp_NativeDspJni_nativePublishParams(&env, cls, 2, 0.f, nullptr, 0));
    Java_com_example_player_dsp_NativeDspJni_nativePublishParams(&env, cls, 2, 0.f, &arr, 1);
    Java_com_example_player_dsp_NativeDspJni_nativeReset(&env, cls, h);  // flush: snap to new params, no fade
    for (size_t i = 0; i < in.size(); ++i) in[i] = (int16_t)(8000 * ((i / 2) % 20 < 10 ? 1 : -1));
    CHECK(P(h, &bi, 0, 4000, &bo) == 4000);
    CHECK(in != out);                                    // EQ now actually changes the audio
    FakeLongs stats; stats.v.assign(15, -1);
    CHECK(Java_com_example_player_dsp_NativeDspJni_nativeGetStats(&env, cls, h, &stats) == 12);  // kStatCount
    CHECK(stats.v[0] > 0 && stats.v[2] > 0 && stats.v[1] > 0);   // frames in / processed / bypassed (earlier calls)
    CHECK(stats.v[7] == 1 && stats.v[12] == -1);                 // one active filter; never writes past kStatCount
    CHECK(stats.v[11] == 176);                                   // latency: the 4 ms look-ahead at 44.1 kHz (constant)
    FakeLongs tiny; tiny.v.assign(3, -1);
    CHECK(Java_com_example_player_dsp_NativeDspJni_nativeGetStats(&env, cls, h, &tiny) == 3);     // honours a short array
    CHECK(Java_com_example_player_dsp_NativeDspJni_nativeGetStats(&env, cls, 0, &stats) == 0);    // bad handle
    // End of stream: the audio still inside the look-ahead delay comes out through nativeDrain, once.
    jint pending = Java_com_example_player_dsp_NativeDspJni_nativePendingBytes(&env, cls, h);
    CHECK(pending == 176 * 4);                                                  // 176 frames x 2 ch x int16
    CHECK(Java_com_example_player_dsp_NativeDspJni_nativePendingBytes(&env, cls, 0) == 0);
    std::vector<int16_t> tail(pending / 2, 5);
    FakeBuf bt; bt.addr = tail.data(); bt.cap = pending;
    CHECK(Java_com_example_player_dsp_NativeDspJni_nativeDrain(&env, cls, h, &bt, pending - 4) == 0);   // too small: refused
    CHECK(Java_com_example_player_dsp_NativeDspJni_nativeDrain(&env, cls, h, &bt, pending + 4) == -3);  // beyond the buffer
    CHECK(Java_com_example_player_dsp_NativeDspJni_nativeDrain(&env, cls, h, nullptr, pending) == -1);
    CHECK(Java_com_example_player_dsp_NativeDspJni_nativeDrain(&env, cls, 0, &bt, pending) == -1);
    CHECK(Java_com_example_player_dsp_NativeDspJni_nativeDrain(&env, cls, h, &heap, pending) == -2);
    CHECK(Java_com_example_player_dsp_NativeDspJni_nativeDrain(&env, cls, h, &bt, pending) == pending);
    CHECK(Java_com_example_player_dsp_NativeDspJni_nativePendingBytes(&env, cls, h) == 0);               // drained
    CHECK(Java_com_example_player_dsp_NativeDspJni_nativeDrain(&env, cls, h, &bt, pending) == 0);        // and not twice
    // Split roles through the glue: a front engine turns 16-bit into float (twice the bytes), a final engine turns it back.
    {
        jlong f = Java_com_example_player_dsp_NativeDspJni_nativeCreate(&env, cls, 1), g = Java_com_example_player_dsp_NativeDspJni_nativeCreate(&env, cls, 2);
        CHECK(f != 0 && g != 0);
        CHECK(Java_com_example_player_dsp_NativeDspJni_nativePrepare(&env, cls, f, 48000, 2, 1, 4));   // 16-bit -> float
        CHECK(Java_com_example_player_dsp_NativeDspJni_nativePrepare(&env, cls, g, 48000, 2, 4, 1));   // float -> 16-bit
        Java_com_example_player_dsp_NativeDspJni_nativePublishParams(&env, cls, 1, 0.f, nullptr, 0);   // Direct: untouched samples
        Java_com_example_player_dsp_NativeDspJni_nativeReset(&env, cls, f);
        Java_com_example_player_dsp_NativeDspJni_nativeReset(&env, cls, g);
        std::vector<int16_t> s16(800), back(800, 0); std::vector<float> mid(800, 9.f);
        for (size_t i = 0; i < s16.size(); ++i) s16[i] = (int16_t)(i * 37 - 14000);
        FakeBuf bs, bm, bb, smallMid;
        bs.addr = s16.data(); bs.cap = 1600; bm.addr = mid.data(); bm.cap = 3200; bb.addr = back.data(); bb.cap = 1600;
        smallMid.addr = mid.data(); smallMid.cap = 1600;                                               // too small for float output
        CHECK(P(f, &bs, 0, 1600, &smallMid) == -3);
        CHECK(P(f, &bs, 0, 1600, &bm) == 3200);                                                        // wrote 2x the bytes
        CHECK(mid[5] == (float)s16[5] / 32768.f);
        CHECK(P(g, &bm, 0, 3200, &bb) == 1600);                                                        // and half again
        CHECK(Java_com_example_player_dsp_NativeDspJni_nativePendingBytes(&env, cls, g) == 192 * 2 * 2);   // 16-bit output bytes
        CHECK(std::equal(s16.begin(), s16.end() - 384, back.begin() + 384));                           // delayed by 192 frames, exact
        Java_com_example_player_dsp_NativeDspJni_nativeDestroy(&env, cls, f);
        Java_com_example_player_dsp_NativeDspJni_nativeDestroy(&env, cls, g);
    }
    Java_com_example_player_dsp_NativeDspJni_nativeDestroy(&env, cls, h);
    Java_com_example_player_dsp_NativeDspJni_nativeDestroy(&env, cls, 0);  // harmless
    std::printf(fails ? "JNI glue: %d FAILURES\n" : "JNI glue: all checks passed\n", fails);
    return fails != 0;
}
