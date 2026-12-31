#include <jni.h>
#include <stdio.h>
#include <string.h>
#include <pthread.h>
#include <android/log.h>
#include "hev-main.h"

#define LOG_TAG "HevJni"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

static pthread_t g_thread;
static int g_running = 0;
static char g_config_path[1024] = {0};
static int g_tun_fd = -1;

static void *run_thread(void *arg) {
    LOGI("hev_socks5_tunnel_main start: cfg=%s fd=%d", g_config_path, g_tun_fd);
    int r = hev_socks5_tunnel_main(g_config_path, g_tun_fd);
    LOGI("hev_socks5_tunnel_main end: %d", r);
    g_running = 0;
    return NULL;
}

JNIEXPORT jint JNICALL
Java_com_example_ytproxy_HevBridge_start(JNIEnv *env, jobject thiz,
                                         jstring config_path, jint tun_fd) {
    const char *cfg = (*env)->GetStringUTFChars(env, config_path, NULL);
    LOGI("start: cfg=%s fd=%d", cfg, tun_fd);

    strncpy(g_config_path, cfg, sizeof(g_config_path) - 1);
    g_tun_fd = tun_fd;
    (*env)->ReleaseStringUTFChars(env, config_path, cfg);

    g_running = 1;
    if (pthread_create(&g_thread, NULL, run_thread, NULL) != 0) {
        LOGE("pthread_create failed");
        g_running = 0;
        return -1;
    }
    return 0;
}

JNIEXPORT void JNICALL
Java_com_example_ytproxy_HevBridge_stop(JNIEnv *env, jobject thiz) {
    LOGI("stop");
    if (g_running) {
        hev_socks5_tunnel_quit();
        pthread_join(g_thread, NULL);
        g_running = 0;
    }
}
