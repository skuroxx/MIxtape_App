#!/usr/bin/env bash
# Host-side verification of the native DSP core (needs only g++). Run from anywhere.
#   ./run_tests.sh            ASan+UBSan run, TSan run, optimised run
set -euo pipefail
cd "$(dirname "$0")"
CXX=${CXX:-g++}
FLAGS="-std=c++17 -Wall -Wextra -Wno-mismatched-new-delete -Wno-tsan -g -pthread"
SRC="dsp_tests.cpp ../engine.cpp ../stages.cpp"
echo "== ASan + UBSan =="; $CXX $FLAGS -O1 -fsanitize=address,undefined -fno-sanitize-recover=undefined $SRC -o /tmp/dsp_asan && /tmp/dsp_asan
echo "== TSan (mailbox / engine concurrency) =="; $CXX $FLAGS -O1 -fsanitize=thread $SRC -o /tmp/dsp_tsan && /tmp/dsp_tsan mailbox
echo "== optimised =="; $CXX -std=c++17 -O2 -pthread $SRC -o /tmp/dsp_opt && /tmp/dsp_opt
# JNI glue: uses stub/jni.h, a minimal stand-in for the NDK header (only what jni_bridge.cpp calls), so no Android SDK is needed.
echo "== JNI glue =="
$CXX -std=c++17 -O1 -g -Wno-tsan -fsanitize=address,undefined -Istub jni_glue_test.cpp ../jni_bridge.cpp ../engine.cpp ../stages.cpp -o /tmp/dsp_jni && /tmp/dsp_jni
