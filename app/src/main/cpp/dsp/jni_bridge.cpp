// JNI surface of the native DSP core (Kotlin side: com.example.player.dsp.NativeDspJni).
//
// nativeProcess is the only call on the audio path. It does two direct-buffer lookups, bounds checks and one
// Engine::process; it never calls back into Java, never allocates and never throws.
#include <jni.h>

#include <cstring>
#include <new>

#include "engine.h"

using namespace mixtape::dsp;

namespace {

// Process-wide parameter block shared by every Engine (both crossfade decks follow the same settings).
// Function-local static: constructed once, thread-safely, and intentionally never destroyed.
ParamMailbox& sharedMailbox() {
    static ParamMailbox* box = new ParamMailbox();
    return *box;
}

// Error codes returned by nativeProcess (a non-negative value is the number of bytes written).
constexpr jint kErrBadArgs = -1;
constexpr jint kErrNotDirect = -2;
constexpr jint kErrBounds = -3;

inline Engine* asEngine(jlong h) { return reinterpret_cast<Engine*>(static_cast<intptr_t>(h)); }

}  // namespace

extern "C" {

JNIEXPORT jint JNICALL Java_com_example_player_dsp_NativeDspJni_nativeAbiVersion(JNIEnv*, jclass) {
    return static_cast<jint>(kAbiVersion);
}

/** [role]: 0 = full chain, 1 = front (gain + EQ), 2 = final (the one limiter). Anything else fails (returns 0). */
JNIEXPORT jlong JNICALL Java_com_example_player_dsp_NativeDspJni_nativeCreate(JNIEnv*, jclass, jint role) {
    if (role < 0 || role >= static_cast<jint>(kRoleCount)) return 0;
    Engine* e = new (std::nothrow) Engine(&sharedMailbox(), static_cast<Role>(role));
    return static_cast<jlong>(reinterpret_cast<intptr_t>(e));
}

JNIEXPORT void JNICALL Java_com_example_player_dsp_NativeDspJni_nativeDestroy(JNIEnv*, jclass, jlong handle) {
    delete asEngine(handle);
}

JNIEXPORT jboolean JNICALL Java_com_example_player_dsp_NativeDspJni_nativePrepare(
    JNIEnv*, jclass, jlong handle, jint sampleRate, jint channels, jint encoding, jint outEncoding) {
    Engine* e = asEngine(handle);
    if (!e || sampleRate <= 0 || channels <= 0) return JNI_FALSE;
    if (outEncoding < 0 || outEncoding > static_cast<jint>(PcmEncoding::kFloat32)) return JNI_FALSE;
    StreamFormat fmt;
    fmt.sampleRate = static_cast<uint32_t>(sampleRate);
    fmt.channels = static_cast<uint32_t>(channels);
    fmt.encoding = static_cast<PcmEncoding>(encoding);
    // outEncoding 0 (kInvalid) = same as the input
    return e->prepare(fmt, static_cast<PcmEncoding>(outEncoding)) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT void JNICALL Java_com_example_player_dsp_NativeDspJni_nativeReset(JNIEnv*, jclass, jlong handle) {
    if (Engine* e = asEngine(handle)) e->reset();
}

JNIEXPORT jint JNICALL Java_com_example_player_dsp_NativeDspJni_nativeProcess(
    JNIEnv* env, jclass, jlong handle, jobject input, jint inputOffset, jint byteCount, jobject output) {
    Engine* e = asEngine(handle);
    if (!e || !input || !output || inputOffset < 0 || byteCount < 0) return kErrBadArgs;

    auto* inBase = static_cast<uint8_t*>(env->GetDirectBufferAddress(input));
    auto* outBase = static_cast<uint8_t*>(env->GetDirectBufferAddress(output));
    if (!inBase || !outBase) return kErrNotDirect;

    const jlong inCap = env->GetDirectBufferCapacity(input);
    const jlong outCap = env->GetDirectBufferCapacity(output);
    if (inCap < 0 || outCap < 0) return kErrNotDirect;
    // the output may be a different size: a float -> 16-bit stage writes half as many bytes as it reads
    if (static_cast<jlong>(inputOffset) + static_cast<jlong>(byteCount) > inCap ||
        static_cast<jlong>(e->outputBytesFor(static_cast<size_t>(byteCount))) > outCap) return kErrBounds;

    return static_cast<jint>(e->process(inBase + inputOffset, outBase, static_cast<size_t>(byteCount)));
}

/**
 * End of stream: bytes still held in the look-ahead delay (0 when bypassed). Ask first, size the output buffer to
 * that, then call nativeDrain once.
 */
JNIEXPORT jint JNICALL Java_com_example_player_dsp_NativeDspJni_nativePendingBytes(JNIEnv*, jclass, jlong handle) {
    const Engine* e = asEngine(handle);
    if (!e) return 0;
    const size_t n = e->pendingBytes();
    return n > 0x7fffffffu ? 0 : static_cast<jint>(n);
}

/** Writes the audio still inside the look-ahead delay to the direct buffer [output]; returns the bytes written. */
JNIEXPORT jint JNICALL Java_com_example_player_dsp_NativeDspJni_nativeDrain(JNIEnv* env, jclass, jlong handle,
                                                                        jobject output, jint capacity) {
    Engine* e = asEngine(handle);
    if (!e || !output || capacity < 0) return kErrBadArgs;
    auto* outBase = static_cast<uint8_t*>(env->GetDirectBufferAddress(output));
    if (!outBase) return kErrNotDirect;
    const jlong outCap = env->GetDirectBufferCapacity(output);
    if (outCap < 0) return kErrNotDirect;
    if (capacity > outCap) return kErrBounds;
    return static_cast<jint>(e->drain(outBase, static_cast<size_t>(capacity)));
}

/** Diagnostics: fills [out] (a long[]) with up to kStatCount counters; returns how many were written. */
JNIEXPORT jint JNICALL Java_com_example_player_dsp_NativeDspJni_nativeGetStats(JNIEnv* env, jclass, jlong handle,
                                                                           jlongArray out) {
    const Engine* e = asEngine(handle);
    if (!e || !out) return 0;
    jsize room = env->GetArrayLength(out);
    uint64_t v[kStatCount];
    e->readStats(v);
    jlong tmp[kStatCount];
    jsize n = room < static_cast<jsize>(kStatCount) ? room : static_cast<jsize>(kStatCount);
    for (jsize i = 0; i < n; ++i) tmp[i] = static_cast<jlong>(v[i]);
    if (n > 0) env->SetLongArrayRegion(out, 0, n, tmp);
    return n;
}

/**
 * Control plane. [bands] holds [bandCount] quads (freqHz, gainDb, q, type) with type 0 = peaking, 1 = low shelf,
 * 2 = high shelf. Any thread, any time.
 * The values are sanitised and published through the lock-free mailbox; the audio thread picks them up at the
 * next block boundary.
 */
JNIEXPORT jboolean JNICALL Java_com_example_player_dsp_NativeDspJni_nativePublishParams(
    JNIEnv* env, jclass, jint flags, jfloat gainDb, jfloatArray bands, jint bandCount) {
    Params p;
    p.flags = static_cast<uint32_t>(flags);
    p.gainDb = gainDb;
    jint n = bandCount < 0 ? 0 : bandCount;
    if (n > static_cast<jint>(kMaxBands)) n = static_cast<jint>(kMaxBands);
    if (n > 0) {
        if (!bands || env->GetArrayLength(bands) < n * 4) return JNI_FALSE;
        jfloat buf[kMaxBands * 4];
        env->GetFloatArrayRegion(bands, 0, n * 4, buf);
        for (jint i = 0; i < n; ++i) {
            p.bands[i].freqHz = buf[i * 4];
            p.bands[i].gainDb = buf[i * 4 + 1];
            p.bands[i].q = buf[i * 4 + 2];
            const float t = buf[i * 4 + 3];  // out-of-range / NaN types are rejected by sanitize()
            p.bands[i].type = (t >= 0.f && t < 16.f) ? static_cast<uint32_t>(t) : 255u;
        }
    }
    p.bandCount = static_cast<uint32_t>(n);
    sharedMailbox().publish(p);
    return JNI_TRUE;
}

}  // extern "C"
