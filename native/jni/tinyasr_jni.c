/*
 * Qeyvacy – Passwort-Manager für GrapheneOS
 * GPL v3 – siehe LICENSE
 *
 * Dünne JNI-Brücke zu TinyASR. Alle Aufrufe kommen von einem einzigen Thread (siehe TinyEngine.kt).
 */
#define _GNU_SOURCE
#include <jni.h>
#include <sched.h>
#include <stdio.h>
#include <string.h>
#include "tinyasr.h"

#define FN(name) Java_at_qeyvacy_app_voice_TinyAsr_##name

/* Aufrufenden Thread auf die schnellen Kerne legen; liefert deren Anzahl (0 = unbekannt). */
static int pin_to_big_cores(void) {
    int cap[CPU_SETSIZE], n = 0, max = 0, big = 0;
    for (; n < CPU_SETSIZE; n++) {
        char path[80];
        snprintf(path, sizeof path, "/sys/devices/system/cpu/cpu%d/cpu_capacity", n);
        FILE *f = fopen(path, "r");
        if (f == NULL) break;
        if (fscanf(f, "%d", &cap[n]) != 1) cap[n] = 0;
        fclose(f);
        if (cap[n] > max) max = cap[n];
    }
    cpu_set_t set;
    CPU_ZERO(&set);
    for (int i = 0; i < n; i++)
        if (max > 0 && cap[i] * 10 >= max * 9) {
            CPU_SET(i, &set);
            big++;
        }
    if (big > 0 && sched_setaffinity(0, sizeof set, &set) != 0) return 0;
    return big;
}

/* Als Bytes statt NewStringUTF: JSON ist echtes UTF-8, Java erwartet dort eine Sonderform. */
static jbyteArray bytes(JNIEnv *env, const char *s) {
    if (s == NULL) return NULL;
    jsize n = (jsize) strlen(s);
    jbyteArray a = (*env)->NewByteArray(env, n);
    if (a != NULL) (*env)->SetByteArrayRegion(env, a, 0, n, (const jbyte *) s);
    return a;
}

JNIEXPORT jlong JNICALL FN(load)(JNIEnv *env, jobject self, jstring asr, jstring vad) {
    (void) self;
    const char *a = (*env)->GetStringUTFChars(env, asr, NULL);
    if (a == NULL) return 0;
    const char *v = (*env)->GetStringUTFChars(env, vad, NULL);
    if (v == NULL) {
        (*env)->ReleaseStringUTFChars(env, asr, a);
        return 0;
    }
    char err[256] = {0};
    tinyasr_models *m = tinyasr_load_file(a, v, err, sizeof err);
    (*env)->ReleaseStringUTFChars(env, vad, v);
    (*env)->ReleaseStringUTFChars(env, asr, a);
    if (m == NULL) return 0;
    int big = pin_to_big_cores();
    if (big > 4) big = 4;
    tinyasr_set_threads(m, big > 0 ? (uint32_t) big : 1);
    return (jlong) (intptr_t) m;
}

JNIEXPORT void JNICALL FN(free)(JNIEnv *env, jobject self, jlong m) {
    (void) env; (void) self;
    tinyasr_free((tinyasr_models *) (intptr_t) m);
}

JNIEXPORT jlong JNICALL FN(sessionNew)(JNIEnv *env, jobject self, jlong m, jstring lang) {
    (void) self;
    const char *l = (*env)->GetStringUTFChars(env, lang, NULL);
    if (l == NULL) return 0;
    char err[256] = {0};
    tinyasr_session *s = tinyasr_session_new((const tinyasr_models *) (intptr_t) m, l, NULL, 0, 0, err, sizeof err);
    (*env)->ReleaseStringUTFChars(env, lang, l);
    return (jlong) (intptr_t) s;
}

JNIEXPORT jbyteArray JNICALL FN(sessionPush)(JNIEnv *env, jobject self, jlong s, jfloatArray pcm) {
    (void) self;
    if (s == 0 || pcm == NULL) return NULL;
    jsize n = (*env)->GetArrayLength(env, pcm);
    jfloat *p = (*env)->GetFloatArrayElements(env, pcm, NULL);
    if (p == NULL) return NULL;
    const char *json = tinyasr_session_push((tinyasr_session *) (intptr_t) s, p, (size_t) n);
    (*env)->ReleaseFloatArrayElements(env, pcm, p, JNI_ABORT);
    return bytes(env, json);
}

JNIEXPORT jbyteArray JNICALL FN(sessionFinish)(JNIEnv *env, jobject self, jlong s) {
    (void) self;
    return bytes(env, tinyasr_session_finish((tinyasr_session *) (intptr_t) s));
}

JNIEXPORT void JNICALL FN(sessionFree)(JNIEnv *env, jobject self, jlong s) {
    (void) env; (void) self;
    tinyasr_session_free((tinyasr_session *) (intptr_t) s);
}
