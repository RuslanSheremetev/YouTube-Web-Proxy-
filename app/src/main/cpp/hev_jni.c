#include <jni.h>
#include <stdio.h>
#include <string.h>
#include <stdlib.h>
#include <unistd.h>
#include <dlfcn.h>
#include <pthread.h>
#include <android/log.h>

#define LOG_TAG "HevJni"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

typedef int  (*fn_main_t)(const char *, int);
typedef void (*fn_quit_t)(void);

static void *g_lib = NULL;
static fn_main_t g_main = NULL;
static fn_quit_t g_quit = NULL;
static pthread_t g_thread;
static int g_running = 0;
static char g_config_path[1024] = {0};
static int g_tun_fd = -1;
static char g_native_dir[512] = {0};
static char g_last_error[1024] = {0};

static void set_error(const char *fmt, ...) {
    va_list ap;
    va_start(ap, fmt);
    vsnprintf(g_last_error, sizeof(g_last_error), fmt, ap);
    va_end(ap);
    LOGE("%s", g_last_error);
}

static int load_hev(void) {
    if (g_lib) return 0;

    char path[1024];
    if (g_native_dir[0]) {
        snprintf(path, sizeof(path), "%s/libhev-socks5-tunnel.so", g_native_dir);
    } else {
        snprintf(path, sizeof(path), "libhev-socks5-tunnel.so");
    }
    LOGI("dlopen %s", path);
    g_lib = dlopen(path, RTLD_NOW | RTLD_LOCAL);
    if (!g_lib) {
        const char *e1 = dlerror();
        LOGI("dlopen(path) failed: %s, trying by name", e1 ? e1 : "unknown");
        g_lib = dlopen("libhev-socks5-tunnel.so", RTLD_NOW | RTLD_LOCAL);
        if (!g_lib) {
            const char *e2 = dlerror();
            set_error("dlopen(path) failed: %s; dlopen(name) failed: %s",
                      e1 ? e1 : "unknown", e2 ? e2 : "unknown");
            return -1;
        }
    }
    g_main = (fn_main_t)dlsym(g_lib, "hev_socks5_tunnel_main");
    g_quit = (fn_quit_t)dlsym(g_lib, "hev_socks5_tunnel_quit");
    if (!g_main || !g_quit) {
        const char *e = dlerror();
        set_error("dlsym failed: main=%p quit=%p err=%s", g_main, g_quit, e ? e : "none");
        return -2;
    }
    return 0;
}

static void *run_thread(void *arg) {
    LOGI("hev_socks5_tunnel_main start: cfg=%s fd=%d", g_config_path, g_tun_fd);
    int r = g_main(g_config_path, g_tun_fd);
    LOGI("hev_socks5_tunnel_main end: %d", r);
    g_running = 0;
    return NULL;
}

JNIEXPORT void JNICALL
Java_com_example_ytproxy_HevBridge_setNativeDir(JNIEnv *env, jobject thiz, jstring dir) {
    const char *d = (*env)->GetStringUTFChars(env, dir, NULL);
    strncpy(g_native_dir, d, sizeof(g_native_dir) - 1);
    (*env)->ReleaseStringUTFChars(env, dir, d);
    LOGI("nativeDir=%s", g_native_dir);
}

JNIEXPORT jint JNICALL
Java_com_example_ytproxy_HevBridge_start(JNIEnv *env, jobject thiz,
                                         jstring config_path, jint tun_fd) {
    const char *cfg = (*env)->GetStringUTFChars(env, config_path, NULL);
    LOGI("start: cfg=%s fd=%d", cfg, tun_fd);

    int lr = load_hev();
    if (lr != 0) {
        (*env)->ReleaseStringUTFChars(env, config_path, cfg);
        return lr;
    }

    strncpy(g_config_path, cfg, sizeof(g_config_path) - 1);
    g_tun_fd = tun_fd;
    (*env)->ReleaseStringUTFChars(env, config_path, cfg);

    g_running = 1;
    if (pthread_create(&g_thread, NULL, run_thread, NULL) != 0) {
        set_error("pthread_create failed");
        g_running = 0;
        return -3;
    }
    return 0;
}

JNIEXPORT jstring JNICALL
Java_com_example_ytproxy_HevBridge_lastError(JNIEnv *env, jobject thiz) {
    return (*env)->NewStringUTF(env, g_last_error);
}

JNIEXPORT void JNICALL
Java_com_example_ytproxy_HevBridge_stop(JNIEnv *env, jobject thiz) {
    LOGI("stop");
    if (g_running && g_quit) {
        g_quit();
        pthread_join(g_thread, NULL);
        g_running = 0;
    }
}
