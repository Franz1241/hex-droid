// The least JNI a keyboard needs, to measure what this adds to the APK and to run check-imports.cmake on it.
#include "lingo.h"
#include <jni.h>

extern "C" JNIEXPORT jlong JNICALL Java_com_hex_droid_typing_Lingoboard_open(JNIEnv *env, jclass, jstring path, jint threads) {
    const char *name = env->GetStringUTFChars(path, nullptr);
    auto *lingo = new Lingo(name, threads);
    env->ReleaseStringUTFChars(path, name);
    if (lingo->ready()) return reinterpret_cast<jlong>(lingo);
    delete lingo;
    return 0;
}
extern "C" JNIEXPORT void JNICALL Java_com_hex_droid_typing_Lingoboard_close(JNIEnv *, jclass, jlong handle) {
    delete reinterpret_cast<Lingo *>(handle);
}
extern "C" JNIEXPORT jfloatArray JNICALL Java_com_hex_droid_typing_Lingoboard_run(JNIEnv *env, jclass, jlong handle, jintArray tokens, jint batch, jboolean keep) {
    const jsize count = env->GetArrayLength(tokens);
    std::vector<jint> ids(count);
    env->GetIntArrayRegion(tokens, 0, count, ids.data());
    std::vector<float> logits;
    if (!reinterpret_cast<Lingo *>(handle)->run(ids.data(), batch, count / batch, keep, logits)) return nullptr;
    jfloatArray out = env->NewFloatArray(jsize(logits.size()));
    if (out) env->SetFloatArrayRegion(out, 0, jsize(logits.size()), logits.data());
    return out;
}
