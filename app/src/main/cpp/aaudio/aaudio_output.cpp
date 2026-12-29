// Direct AAudio output. libaaudio is loaded at run time because the app also runs on Android 7 (API 24/25),
// which does not have it. Writes never block: the caller retries with whatever did not fit.
#include <dlfcn.h>
#include <jni.h>
#include <cstdint>

namespace {

struct Builder;
struct Stream;

constexpr int32_t kOk = 0;
constexpr int32_t kDirectionOutput = 0;
constexpr int32_t kSharingExclusive = 0;
constexpr int32_t kSharingShared = 1;
constexpr int32_t kPerformanceNone = 10;
constexpr int32_t kPerformanceLowLatency = 12;
constexpr int32_t kUsageMedia = 1;
constexpr int32_t kContentMusic = 2;

struct Api {
    int32_t (*createBuilder)(Builder**);
    void (*setDirection)(Builder*, int32_t);
    void (*setSharingMode)(Builder*, int32_t);
    void (*setSampleRate)(Builder*, int32_t);
    void (*setChannelCount)(Builder*, int32_t);
    void (*setFormat)(Builder*, int32_t);
    void (*setPerformanceMode)(Builder*, int32_t);
    void (*setCapacity)(Builder*, int32_t);
    void (*setUsage)(Builder*, int32_t);        // API 28, may be null
    void (*setContentType)(Builder*, int32_t);  // API 28, may be null
    int32_t (*openStream)(Builder*, Stream**);
    int32_t (*deleteBuilder)(Builder*);
    int32_t (*start)(Stream*);
    int32_t (*pause)(Stream*);
    int32_t (*stop)(Stream*);
    int32_t (*close)(Stream*);
    int32_t (*write)(Stream*, const void*, int32_t, int64_t);
    int64_t (*framesRead)(Stream*);
    int64_t (*framesWritten)(Stream*);
    int32_t (*sampleRate)(Stream*);
    int32_t (*format)(Stream*);
    int32_t (*channelCount)(Stream*);
    int32_t (*sharingMode)(Stream*);
    int32_t (*capacity)(Stream*);
    int32_t (*setBufferSize)(Stream*, int32_t);
    bool ok = false;
};

template <typename T>
bool load(void* lib, T& target, const char* name) {
    target = reinterpret_cast<T>(dlsym(lib, name));
    return target != nullptr;
}

const Api& api() {
    static const Api loaded = [] {
        Api a{};
        void* lib = dlopen("libaaudio.so", RTLD_NOW);
        if (lib == nullptr) return a;
        bool ok = load(lib, a.createBuilder, "AAudio_createStreamBuilder");
        ok &= load(lib, a.setDirection, "AAudioStreamBuilder_setDirection");
        ok &= load(lib, a.setSharingMode, "AAudioStreamBuilder_setSharingMode");
        ok &= load(lib, a.setSampleRate, "AAudioStreamBuilder_setSampleRate");
        ok &= load(lib, a.setChannelCount, "AAudioStreamBuilder_setChannelCount");
        ok &= load(lib, a.setFormat, "AAudioStreamBuilder_setFormat");
        ok &= load(lib, a.setPerformanceMode, "AAudioStreamBuilder_setPerformanceMode");
        ok &= load(lib, a.setCapacity, "AAudioStreamBuilder_setBufferCapacityInFrames");
        ok &= load(lib, a.openStream, "AAudioStreamBuilder_openStream");
        ok &= load(lib, a.deleteBuilder, "AAudioStreamBuilder_delete");
        ok &= load(lib, a.start, "AAudioStream_requestStart");
        ok &= load(lib, a.pause, "AAudioStream_requestPause");
        ok &= load(lib, a.stop, "AAudioStream_requestStop");
        ok &= load(lib, a.close, "AAudioStream_close");
        ok &= load(lib, a.write, "AAudioStream_write");
        ok &= load(lib, a.framesRead, "AAudioStream_getFramesRead");
        ok &= load(lib, a.framesWritten, "AAudioStream_getFramesWritten");
        ok &= load(lib, a.sampleRate, "AAudioStream_getSampleRate");
        ok &= load(lib, a.format, "AAudioStream_getFormat");
        ok &= load(lib, a.channelCount, "AAudioStream_getChannelCount");
        ok &= load(lib, a.sharingMode, "AAudioStream_getSharingMode");
        ok &= load(lib, a.capacity, "AAudioStream_getBufferCapacityInFrames");
        ok &= load(lib, a.setBufferSize, "AAudioStream_setBufferSizeInFrames");
        load(lib, a.setUsage, "AAudioStreamBuilder_setUsage");
        load(lib, a.setContentType, "AAudioStreamBuilder_setContentType");
        a.ok = ok;
        return a;
    }();
    return loaded;
}

Stream* stream(jlong handle) { return reinterpret_cast<Stream*>(handle); }

}  // namespace

#define FN(ret, name) extern "C" JNIEXPORT ret JNICALL Java_com_example_player_aaudio_AAudioNative_##name

FN(jboolean, nativeAvailable)(JNIEnv*, jclass) { return api().ok ? JNI_TRUE : JNI_FALSE; }

// Returns a handle, or 0 if the device would not open exactly this rate, format and channel count.
FN(jlong, nativeOpen)(JNIEnv*, jclass, jint rate, jint channels, jint format, jboolean exclusive) {
    const Api& a = api();
    Builder* builder = nullptr;
    if (!a.ok || a.createBuilder(&builder) != kOk) return 0;
    a.setDirection(builder, kDirectionOutput);
    a.setSharingMode(builder, exclusive ? kSharingExclusive : kSharingShared);
    a.setSampleRate(builder, rate);
    a.setChannelCount(builder, channels);
    a.setFormat(builder, format);
    // exclusive (MMAP) streams are normally only granted to low-latency requests
    a.setPerformanceMode(builder, exclusive ? kPerformanceLowLatency : kPerformanceNone);
    a.setCapacity(builder, rate / 4);
    if (a.setUsage != nullptr) a.setUsage(builder, kUsageMedia);
    if (a.setContentType != nullptr) a.setContentType(builder, kContentMusic);
    Stream* out = nullptr;
    const int32_t result = a.openStream(builder, &out);
    a.deleteBuilder(builder);
    if (result != kOk || out == nullptr) return 0;
    // no silent conversion: anything but what was asked for is refused
    if (a.sampleRate(out) != rate || a.format(out) != format || a.channelCount(out) != channels) {
        a.close(out);
        return 0;
    }
    // some exclusive streams only offer a few milliseconds, which music fed from a player cannot keep filled
    if (a.capacity(out) < rate / 25) {
        a.close(out);
        return 0;
    }
    // music does not need low latency, so use the whole buffer against dropouts
    a.setBufferSize(out, a.capacity(out));
    return reinterpret_cast<jlong>(out);
}

FN(jint, nativeStart)(JNIEnv*, jclass, jlong h) { return api().start(stream(h)); }
FN(jint, nativePause)(JNIEnv*, jclass, jlong h) { return api().pause(stream(h)); }

FN(void, nativeClose)(JNIEnv*, jclass, jlong h) {
    api().stop(stream(h));
    api().close(stream(h));
}

// Frames accepted (possibly 0), or a negative AAudio error.
FN(jint, nativeWrite)(JNIEnv* env, jclass, jlong h, jobject buffer, jint frames) {
    void* data = env->GetDirectBufferAddress(buffer);
    if (data == nullptr) return -1;
    return api().write(stream(h), data, frames, 0);
}

// Frames still waiting to be played, by the stream's own counters (which stay in step across underruns).
FN(jlong, nativePending)(JNIEnv*, jclass, jlong h) {
    const int64_t pending = api().framesWritten(stream(h)) - api().framesRead(stream(h));
    return pending > 0 ? pending : 0;
}
FN(jboolean, nativeIsExclusive)(JNIEnv*, jclass, jlong h) {
    return api().sharingMode(stream(h)) == kSharingExclusive ? JNI_TRUE : JNI_FALSE;
}
