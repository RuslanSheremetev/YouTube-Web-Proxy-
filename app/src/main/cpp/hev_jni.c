#include <jni.h>
#include <stdio.h>
#include <string.h>
#include <pthread.h>
#include <android/log.h>
#include "hev-socks5-tunnel.h"

#define LOG_TAG "HevJni"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

static int g_inited = 0;
static int g_running = 0;
static pthread_t g_thread;

static void *run_thread(void *arg) {
    LOGI("hev_socks5_tunnel_run start");
    int r = hev_socks5_tunnel_run();
    LOGI("hev_socks5_tunnel_run end: %d", r);
    g_running = 0;
    return NULL;
}

JNIEXPORT jint JNICALL
Java_com_example_ytproxy_HevBridge_start(JNIEnv *env, jobject thiz,
                                         jstring socks5_addr, jint socks5_port, jint tun_fd) {
    const char *addr = (*env)->GetStringUTFChars(env, socks5_addr, NULL);
    LOGI("start: addr=%s port=%d fd=%d", addr, socks5_port, tun_fd);

    // 1. Пишем конфиг hev-socks5-tunnel.conf
    const char *conf_path = "/data/local/tmp/hev-socks5-tunnel.conf";
    FILE *f = fopen(conf_path, "w");
    if (!f) {
        LOGE("open %s failed", conf_path);
        (*env)->ReleaseStringUTFChars(env, socks5_addr, addr);
        return -1;
    }
    fprintf(f,
        "tunnel:\n"
        "  mtu: 1500\n"
        "socks5:\n"
        "  port: %d\n"
        "  address: %s\n",
        socks5_port, addr);
    fclose(f);
    LOGI("wrote config %s", conf_path);

    // 2. init
    int r = hev_socks5_tunnel_init(tun_fd);
    if (r < 0) {
        LOGE("hev_socks5_tunnel_init failed: %d", r);
        (*env)->ReleaseStringUTFChars(env, socks5_addr, addr);
        return r;
    }
    g_inited = 1;

    // 3. run в отдельном потоке
    pthread_create(&g_thread, NULL, run_thread, NULL);
    g_running = 1;

    (*env)->ReleaseStringUTFChars(env, socks5_addr, addr);
    return 0;
}

JNIEXPORT void JNICALL
Java_com_example_ytproxy_HevBridge_stop(JNIEnv *env, jobject thiz) {
    LOGI("stop");
    if (g_running) {
        hev_socks5_tunnel_stop();
        pthread_join(g_thread, NULL);
        g_running = 0;
    }
    if (g_inited) {
        hev_socks5_tunnel_fini();
        g_inited = 0;
    }
}
