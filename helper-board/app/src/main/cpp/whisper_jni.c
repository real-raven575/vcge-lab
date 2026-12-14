// The bridge between Helper Board and whisper.cpp: load a model, turn 16 kHz mono audio into text, free the model.
// Text comes back as UTF-8 bytes (Java's own string call can't take every character, like emoji).
#include <jni.h>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>
#include "whisper.h"

JNIEXPORT jlong JNICALL
Java_com_herdofhelpers_helperboard_Whisper_nativeInit(JNIEnv *env, jclass cls, jstring path) {
    const char *p = (*env)->GetStringUTFChars(env, path, NULL);
    struct whisper_context_params cp = whisper_context_default_params();
    cp.use_gpu = false;
    struct whisper_context *ctx = whisper_init_from_file_with_params(p, cp);
    (*env)->ReleaseStringUTFChars(env, path, p);
    return (jlong) (intptr_t) ctx;
}

JNIEXPORT void JNICALL
Java_com_herdofhelpers_helperboard_Whisper_nativeFree(JNIEnv *env, jclass cls, jlong handle) {
    if (handle) whisper_free((struct whisper_context *) (intptr_t) handle);
}

JNIEXPORT jbyteArray JNICALL
Java_com_herdofhelpers_helperboard_Whisper_nativeTranscribe(JNIEnv *env, jclass cls, jlong handle, jfloatArray audio,
                                                           jint threads, jstring prompt) {
    struct whisper_context *ctx = (struct whisper_context *) (intptr_t) handle;
    if (!ctx) return NULL;
    struct whisper_full_params p = whisper_full_default_params(WHISPER_SAMPLING_GREEDY);
    p.n_threads = threads;
    p.language = "en";
    p.translate = false;
    p.no_context = true;
    p.print_progress = false;
    p.print_realtime = false;
    p.print_special = false;
    p.print_timestamps = false;
    p.suppress_blank = true;
    const char *pr = prompt ? (*env)->GetStringUTFChars(env, prompt, NULL) : NULL;
    p.initial_prompt = pr;

    jsize n = (*env)->GetArrayLength(env, audio);
    jfloat *a = (*env)->GetFloatArrayElements(env, audio, NULL);
    int rc = whisper_full(ctx, p, a, n);
    (*env)->ReleaseFloatArrayElements(env, audio, a, JNI_ABORT);
    if (pr) (*env)->ReleaseStringUTFChars(env, prompt, pr);
    if (rc != 0) return NULL;

    int segs = whisper_full_n_segments(ctx);
    size_t len = 0;
    for (int i = 0; i < segs; i++) len += strlen(whisper_full_get_segment_text(ctx, i));
    char *buf = malloc(len + 1);
    if (!buf) return NULL;
    buf[0] = 0;
    for (int i = 0; i < segs; i++) strcat(buf, whisper_full_get_segment_text(ctx, i));
    jbyteArray out = (*env)->NewByteArray(env, (jsize) strlen(buf));
    (*env)->SetByteArrayRegion(env, out, 0, (jsize) strlen(buf), (const jbyte *) buf);
    free(buf);
    return out;
}
