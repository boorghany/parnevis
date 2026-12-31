// tinyasr-host.exe: runs Telegram's tinyasr (https://github.com/dkaraush/tinyasr, Apache-2.0) for the Windows app in
// a small helper process. Built by windows/build-native.sh (MinGW-w64, tinyasr linked in statically); started once by
// windows/src/.../TinyAsr.kt, which talks to it over stdin/stdout.
//
// Why a process and not a JNI DLL: Rust's thread-locals are static TLS, and in a DLL they crashed under Wine (where
// the build is tested on the hub) even when loaded at process start; in an .exe they work. A process also keeps a
// native crash from taking the app down with it.
//
// The model files sit beside the exe (fa.tzf, silero_vad.onnx); their path comes from GetModuleFileNameW, so a
// non-ASCII folder (a Persian user name) works. Argument: the number of threads.
//
// Protocol: the app sends requests: 1 byte command, 4 bytes little-endian length, then that many bytes:
//   'N' language (e.g. "fa")  → a new session (the previous one, if any, is freed)
//   'P' PCM, 16 kHz / 16-bit little-endian / mono → tinyasr_session_push
//   'F' (no data)              → tinyasr_session_finish
//   'X' (no data)              → free the session
// Each request gets exactly one reply line (UTF-8, ends with \n): "OK", "ERR <message>", or tinyasr's JSON events
// ("[]" when there are none). At start, one line: "OK" once the model is loaded, or "ERR <message>" (then it exits).
// End of input (the app quit or died): exit.
#include <windows.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include "tinyasr.h"

static HANDLE in, out;

static int read_all(void *buf, DWORD n) {
    char *p = buf;
    while (n > 0) {
        DWORD got = 0;
        if (!ReadFile(in, p, n, &got, NULL) || got == 0) return 0;
        p += got;
        n -= got;
    }
    return 1;
}

static void reply(const char *s) {
    DWORD n = (DWORD)strlen(s), done;
    // JSON from tinyasr is one line; a stray newline would break the protocol.
    for (char *c = (char *)s; *c; c++) if (*c == '\n' || *c == '\r') *c = ' ';
    WriteFile(out, s, n, &done, NULL);
    WriteFile(out, "\n", 1, &done, NULL);
}

static void reply_error(const char *prefix, const char *err) {
    char line[700];
    snprintf(line, sizeof line, "ERR %s%s", prefix, err);
    reply(line);
}

// Folder of this exe as UTF-8, with a trailing backslash.
static char *exe_dir(void) {
    wchar_t w[4096];
    DWORD n = GetModuleFileNameW(NULL, w, 4096);
    if (n == 0 || n >= 4096) return NULL;
    while (n > 0 && w[n - 1] != L'\\' && w[n - 1] != L'/') n--;
    w[n] = 0;
    int len = WideCharToMultiByte(CP_UTF8, 0, w, -1, NULL, 0, NULL, NULL);
    char *s = malloc((size_t)len);
    if (s) WideCharToMultiByte(CP_UTF8, 0, w, -1, s, len, NULL, NULL);
    return s;
}

static char *join(const char *dir, const char *name) {
    size_t n = strlen(dir) + strlen(name) + 1;
    char *s = malloc(n);
    if (s) snprintf(s, n, "%s%s", dir, name);
    return s;
}

int main(int argc, char **argv) {
    in = GetStdHandle(STD_INPUT_HANDLE);
    out = GetStdHandle(STD_OUTPUT_HANDLE);
    int threads = argc > 1 ? atoi(argv[1]) : 1;

    char err[512] = "";
    char *dir = exe_dir();
    if (dir == NULL) { reply("ERR cannot find the program folder"); return 1; }
    char *asr = join(dir, "fa.tzf"), *vad = join(dir, "silero_vad.onnx");
    tinyasr_models *m = tinyasr_load_file(asr, vad, err, sizeof err);
    if (m == NULL) { reply_error("", err); return 1; }
    if (threads > 1) tinyasr_set_threads(m, (uint32_t)threads);
    reply("OK");

    tinyasr_session *s = NULL;
    char *buf = NULL;
    size_t cap = 0;
    float *f = NULL;
    size_t fcap = 0;
    for (;;) {
        unsigned char head[5];
        if (!read_all(head, 5)) break;
        uint32_t len = head[1] | head[2] << 8 | head[3] << 16 | (uint32_t)head[4] << 24;
        if (len + 1 > cap) {
            cap = len + 1;
            buf = realloc(buf, cap);
            if (buf == NULL) return 1;
        }
        if (len > 0 && !read_all(buf, len)) break;
        buf[len] = 0;
        switch (head[0]) {
        case 'N':
            if (s) tinyasr_session_free(s);
            err[0] = 0;
            s = tinyasr_session_new(m, buf, NULL, 0, 0, err, sizeof err);
            if (s) reply("OK"); else reply_error("", err);
            break;
        case 'P': {
            if (s == NULL) { reply("ERR no session"); break; }
            size_t n = len / 2;
            if (n > fcap) {
                fcap = n;
                f = realloc(f, fcap * sizeof(float));
                if (f == NULL) return 1;
            }
            const unsigned char *u = (const unsigned char *)buf;
            for (size_t i = 0; i < n; i++) f[i] = (int16_t)(u[2 * i] | (u[2 * i + 1] << 8)) / 32768.0f;
            const char *events = tinyasr_session_push(s, f, n);
            reply(events ? events : "[]");
            break;
        }
        case 'F': {
            if (s == NULL) { reply("ERR no session"); break; }
            const char *events = tinyasr_session_finish(s);
            reply(events ? events : "[]");
            break;
        }
        case 'X':
            if (s) tinyasr_session_free(s);
            s = NULL;
            reply("OK");
            break;
        default:
            reply("ERR unknown command");
        }
    }
    if (s) tinyasr_session_free(s);
    tinyasr_free(m);
    return 0;
}
