// Copyright (C) 2026 Christian Kierdorf
// SPDX-License-Identifier: GPL-3.0-or-later

// The bridge between Speech.kt and tinyasr. All calls come from one thread.

#define _GNU_SOURCE
#include "tinyasr.h"

#include <android/asset_manager_jni.h>
#include <jni.h>
#include <sched.h>
#include <stdio.h>
#include <string.h>

#define JNI(type, name) JNIEXPORT type JNICALL Java_de_schliweb_ringabell_Speech_##name

static void throw_state(JNIEnv *env, const char *message) {
    jclass type = (*env)->FindClass(env, "java/lang/IllegalStateException");
    if (type) (*env)->ThrowNew(env, type, message);
}

// Keeps this thread, and those tinyasr starts from it, on the fastest cores
// (advice from tinyasr.h). Returns their number, 1 if unknown.
static int pin_to_big_cores(void) {
    int cap[CPU_SETSIZE], n = 0, max = 0, big = 0;
    for (; n < CPU_SETSIZE; n++) {
        char path[64];
        snprintf(path, sizeof path, "/sys/devices/system/cpu/cpu%d/cpu_capacity", n);
        FILE *f = fopen(path, "r");
        if (!f) break;
        if (fscanf(f, "%d", &cap[n]) != 1) cap[n] = 0;
        fclose(f);
        if (cap[n] > max) max = cap[n];
    }
    cpu_set_t set;
    CPU_ZERO(&set);
    for (int i = 0; i < n; i++) {
        if (max > 0 && cap[i] * 10 >= max * 9) {
            CPU_SET(i, &set);
            big++;
        }
    }
    if (big == 0 || sched_setaffinity(0, sizeof set, &set) != 0) return 1;
    return big > 4 ? 4 : big;
}

// JSON as bytes: NewStringUTF would want Java's own kind of UTF-8.
static jbyteArray bytes(JNIEnv *env, const char *json) {
    if (!json) return NULL;
    jsize size = (jsize)strlen(json);
    jbyteArray array = (*env)->NewByteArray(env, size);
    if (array) (*env)->SetByteArrayRegion(env, array, 0, size, (const jbyte *)json);
    return array;
}

JNI(jlong, load)(JNIEnv *env, jobject self, jobject assets, jstring asr_name, jstring vad_name) {
    (void)self;
    AAssetManager *manager = AAssetManager_fromJava(env, assets);
    const char *asr_path = (*env)->GetStringUTFChars(env, asr_name, NULL);
    const char *vad_path = (*env)->GetStringUTFChars(env, vad_name, NULL);
    AAsset *asr = asr_path ? AAssetManager_open(manager, asr_path, AASSET_MODE_BUFFER) : NULL;
    AAsset *vad = vad_path ? AAssetManager_open(manager, vad_path, AASSET_MODE_BUFFER) : NULL;
    if (asr_path) (*env)->ReleaseStringUTFChars(env, asr_name, asr_path);
    if (vad_path) (*env)->ReleaseStringUTFChars(env, vad_name, vad_path);
    const void *asr_data = asr ? AAsset_getBuffer(asr) : NULL;
    const void *vad_data = vad ? AAsset_getBuffer(vad) : NULL;
    char err[512] = "model files cannot be read";
    tinyasr_models *models = NULL;
    if (asr_data && vad_data) {
        models = tinyasr_load(asr_data, (size_t)AAsset_getLength64(asr), vad_data,
                              (size_t)AAsset_getLength64(vad), err, sizeof err);
    }
    if (asr) AAsset_close(asr);
    if (vad) AAsset_close(vad);
    if (!models) {
        throw_state(env, err);
        return 0;
    }
    tinyasr_set_threads(models, (uint32_t)pin_to_big_cores());
    return (jlong)models;
}

JNI(void, free)(JNIEnv *env, jobject self, jlong models) {
    (void)env;
    (void)self;
    tinyasr_free((tinyasr_models *)models);
}

JNI(jlong, open)(JNIEnv *env, jobject self, jlong models, jstring language, jbyteArray words) {
    (void)self;
    char err[512] = "";
    const char *code = (*env)->GetStringUTFChars(env, language, NULL);
    if (!code) return 0;
    tinyasr_session *session =
        tinyasr_session_new((const tinyasr_models *)models, code, NULL, 0, 0, err, sizeof err);
    (*env)->ReleaseStringUTFChars(env, language, code);
    if (!session) {
        throw_state(env, err);
        return 0;
    }
    char text[2048];
    jsize size = (*env)->GetArrayLength(env, words);
    if (size > 0 && size < (jsize)sizeof text) {
        (*env)->GetByteArrayRegion(env, words, 0, size, (jbyte *)text);
        text[size] = 0;
        // 0: the library's own strength. With 5 instead of 1.5 it hears these words everywhere.
        tinyasr_session_set_context(session, text, NULL, NULL, 0);
    }
    return (jlong)session;
}

JNI(jbyteArray, push)(JNIEnv *env, jobject self, jlong session, jfloatArray pcm) {
    (void)self;
    jsize n = (*env)->GetArrayLength(env, pcm);
    jfloat *samples = (*env)->GetFloatArrayElements(env, pcm, NULL);
    if (!samples) return NULL;
    const char *events = tinyasr_session_push((tinyasr_session *)session, samples, (size_t)n);
    (*env)->ReleaseFloatArrayElements(env, pcm, samples, JNI_ABORT);
    return bytes(env, events);
}

JNI(jbyteArray, finish)(JNIEnv *env, jobject self, jlong session) {
    (void)self;
    return bytes(env, tinyasr_session_finish((tinyasr_session *)session));
}

JNI(void, close)(JNIEnv *env, jobject self, jlong session) {
    (void)env;
    (void)self;
    tinyasr_session_free((tinyasr_session *)session);
}
