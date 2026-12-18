// Minimal stand-in for the NDK's jni.h: only what jni_bridge.cpp uses. Signatures match the real header.
#pragma once
#include <cstdint>
typedef int32_t jint; typedef int64_t jlong; typedef uint8_t jboolean; typedef float jfloat; typedef jint jsize;
struct _jobject { virtual ~_jobject() = default; }; typedef _jobject* jobject; typedef jobject jclass; typedef jobject jarray; typedef jarray jfloatArray; typedef jarray jlongArray;
#define JNI_TRUE 1
#define JNI_FALSE 0
#define JNIEXPORT __attribute__((visibility("default")))
#define JNICALL
struct JNIEnv {
    virtual void* GetDirectBufferAddress(jobject) = 0;
    virtual jlong GetDirectBufferCapacity(jobject) = 0;
    virtual jsize GetArrayLength(jarray) = 0;
    virtual void SetLongArrayRegion(jlongArray, jsize, jsize, const jlong*) = 0;
    virtual void GetFloatArrayRegion(jfloatArray, jsize, jsize, jfloat*) = 0;
};
