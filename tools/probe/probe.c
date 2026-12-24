// Copyright (C) 2026 Christian Kierdorf
// SPDX-License-Identifier: GPL-3.0-or-later

// Feasibility check: transcribes 16 kHz mono float WAV files with tinyasr and
// prints one tab-separated line per file: name, audio ms, work ms, text (JSON).
// Usage: probe MODEL.tzf VAD.onnx LANG THREADS file|live FILE.wav...
// CONTEXT in the environment: words to prefer, SCORE how much (0: the default).
// "live" feeds 100 ms pieces to a session, as a microphone would.

#include "tinyasr.h"

#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <time.h>

static double now_ms(void) {
    struct timespec t;
    clock_gettime(CLOCK_MONOTONIC, &t);
    return t.tv_sec * 1000.0 + t.tv_nsec / 1e6;
}

// Returns the samples of a 32-bit float, 16 kHz, mono WAV; NULL for anything else.
static float *read_wav(const char *path, size_t *count) {
    FILE *f = fopen(path, "rb");
    if (!f) return NULL;
    char id[4];
    uint32_t size;
    float *pcm = NULL;
    int ok = 0;
    fseek(f, 12, SEEK_SET);
    while (fread(id, 1, 4, f) == 4 && fread(&size, 4, 1, f) == 1) {
        if (!memcmp(id, "fmt ", 4) && size >= 16) {
            unsigned char h[16];
            uint32_t rate;
            if (fread(h, 1, 16, f) != 16) break;
            memcpy(&rate, h + 4, 4);
            int format = h[0] | h[1] << 8;
            ok = (format == 3 || format == 0xFFFE) && h[2] == 1 && rate == 16000 && h[14] == 32;
            fseek(f, (long)(size - 16 + (size & 1)), SEEK_CUR);
        } else if (!memcmp(id, "data", 4)) {
            if (!ok) break;
            pcm = malloc(size ? size : 1);
            *count = pcm ? fread(pcm, 4, size / 4, f) : 0;
            break;
        } else {
            fseek(f, (long)(size + (size & 1)), SEEK_CUR);
        }
    }
    fclose(f);
    return pcm;
}

int main(int argc, char **argv) {
    if (argc < 7) {
        fprintf(stderr, "usage: probe MODEL VAD LANG THREADS file|live FILE.wav...\n");
        return 2;
    }
    char err[512] = "";
    double start = now_ms();
    tinyasr_models *m = tinyasr_load_file(argv[1], argv[2], err, sizeof err);
    if (!m) {
        fprintf(stderr, "load: %s\n", err);
        return 1;
    }
    tinyasr_set_threads(m, (uint32_t)atoi(argv[4]));
    fprintf(stderr, "loaded in %.0f ms\n", now_ms() - start);

    int live = !strcmp(argv[5], "live");
    int failed = 0;
    for (int i = 6; i < argc; i++) {
        size_t n = 0;
        float *pcm = read_wav(argv[i], &n);
        tinyasr_file *f = NULL;
        tinyasr_session *l = NULL;
        if (pcm && live) l = tinyasr_session_new(m, argv[3], NULL, 0, 0, err, sizeof err);
        if (pcm && !live) f = tinyasr_file_new(m, argv[3], 0, err, sizeof err);
        if (!f && !l) {
            fprintf(stderr, "%s: %s\n", argv[i], pcm ? err : "not a 16 kHz mono float WAV");
            free(pcm);
            failed = 1;
            continue;
        }
        const char *context = getenv("CONTEXT"), *score = getenv("SCORE");
        if (context && l) tinyasr_session_set_context(l, context, NULL, NULL, score ? (float)atof(score) : 0);
        if (context && f) tinyasr_file_set_context(f, context, NULL, NULL, score ? (float)atof(score) : 0);
        const char *slash = strrchr(argv[i], '/');
        printf("%s\t%.0f\t", slash ? slash + 1 : argv[i], n / 16.0);
        // The time is known only after the text: collect the text first.
        static char text[1 << 20];
        text[0] = 0;
        start = now_ms();
        if (live) {
            for (size_t at = 0; at < n; at += 1600) {
                const char *events = tinyasr_session_push(l, pcm + at, n - at < 1600 ? n - at : 1600);
                if (events) strncat(text, events, sizeof text - strlen(text) - 1);
            }
            const char *events = tinyasr_session_finish(l);
            if (events) strncat(text, events, sizeof text - strlen(text) - 1);
        } else {
            tinyasr_file_push(f, pcm, n);
            tinyasr_file_finish(f);
            for (const char *piece; (piece = tinyasr_file_next(f)) != NULL;)
                strncat(text, piece, sizeof text - strlen(text) - 1);
        }
        printf("%.0f\t%s\n", now_ms() - start, text);
        tinyasr_session_free(l);
        tinyasr_file_free(f);
        free(pcm);
    }
    tinyasr_free(m);
    return failed;
}
