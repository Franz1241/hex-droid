// What libhexnpu.so has besides hexspeech.cpp: getting the NPU ready, checking that it hears right, and saying how its one
// session stands (session.h).
#include <android/log.h>
#include <jni.h>

#include <htp-drv.h>

#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <exception>
#include <stdexcept>
#include <string>

#include "self-check.h"
#include "self-check.inc"
#include "session.h"

// Whether this is the NPU's own process, com.hex.droid:npu (AndroidManifest.xml). Only it may open a session: it does
// nothing else, so it can be ended at any moment, which is how a session ends. The keyboard's process never would be.
bool hex_npu_worker() {
    char name[256] = {};
    if (FILE *file = fopen("/proc/self/cmdline", "re")) {
        const size_t read = fread(name, 1, sizeof(name) - 1, file);
        name[read] = 0;
        fclose(file);
    }
    const char *colon = strrchr(name, ':'); // the first string of cmdline, the process's name
    return colon && strcmp(colon, ":npu") == 0;
}

// Before the first load, and again by it: what ggml-hexagon reads from the environment when its session opens, and what
// it does when it fails.
void hex_npu_setup() {
    static const bool once = [] {
        // What the DSP is asked to hold for as long as the session is open, which is as long as this process lives
        // (htp/main.c, htp_power_profiles): it may not sleep, HVX and HMX stay powered, and its clocks stay between two
        // corners. ggml's default, burst, pins them at the top. low_balanced keeps them between NOM and NOM+, with HMX at
        // NOM: the lowest profile measured, 752 ms for large-v3-turbo's encoder (large-v3's is the same) where
        // high_performance, at TURBO and above, took 626 (benchmark/acceleration.md). No profile lets the DSP sleep
        // between dictations (llama.cpp #35320): ending the process does.
        setenv("GGML_HEXAGON_POWER_MODE", "low_balanced", 1);
        // ggml ends the process when the DSP fails under it. Thrown instead, it ends the load, the check or the decode,
        // which return nothing; the session is FAILED from then on and what it shares with the DSP is left alone.
        ggml_set_abort_callback([](const char *message) {
            hex_npu::fail();
            __android_log_print(ANDROID_LOG_ERROR, "HexNpu", "%s", message);
            if (std::uncaught_exceptions() == 0) throw std::runtime_error(message);
        });
        // ggml-hexagon's own lines, in every build: the session it opened, its power mode, what failed. They name sizes,
        // error codes and this app's own folder, never audio or text. whisper.cpp's and the rest of ggml's stay unwritten.
        whisper_log_set([](ggml_log_level level, const char *text, void *) {
            if (level < GGML_LOG_LEVEL_INFO || level == GGML_LOG_LEVEL_CONT || strncmp(text, "ggml-hex", 8) != 0) return;
            __android_log_print(level >= GGML_LOG_LEVEL_ERROR ? ANDROID_LOG_ERROR : level == GGML_LOG_LEVEL_WARN ? ANDROID_LOG_WARN
                                                              : ANDROID_LOG_INFO, "HexNpu", "%s", text);
        }, nullptr);
        return true;
    }();
    (void)once;
}

// The Hexagon version of this phone's NPU (75: Snapdragon 8 Gen 3), or 0 when it has none this library can ask. It opens
// the phone's FastRPC device, though no session: asked in the NPU's process, like everything else here.
extern "C" JNIEXPORT jint JNICALL
Java_com_hex_droid_speech_WhisperNpu_version(JNIEnv *, jobject) {
    int version = 0;
    return htpdrv_get_arch(CDSP_DOMAIN_ID, &version) == AEE_SUCCESS ? version : 0;
}

// Names the folder with the DSP's library. Once, before the load: ggml-hexagon reads its settings then.
extern "C" JNIEXPORT void JNICALL
Java_com_hex_droid_speech_WhisperNpu_prepare(JNIEnv *env, jobject, jstring folder) {
    const char *path = env->GetStringUTFChars(folder, nullptr);
    if (!path) return;
    setenv("GGML_HEXAGON_LIBHTP_DIR", path, 1);
    env->ReleaseStringUTFChars(folder, path);
    hex_npu_setup();
}

// How alike the encoder's output is to a CPU's for the model in WhisperModel's order, in thousandths, or -1 when the encode
// failed. One encode of ten seconds of sound and one decoded token. It is the first work the DSP is given: the load only
// opens the session and copies the weights into shared memory, and this maps them on the DSP and sets the graph up.
extern "C" JNIEXPORT jint JNICALL
Java_com_hex_droid_speech_WhisperNpu_check(JNIEnv *, jobject, jlong handle, jint model, jint threads) {
    try {
        std::lock_guard<std::mutex> session(hex_npu::mutex);
        auto ctx = reinterpret_cast<whisper_context *>(handle);
        if (!hex_npu::usable(ctx) || model < 0 || model >= static_cast<jint>(std::size(kExpected))) return -1;
        float got[kSamples];
        if (!check_encode(ctx, std::clamp<int>(threads, 1, 8), model == 0 ? 512 : 0, got, hex_npu::broken)) return -1;
        return static_cast<jint>(std::lround(alike(got, kExpected[model]) * 1000));
    } catch (...) {
        return -1;
    }
}

// How the session stands (session.h): 0 fresh, 1 loaded, 2 ended, 3 failed, 4 lost, 5 not the NPU's process. Never waits,
// so it answers while a decode runs. Anything but 0 and 1 is final for this process.
extern "C" JNIEXPORT jint JNICALL
Java_com_hex_droid_speech_WhisperNpu_state(JNIEnv *, jobject) { return hex_npu::state.load(); }

// Whether the DSP stopped answering with work in its hands (state 4). It may still be reading and writing the shared
// buffers, which only this process's end takes from it safely.
extern "C" JNIEXPORT jboolean JNICALL
Java_com_hex_droid_speech_WhisperNpu_lost(JNIEnv *, jobject) { return hex_npu::state.load() == hex_npu::LOST; }

// The bytes of memory shared with the DSP now: the model's weights, the queue and, during a decode, its state.
extern "C" JNIEXPORT jlong JNICALL
Java_com_hex_droid_speech_WhisperNpu_shared(JNIEnv *, jobject) { return static_cast<jlong>(hex_npu::reserved.load()); }
