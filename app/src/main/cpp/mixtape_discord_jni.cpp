#include <jni.h>
#include <android/log.h>
#include <cstdint>
#include <memory>
#include <mutex>
#include <optional>
#include <string>

#define DISCORDPP_IMPLEMENTATION
#include <discordpp.h>

namespace {

constexpr const char* kLogTag = "MixtapeDiscordJNI";

JavaVM* g_jvm = nullptr;
std::mutex g_client_mutex;
std::unique_ptr<discordpp::Client> g_client;

std::string JStringToStdString(JNIEnv* env, jstring jstr) {
    if (!jstr) return {};
    const char* utf = env->GetStringUTFChars(jstr, nullptr);
    if (!utf) return {};
    std::string out(utf);
    env->ReleaseStringUTFChars(jstr, utf);
    return out;
}

void NotifyPresenceResult(jobject callback_global, bool success, const std::string& error_msg) {
    if (!callback_global || !g_jvm) return;
    JNIEnv* env = nullptr;
    bool attached = false;
    jint status = g_jvm->GetEnv(reinterpret_cast<void**>(&env), JNI_VERSION_1_6);
    if (status == JNI_EDETACHED) {
        if (g_jvm->AttachCurrentThread(&env, nullptr) != JNI_OK || !env) {
            return;
        }
        attached = true;
    } else if (status != JNI_OK || !env) {
        return;
    }

    jclass cls = env->GetObjectClass(callback_global);
    if (cls) {
        jmethodID mid = env->GetMethodID(cls, "onPresenceResult", "(ZLjava/lang/String;)V");
        if (mid) {
            jstring jerr = error_msg.empty() ? nullptr : env->NewStringUTF(error_msg.c_str());
            env->CallVoidMethod(callback_global, mid, success ? JNI_TRUE : JNI_FALSE, jerr);
            if (jerr) env->DeleteLocalRef(jerr);
        }
        env->DeleteLocalRef(cls);
    }

    if (env->ExceptionCheck()) {
        env->ExceptionClear();
    }
    env->DeleteGlobalRef(callback_global);
    if (attached) {
        g_jvm->DetachCurrentThread();
    }
}

}  // namespace

extern "C" JNIEXPORT jint JNICALL JNI_OnLoad(JavaVM* vm, void*) {
    g_jvm = vm;
    return JNI_VERSION_1_6;
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_example_integrations_discord_SocialSdkNativeBridge_nativeCreateClient(
    JNIEnv*,
    jobject,
    jlong application_id
) {
    if (application_id <= 0) return JNI_FALSE;
    std::lock_guard<std::mutex> lock(g_client_mutex);
    if (g_client) {
        g_client->SetApplicationId(static_cast<uint64_t>(application_id));
        return JNI_TRUE;
    }

    discordpp::ClientCreateOptions options;
    options.SetExperimentalAndroidPreventCommsForBluetooth(true);

    auto client = std::make_unique<discordpp::Client>(std::move(options));
    client->SetApplicationId(static_cast<uint64_t>(application_id));
    g_client = std::move(client);
    __android_log_print(ANDROID_LOG_INFO, kLogTag, "Created Discord Social SDK client");
    return JNI_TRUE;
}

extern "C" JNIEXPORT void JNICALL
Java_com_example_integrations_discord_SocialSdkNativeBridge_nativeDestroyClient(
    JNIEnv*,
    jobject
) {
    std::lock_guard<std::mutex> lock(g_client_mutex);
    if (g_client) {
        g_client->ClearRichPresence();
        g_client->Disconnect();
        g_client.reset();
        discordpp::RunCallbacks();
    }
}

extern "C" JNIEXPORT void JNICALL
Java_com_example_integrations_discord_SocialSdkNativeBridge_nativeRunCallbacks(
    JNIEnv*,
    jobject
) {
    std::lock_guard<std::mutex> lock(g_client_mutex);
    discordpp::RunCallbacks();
}

extern "C" JNIEXPORT void JNICALL
Java_com_example_integrations_discord_SocialSdkNativeBridge_nativeClearRichPresence(
    JNIEnv*,
    jobject
) {
    std::lock_guard<std::mutex> lock(g_client_mutex);
    if (g_client) {
        g_client->ClearRichPresence();
    }
}

extern "C" JNIEXPORT void JNICALL
Java_com_example_integrations_discord_SocialSdkNativeBridge_nativeUpdateRichPresence(
    JNIEnv* env,
    jobject,
    jstring j_app_name,
    jstring j_details,
    jstring j_state,
    jstring j_large_image_url,
    jstring j_large_text,
    jlong start_ms,
    jlong end_ms,
    jobject j_callback
) {
    std::string app_name = JStringToStdString(env, j_app_name);
    std::string details = JStringToStdString(env, j_details);
    std::string state = JStringToStdString(env, j_state);
    std::string large_image = JStringToStdString(env, j_large_image_url);
    std::string large_text = JStringToStdString(env, j_large_text);
    jobject callback_global = j_callback ? env->NewGlobalRef(j_callback) : nullptr;

    std::lock_guard<std::mutex> lock(g_client_mutex);
    if (!g_client) {
        NotifyPresenceResult(callback_global, false, "Discord client not initialized");
        return;
    }

    discordpp::Activity activity;
    activity.SetType(discordpp::ActivityTypes::Listening);
    activity.SetStatusDisplayType(discordpp::StatusDisplayTypes::Details);
    if (!app_name.empty()) {
        activity.SetName(app_name);
    }
    if (!details.empty()) {
        activity.SetDetails(details);
    }
    if (!state.empty()) {
        activity.SetState(state);
    }

    if (!large_image.empty() || !large_text.empty()) {
        discordpp::ActivityAssets assets;
        if (!large_image.empty()) {
            assets.SetLargeImage(large_image);
        }
        if (large_text.size() >= 2) {
            assets.SetLargeText(large_text);
        }
        activity.SetAssets(std::move(assets));
    }

    // shown to other people on the profile card; Discord never shows your own buttons to you
    discordpp::ActivityButton get_app;
    get_app.SetLabel("Get Mixtape");
    get_app.SetUrl("https://1ff734e3.mixtape-web-aju.pages.dev/");
    activity.AddButton(std::move(get_app));

    if (start_ms > 0 || end_ms > 0) {
        discordpp::ActivityTimestamps timestamps;
        if (start_ms > 0) {
            timestamps.SetStart(static_cast<uint64_t>(start_ms));
        }
        if (end_ms > 0) {
            timestamps.SetEnd(static_cast<uint64_t>(end_ms));
        }
        activity.SetTimestamps(std::move(timestamps));
    }

    g_client->UpdateRichPresence(
        std::move(activity),
        [callback_global](discordpp::ClientResult result) {
            const bool ok = result.Successful();
            const std::string err = ok ? std::string() : result.ToString();
            NotifyPresenceResult(callback_global, ok, err);
        }
    );
}
