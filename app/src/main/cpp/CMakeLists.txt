cmake_minimum_required(VERSION 3.22.1)
project(mixtape_native LANGUAGES CXX)

option(MIXTAPE_WITH_DISCORD "Build the optional Discord Social SDK JNI bridge" OFF)
find_library(log-lib log)

# ---------------------------------------------------------------------------------------------------------------
# Optional Discord Social SDK bridge (built only when app/libs/discord_partner_sdk.aar is supplied)
# ---------------------------------------------------------------------------------------------------------------
if(MIXTAPE_WITH_DISCORD)
    find_package(discord_partner_sdk REQUIRED CONFIG)
    add_library(
        mixtape_discord
        SHARED
        mixtape_discord_jni.cpp
    )

    target_link_libraries(
        mixtape_discord
        discord_partner_sdk::discord_partner_sdk
        ${log-lib}
    )
    # Same 16 KB segment alignment as the other native libraries (Android 15+ devices with 16 KB pages).
    target_link_options(mixtape_discord PRIVATE -Wl,-z,max-page-size=16384)
endif()

# ---------------------------------------------------------------------------------------------------------------
# Native DSP core (PCM I/O, processing buffers, real-time-safe engine). No third-party dependencies, so it
# loads and works even when the Discord SDK is unavailable. Host-side tests: dsp/tests/run_tests.sh
# ---------------------------------------------------------------------------------------------------------------
add_library(
    mixtape_dsp
    SHARED
    dsp/engine.cpp
    dsp/stages.cpp
    dsp/jni_bridge.cpp
)

target_include_directories(mixtape_dsp PRIVATE dsp)
target_compile_features(mixtape_dsp PRIVATE cxx_std_17)
# Deliberately NO -ffast-math: the engine relies on NaN/Inf handling and reproducible results.
target_compile_options(mixtape_dsp PRIVATE -O2 -Wall -Wextra -fvisibility=hidden -fno-math-errno)
# Android 15+ devices may use 16 KB pages; keep the segment alignment valid on any NDK version.
target_link_options(mixtape_dsp PRIVATE -Wl,-z,max-page-size=16384)

# ---------------------------------------------------------------------------------------------------------------
# DSD (1-bit) -> float PCM decimator: Kaiser-windowed linear-phase FIR, no third-party dependencies.
# Host-side test: dsd/tests/run_tests.sh
# ---------------------------------------------------------------------------------------------------------------
add_library(
    mixtape_dsd
    SHARED
    dsd/DsdDecimator.cpp
    dsd/DsdJniBridge.cpp
)

target_include_directories(mixtape_dsd PRIVATE dsd)
target_compile_features(mixtape_dsd PRIVATE cxx_std_20)
target_compile_options(mixtape_dsd PRIVATE -O2 -Wall -Wextra -fvisibility=hidden -fno-math-errno)
target_link_options(mixtape_dsd PRIVATE -Wl,-z,max-page-size=16384)

# ---------------------------------------------------------------------------------------------------------------
# Direct AAudio output (experimental). libaaudio is opened with dlopen, so nothing extra is linked.
# ---------------------------------------------------------------------------------------------------------------
add_library(mixtape_aaudio SHARED aaudio/aaudio_output.cpp)
target_compile_features(mixtape_aaudio PRIVATE cxx_std_17)
target_compile_options(mixtape_aaudio PRIVATE -O2 -Wall -Wextra -fvisibility=hidden)
target_link_libraries(mixtape_aaudio ${CMAKE_DL_LIBS})
target_link_options(mixtape_aaudio PRIVATE -Wl,-z,max-page-size=16384)
