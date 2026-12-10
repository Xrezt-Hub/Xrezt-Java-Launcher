#include "onyx_environ.h"

#include <android/log.h>
#include <fcntl.h>
#include <signal.h>
#include <stdarg.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <unistd.h>

static int g_logFd = -1;
static pthread_mutex_t g_logMutex = PTHREAD_MUTEX_INITIALIZER;
static atomic_bool g_exitHookInstalled = false;

static void write_raw_fd(const char* msg) {
    if (g_logFd < 0 || !msg) return;
    size_t len = strlen(msg);
    if (len > 0) {
        ssize_t ignored = write(g_logFd, msg, len);
        (void)ignored;
    }
}

void onyx_init_log_file(const char* path) {
    pthread_mutex_lock(&g_logMutex);
    if (g_logFd >= 0) {
        close(g_logFd);
        g_logFd = -1;
    }
    if (path && path[0] != '\0') {
        g_logFd = open(path, O_WRONLY | O_CREAT | O_APPEND, 0644);
    }
    pthread_mutex_unlock(&g_logMutex);
    if (g_logFd >= 0) {
        onyx_write_log("[Onyx] Persistent native log stream attached.");
    }
}

void onyx_write_log_file_only(const char* line) {
    if (!line) return;
    __android_log_print(ANDROID_LOG_INFO, ONYX_LOG_TAG, "%s", line);
    pthread_mutex_lock(&g_logMutex);
    if (g_logFd >= 0) {
        write_raw_fd(line);
        write_raw_fd("\n");
    }
    pthread_mutex_unlock(&g_logMutex);
}

void onyx_write_log(const char* line) {
    if (!line) return;
    onyx_write_log_file_only(line);

    if (g_onyx.dalvikVm && g_onyx.bridgeClass && g_onyx.onNativeLogMethod) {
        JNIEnv* env = NULL;
        bool attached = false;
        if ((*g_onyx.dalvikVm)->GetEnv(g_onyx.dalvikVm, (void**)&env, JNI_VERSION_1_6) != JNI_OK) {
            if ((*g_onyx.dalvikVm)->AttachCurrentThread(g_onyx.dalvikVm, &env, NULL) != JNI_OK) {
                return;
            }
            attached = true;
        }
        jstring jline = (*env)->NewStringUTF(env, line);
        if (jline) {
            (*env)->CallStaticVoidMethod(env, g_onyx.bridgeClass, g_onyx.onNativeLogMethod, jline);
            (*env)->DeleteLocalRef(env, jline);
        }
        if ((*env)->ExceptionCheck(env)) {
            (*env)->ExceptionClear(env);
        }
        if (attached) {
            (*g_onyx.dalvikVm)->DetachCurrentThread(g_onyx.dalvikVm);
        }
    }
}

void onyx_write_logf(const char* fmt, ...) {
    char buf[1024];
    va_list args;
    va_start(args, fmt);
    vsnprintf(buf, sizeof(buf), fmt, args);
    va_end(args);
    onyx_write_log(buf);
}

void onyx_notify_kotlin_exit(int code) {
    atomic_store(&g_onyx.lastExitCode, code);
    if (!g_onyx.dalvikVm || !g_onyx.bridgeClass || !g_onyx.onJvmExitMethod) return;

    JNIEnv* env = NULL;
    bool attached = false;
    if ((*g_onyx.dalvikVm)->GetEnv(g_onyx.dalvikVm, (void**)&env, JNI_VERSION_1_6) != JNI_OK) {
        if ((*g_onyx.dalvikVm)->AttachCurrentThread(g_onyx.dalvikVm, &env, NULL) != JNI_OK) {
            return;
        }
        attached = true;
    }
    (*env)->CallStaticVoidMethod(env, g_onyx.bridgeClass, g_onyx.onJvmExitMethod, (jint)code);
    if ((*env)->ExceptionCheck(env)) {
        (*env)->ExceptionClear(env);
    }
    if (attached) {
        (*g_onyx.dalvikVm)->DetachCurrentThread(g_onyx.dalvikVm);
    }
}

static void on_process_atexit(void) {
    fflush(stdout);
    fflush(stderr);
    onyx_drain_stdio();
    write_raw_fd("[Onyx ExitHook] Process atexit() triggered.\n");
    if (g_logFd >= 0) {
        fsync(g_logFd);
    }
}

static void crash_signal_handler(int sig, siginfo_t* info, void* ucontext) {
    (void)ucontext;
    const char* sigName = "UNKNOWN";
    switch (sig) {
        case SIGSEGV: sigName = "SIGSEGV (Segmentation Fault)"; break;
        case SIGABRT: sigName = "SIGABRT (Abort)"; break;
        case SIGBUS:  sigName = "SIGBUS (Bus Error)"; break;
        case SIGILL:  sigName = "SIGILL (Illegal Instruction)"; break;
        case SIGFPE:  sigName = "SIGFPE (Floating Point Exception)"; break;
        default: break;
    }

    char buf[256];
    int len = snprintf(
        buf, sizeof(buf),
        "\n[Onyx CrashHook] Fatal native signal %d: %s (addr=%p)\n",
        sig, sigName, info ? info->si_addr : NULL
    );
    if (g_logFd >= 0 && len > 0) {
        ssize_t ignored = write(g_logFd, buf, (size_t)len);
        (void)ignored;
        fsync(g_logFd);
    }
    __android_log_print(ANDROID_LOG_FATAL, ONYX_LOG_TAG, "%s", buf);

    signal(sig, SIG_DFL);
    raise(sig);
}

void onyx_install_exit_hook(void) {
    if (atomic_exchange(&g_exitHookInstalled, true)) {
        return;
    }
    atexit(on_process_atexit);

    struct sigaction sa;
    memset(&sa, 0, sizeof(sa));
    sa.sa_sigaction = crash_signal_handler;
    sa.sa_flags = SA_SIGINFO | SA_RESETHAND;

    int sigs[] = { SIGSEGV, SIGABRT, SIGBUS, SIGILL, SIGFPE };
    for (size_t i = 0; i < sizeof(sigs) / sizeof(sigs[0]); ++i) {
        sigaction(sigs[i], &sa, NULL);
    }
    onyx_write_log("[Onyx ExitHook] Native atexit & crash signal hooks armed.");
}
