#include <jni.h>
#include <stdio.h>
#include <string.h>
#include <dlfcn.h>
#include <pthread.h>
#include <android/log.h>

#define LOG_TAG "HevJni"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

typedef int  (*fn_init_t)(int);
typedef void (*fn_fini_t)(void);
typedef int  (*fn_run_t)(void);
typedef void (*fn_stop_t)(void);

static void *g_lib = NULL;
static fn_init_t g_init = NULL;
static fn_fini_t g_fini = NULL;
static fn_run_t  g_run  = NULL;
static fn_stop_t g_stop = NULL;

static int g_inited = 0;
static int g_running = 0;
static pthread_t g_thread;

static int load_hev(void) {
    if (g_lib) return 0;
    g_lib = dlopen("libhev-socks5-tunnel.so", RTLD_NOW | RTLD_LOCAL);
    if (!g_lib) {
        LOGE("dlopen failed: %s", dlerror());
        return -1;
    }
    g_init = (fn_init_t)dlsym(g_lib, "hev_socks5_tunnel_init");
    g_fini = (fn_fini_t)dlsym(g_lib, "hev_socks5_tunnel_fini");
    g_run  = (fn_run_t) dlsym(g_lib, "hev_socks5_tunnel_run");
    g_stop = (fn_stop_t)dlsym(g_lib, "hev_socks5_tunnel_stop");
    if (!g_init || !g_fini || !g_run || !g_stop) {
        LOGE("dlsym failed: init=%p fini=%p run=%p stop=%p", g_init, g_fini, g_run, g_stop);
        return -1;
    }
    return 0;
}

static void *run_thread(void *arg) {
    LOGI("hev run start");
    int r = g_run();
    LOGI("hev run end: %d", r);
    g_running = 0;
    return NULL;
}

JNIEXPORT jint JNICALL
Java_com_example_ytproxy_HevBridge_start(JNIEnv *env, jobject thiz,
                                         jstring socks5_addr, jint socks5_port, jint tun_fd) {
    const char *addr = (*env)->GetStringUTFChars(env, socks5_addr, NULL);
    LOGI("start: addr=%s port=%d fd=%d", addr, socks5_port, tun_fd);

    if (load_hev() != 0) {
        (*env)->ReleaseStringUTFChars(env, socks5_addr, addr);
        return -1;
    }

    // Конфиг hev: путь по умолчанию — ./hev-socks5-tunnel.conf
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

    int r = g_init(tun_fd);
    if (r < 0) {
        LOGE("init failed: %d", r);
        (*env)->ReleaseStringUTFChars(env, socks5_addr, addr);
        return r;
    }
    g_inited = 1;

    pthread_create(&g_thread, NULL, run_thread, NULL);
    g_running = 1;

    (*env)->ReleaseStringUTFChars(env, socks5_addr, addr);
    return 0;
}

JNIEXPORT void JNICALL
Java_com_example_ytproxy_HevBridge_stop(JNIEnv *env, jobject thiz) {
    LOGI("stop");
    if (g_running && g_stop) {
        g_stop();
        pthread_join(g_thread, NULL);
        g_running = 0;
    }
    if (g_inited && g_fini) {
        g_fini();
        g_inited = 0;
    }
}
