/*
 * The JNI between Kotlin (EarBridge.kt) and tinyasr. No policy lives here: which words are final and when a
 * listen ends are Kotlin's (EarTranscript, EarSttEngine), where they are tested.
 *
 * Every call for one set of models is made from ONE thread, which EarBridge's caller owns (Ear.kt). ear_open pins
 * that thread to the phone's fastest cores, as tinyasr.h advises, so it must not be a shared pool's thread.
 * Text comes back as UTF-8 bytes, not a jstring: NewStringUTF wants "modified UTF-8" and aborts on the rest.
 *
 * Signed: Kev + claude-opus-5-6, 2026-12-31
 * Prior: none (new file).
 * Confidence: 0.75. pin_to_big_cores is tinyasr.h's own sample. The library is built with panic = abort, so a bug
 * inside it ends the app; tinyasr says a bad file is refused, and the files are held to a SHA-256 before they load.
 */
#define _GNU_SOURCE
#include "tinyasr.h"
#include <jni.h>
#include <sched.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

/* More than two never helped where it was measured (Snapdragon 8 Elite: upstream; Pixel 9a: ours, 1 as fast as 4). */
#define MOST_THREADS 2

static int pin_to_big_cores(void) {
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
    for (int i = 0; i < n; i++)
        if (max > 0 && cap[i] * 10 >= max * 9) {
            CPU_SET(i, &set);
            big++;
        }
    if (big > 0) sched_setaffinity(0, sizeof set, &set);
    return big;
}

static void fail(JNIEnv *env, const char *why) {
    jclass type = (*env)->FindClass(env, "java/lang/IllegalStateException");
    if (type != NULL) (*env)->ThrowNew(env, type, why);
}

static jbyteArray bytes_of(JNIEnv *env, const char *text) {
    if (text == NULL) return NULL;
    jsize n = (jsize)strlen(text);
    jbyteArray out = (*env)->NewByteArray(env, n);
    if (out != NULL) (*env)->SetByteArrayRegion(env, out, 0, n, (const jbyte *)text);
    return out;
}

/* The first count samples as floats, or NULL with an exception pending. */
static float *floats_of(JNIEnv *env, jshortArray pcm, jint count) {
    if (count < 0 || count > (*env)->GetArrayLength(env, pcm)) {
        fail(env, "more samples than the array holds");
        return NULL;
    }
    size_t n = (size_t)count;
    jshort *in = malloc((n + 1) * sizeof(jshort));
    float *out = malloc((n + 1) * sizeof(float));
    if (in == NULL || out == NULL) {
        free(in);
        free(out);
        fail(env, "out of memory");
        return NULL;
    }
    (*env)->GetShortArrayRegion(env, pcm, 0, count, in);
    for (size_t i = 0; i < n; i++) out[i] = in[i] / 32768.0f;
    free(in);
    return out;
}

#define EAR(name) JNIEXPORT JNICALL Java_app_m1k3_ai_assistant_ear_EarBridge_##name

jlong EAR(open)(JNIEnv *env, jobject self, jstring asr, jstring vad) {
    (void)self;
    char err[512] = "";
    const char *a = (*env)->GetStringUTFChars(env, asr, NULL);
    const char *v = a == NULL ? NULL : (*env)->GetStringUTFChars(env, vad, NULL);
    tinyasr_models *m = v == NULL ? NULL : tinyasr_load_file(a, v, err, sizeof err);
    if (v != NULL) (*env)->ReleaseStringUTFChars(env, vad, v);
    if (a != NULL) (*env)->ReleaseStringUTFChars(env, asr, a);
    if (m == NULL) {
        if (!(*env)->ExceptionCheck(env)) fail(env, err[0] ? err : "the files would not load");
        return 0;
    }
    int big = pin_to_big_cores();
    tinyasr_set_threads(m, big < 1 ? 1 : big > MOST_THREADS ? MOST_THREADS : (uint32_t)big);
    return (jlong)(intptr_t)m;
}

void EAR(close)(JNIEnv *env, jobject self, jlong models) {
    (void)env;
    (void)self;
    tinyasr_free((tinyasr_models *)(intptr_t)models);
}

/* A whole piece of sound: a JSON array of {"text","start","end"} arrays, one for each part it was heard in. */
jbyteArray EAR(whole)(JNIEnv *env, jobject self, jlong models, jstring lang, jshortArray pcm) {
    (void)self;
    char err[512] = "";
    jint count = (*env)->GetArrayLength(env, pcm);
    float *x = floats_of(env, pcm, count);
    if (x == NULL) return NULL;
    const char *l = (*env)->GetStringUTFChars(env, lang, NULL);
    tinyasr_file *f = l == NULL ? NULL : tinyasr_file_new((tinyasr_models *)(intptr_t)models, l, 0, err, sizeof err);
    if (l != NULL) (*env)->ReleaseStringUTFChars(env, lang, l);
    if (f == NULL) {
        free(x);
        if (!(*env)->ExceptionCheck(env)) fail(env, err);
        return NULL;
    }
    tinyasr_file_push(f, x, (size_t)count);
    free(x);
    tinyasr_file_finish(f);
    size_t size = 2, used = 1;
    char *all = malloc(size);
    if (all != NULL) all[0] = '[';
    const char *part;
    while (all != NULL && (part = tinyasr_file_next(f)) != NULL) {
        size_t n = strlen(part);
        if (used + n + 2 > size) {
            size = (used + n + 2) * 2;
            char *more = realloc(all, size);
            if (more == NULL) free(all);
            all = more;
            if (all == NULL) break;
        }
        if (used > 1) all[used++] = ',';
        memcpy(all + used, part, n);
        used += n;
    }
    tinyasr_file_free(f);
    if (all == NULL) {
        fail(env, "out of memory");
        return NULL;
    }
    all[used++] = ']';
    jbyteArray out = (*env)->NewByteArray(env, (jsize)used);
    if (out != NULL) (*env)->SetByteArrayRegion(env, out, 0, (jsize)used, (const jbyte *)all);
    free(all);
    return out;
}

jlong EAR(begin)(JNIEnv *env, jobject self, jlong models, jstring lang) {
    (void)self;
    char err[512] = "";
    const char *l = (*env)->GetStringUTFChars(env, lang, NULL);
    if (l == NULL) return 0;
    /* low_cpu: fewer repeats of the open sentence while somebody is still speaking; its final reading is the full one. */
    tinyasr_session *s = tinyasr_session_new((tinyasr_models *)(intptr_t)models, l, NULL, 0, 1, err, sizeof err);
    (*env)->ReleaseStringUTFChars(env, lang, l);
    if (s == NULL) fail(env, err);
    return (jlong)(intptr_t)s;
}

jbyteArray EAR(push)(JNIEnv *env, jobject self, jlong session, jshortArray pcm, jint count) {
    (void)self;
    float *x = floats_of(env, pcm, count);
    if (x == NULL) return NULL;
    const char *events = tinyasr_session_push((tinyasr_session *)(intptr_t)session, x, (size_t)count);
    free(x);
    return bytes_of(env, events);
}

jbyteArray EAR(finish)(JNIEnv *env, jobject self, jlong session) {
    (void)self;
    return bytes_of(env, tinyasr_session_finish((tinyasr_session *)(intptr_t)session));
}

void EAR(end)(JNIEnv *env, jobject self, jlong session) {
    (void)env;
    (void)self;
    tinyasr_session_free((tinyasr_session *)(intptr_t)session);
}
