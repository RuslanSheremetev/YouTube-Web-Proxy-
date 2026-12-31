#include <jni.h>
#include <string.h>
#include <android/log.h>
#include "hev-socks5-tunnel.h"

#define LOG_TAG "HevJni"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

static int g_started = 0;

JNIEXPORT jint JNICALL
Java_com_example_ytproxy_HevBridge_start(JNIEnv *env, jobject thiz,
                                         jstring socks5_addr, jint socks5_port, jint tun_fd) {
    const char *addr = (*env)->GetStringUTFChars(env, socks5_addr, NULL);
    LOGI("start: addr=%s port=%d fd=%d", addr, socks5_port, tun_fd);

    hev_socks5_tunnel_config_t cfg;
    memset(&cfg, 0, sizeof(cfg));

    // Заполните поля под ваш hev-socks5-tunnel.h
    cfg.tunnel.tun_fd = tun_fd;
    cfg.tunnel.mtu = 1500;
    cfg.socks5.addr = addr;
    cfg.socks5.port = socks5_port;

    int r = hev_socks5_tunnel_main(&cfg);
    g_started = (r == 0) ? 1 : 0;
    (*env)->ReleaseStringUTFChars(env, socks5_addr, addr);
    return r;
}

JNIEXPORT void JNICALL
Java_com_example_ytproxy_HevBridge_stop(JNIEnv *env, jobject thiz) {
    LOGI("stop");
    if (g_started) {
        hev_socks5_tunnel_stop();
        g_started = 0;
    }
}
