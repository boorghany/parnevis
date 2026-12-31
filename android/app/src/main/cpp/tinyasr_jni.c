// JNI bridge to Telegram's tinyasr (https://github.com/dkaraush/tinyasr, Apache-2.0): on-device speech recognition.
// Built by android/offline/build-native.sh into app/src/main/jniLibs/<abi>/libtinyasr_jni.so.
#define _GNU_SOURCE
#include <jni.h>
#include <sched.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include "tinyasr.h"

static void throw_error(JNIEnv *env, const char *msg) {
    jclass c = (*env)->FindClass(env, "java/lang/IllegalStateException");
    if (c) (*env)->ThrowNew(env, c, msg);
}

static jstring json(JNIEnv *env, const char *s) { return s ? (*env)->NewStringUTF(env, s) : NULL; }

// Pins the calling thread to the big cores (cpu_capacity within 90% of the largest); returns how many (0: unknown).
JNIEXPORT jint JNICALL Java_local_voice2text_persiandictation_TinyAsr_pinToBigCores(JNIEnv *env, jclass cls) {
    int cap[CPU_SETSIZE], n = 0, max = 0, big = 0;
    for (; n < CPU_SETSIZE; n++) {
        char path[64];
        snprintf(path, sizeof path, "/sys/devices/system/cpu/cpu%d/cpu_capacity", n);
        FILE *f = fopen(path, "r");
        if (f == NULL) break;
        if (fscanf(f, "%d", &cap[n]) != 1) cap[n] = 0;
        fclose(f);
        if (cap[n] > max) max = cap[n];
    }
    cpu_set_t set;
    CPU_ZERO(&set);
    for (int i = 0; i < n; i++) if (max > 0 && cap[i] * 10 >= max * 9) { CPU_SET(i, &set); big++; }
    if (big > 0) sched_setaffinity(0, sizeof set, &set);
    return big;
}

JNIEXPORT jlong JNICALL Java_local_voice2text_persiandictation_TinyAsr_load(JNIEnv *env, jclass cls, jstring asr,
                                                                          jstring vad, jint threads) {
    const char *a = (*env)->GetStringUTFChars(env, asr, NULL);
    const char *v = (*env)->GetStringUTFChars(env, vad, NULL);
    char err[512] = "";
    tinyasr_models *m = tinyasr_load_file(a, v, err, sizeof err);
    (*env)->ReleaseStringUTFChars(env, asr, a);
    (*env)->ReleaseStringUTFChars(env, vad, v);
    if (m == NULL) { throw_error(env, err); return 0; }
    if (threads > 1) tinyasr_set_threads(m, (uint32_t)threads);
    return (jlong)(intptr_t)m;
}

JNIEXPORT void JNICALL Java_local_voice2text_persiandictation_TinyAsr_free(JNIEnv *env, jclass cls, jlong m) {
    tinyasr_free((tinyasr_models *)(intptr_t)m);
}

JNIEXPORT jlong JNICALL Java_local_voice2text_persiandictation_TinyAsr_sessionNew(JNIEnv *env, jclass cls, jlong m,
                                                                                jstring lang, jint beam) {
    const char *l = (*env)->GetStringUTFChars(env, lang, NULL);
    char err[512] = "";
    tinyasr_session *s = tinyasr_session_new((tinyasr_models *)(intptr_t)m, l, NULL, (uint32_t)beam, 0, err, sizeof err);
    (*env)->ReleaseStringUTFChars(env, lang, l);
    if (s == NULL) { throw_error(env, err); return 0; }
    return (jlong)(intptr_t)s;
}

// pcm: 16 kHz / 16-bit little-endian / mono, as the microphone gives it.
JNIEXPORT jstring JNICALL Java_local_voice2text_persiandictation_TinyAsr_sessionPush(JNIEnv *env, jclass cls, jlong s,
                                                                                   jbyteArray pcm, jint len) {
    size_t n = (size_t)len / 2;
    float *f = malloc((n ? n : 1) * sizeof(float));
    if (f == NULL) return NULL;
    jbyte *b = (*env)->GetPrimitiveArrayCritical(env, pcm, NULL);
    const unsigned char *u = (const unsigned char *)b;
    for (size_t i = 0; i < n; i++) f[i] = (int16_t)(u[2 * i] | (u[2 * i + 1] << 8)) / 32768.0f;
    (*env)->ReleasePrimitiveArrayCritical(env, pcm, b, JNI_ABORT);
    const char *out = tinyasr_session_push((tinyasr_session *)(intptr_t)s, f, n);
    free(f);
    return json(env, out);
}

JNIEXPORT jstring JNICALL Java_local_voice2text_persiandictation_TinyAsr_sessionFinish(JNIEnv *env, jclass cls, jlong s) {
    return json(env, tinyasr_session_finish((tinyasr_session *)(intptr_t)s));
}

JNIEXPORT void JNICALL Java_local_voice2text_persiandictation_TinyAsr_sessionFree(JNIEnv *env, jclass cls, jlong s) {
    tinyasr_session_free((tinyasr_session *)(intptr_t)s);
}
