#include "onyx_environ.h"

#include <android/native_window_jni.h>
#include <dlfcn.h>
#include <signal.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <unistd.h>

OnyxEnviron g_onyx;
static atomic_bool g_inited = false;
static atomic_bool g_stdioRedirected = false;

typedef jint (*JLI_Launch_t)(
    int argc, char** argv,
    int jargc, const char** jargv,
    int appclassc, const char** appclassv,
    const char* fullversion,
    const char* dotversion,
    const char* pname,
    const char* lname,
    jboolean javaargs,
    jboolean cpwildcard,
    jboolean javaw,
    jint ergo
);

/*
 * Redirect stdout & stderr directly to the persistent latest.log file descriptor
 * (opened with O_APPEND). Unlike a background pipe thread, direct dup2 guarantees
 * zero lost lines even if OpenJDK exits via _exit(1).
 */
static void redirect_stdio_to_log(void) {
    if (atomic_exchange(&g_stdioRedirected, true)) return;
    int fd = onyx_get_log_fd();
    if (fd >= 0) {
        setvbuf(stdout, NULL, _IONBF, 0);
        setvbuf(stderr, NULL, _IONBF, 0);
        dup2(fd, STDOUT_FILENO);
        dup2(fd, STDERR_FILENO);
    }
}

/*
 * Clear Android ART signal handlers before launching HotSpot JVM so OpenJDK
 * can safely install its own SIGSEGV/safepoint/null-check handlers.
 */
static void reset_signals_for_hotspot(void) {
    struct sigaction clean_sa;
    memset(&clean_sa, 0, sizeof(struct sigaction));
    for (int sigid = SIGHUP; sigid < NSIG; sigid++) {
        if (sigid == SIGKILL || sigid == SIGSTOP) continue;
        if (sigid == SIGSEGV) {
            clean_sa.sa_handler = SIG_IGN;
        } else {
            clean_sa.sa_handler = SIG_DFL;
        }
        sigaction(sigid, &clean_sa, NULL);
    }
}

EXTERNAL_API JNIEXPORT jint JNICALL JNI_OnLoad(JavaVM* vm, void* reserved) {
    (void)reserved;

    if (!atomic_exchange(&g_inited, true)) {
        memset(&g_onyx, 0, sizeof(g_onyx));
        pthread_mutex_init(&g_onyx.windowLock, NULL);
        g_onyx.eglDisplay = EGL_NO_DISPLAY;
        g_onyx.eglSurface = EGL_NO_SURFACE;
        g_onyx.eglCurrentContext = EGL_NO_CONTEXT;
        atomic_store(&g_onyx.windowWidth, 1280);
        atomic_store(&g_onyx.windowHeight, 720);
        onyx_input_init();
    }

    if (g_onyx.dalvikVm == NULL) {
        g_onyx.dalvikVm = vm;
        JNIEnv* env = NULL;
        if ((*vm)->GetEnv(vm, (void**)&env, JNI_VERSION_1_6) == JNI_OK) {
            jclass cls = (*env)->FindClass(env, "com/xrezt/javalauncher/engine/OnyxNativeBridge");
            if (cls) {
                g_onyx.bridgeClass = (jclass)(*env)->NewGlobalRef(env, cls);
                g_onyx.onNativeLogMethod = (*env)->GetStaticMethodID(
                    env, g_onyx.bridgeClass, "onNativeLog", "(Ljava/lang/String;)V"
                );
                g_onyx.onJvmExitMethod = (*env)->GetStaticMethodID(
                    env, g_onyx.bridgeClass, "onJvmExit", "(I)V"
                );
            } else if ((*env)->ExceptionCheck(env)) {
                (*env)->ExceptionClear(env);
            }
        }
    } else if (g_onyx.dalvikVm != vm) {
        g_onyx.runtimeVm = vm;
    }

    return JNI_VERSION_1_6;
}

EXTERNAL_API JNIEXPORT void JNICALL
Java_com_xrezt_javalauncher_engine_OnyxNativeBridge_nativeInitLogger(
    JNIEnv* env, jclass clazz, jstring logFilePath
) {
    const char* path = (*env)->GetStringUTFChars(env, logFilePath, NULL);
    if (path) {
        onyx_init_log_file(path);
        (*env)->ReleaseStringUTFChars(env, logFilePath, path);
    }
}

EXTERNAL_API JNIEXPORT void JNICALL
Java_com_xrezt_javalauncher_engine_OnyxNativeBridge_nativeInstallExitHook(
    JNIEnv* env, jclass clazz
) {
    onyx_install_exit_hook();
}

EXTERNAL_API JNIEXPORT jboolean JNICALL
Java_com_xrezt_javalauncher_engine_OnyxNativeBridge_nativeSetLdLibraryPath(
    JNIEnv* env, jclass clazz, jstring ldPath
) {
    const char* path = (*env)->GetStringUTFChars(env, ldPath, NULL);
    bool ok = false;
    if (path) {
        ok = onyx_update_ld_library_path(path);
        (*env)->ReleaseStringUTFChars(env, ldPath, path);
    }
    return ok ? JNI_TRUE : JNI_FALSE;
}

EXTERNAL_API JNIEXPORT void JNICALL
Java_com_xrezt_javalauncher_engine_OnyxNativeBridge_nativeSetEglLibrary(
    JNIEnv* env, jclass clazz, jstring eglPath
) {
    const char* path = eglPath ? (*env)->GetStringUTFChars(env, eglPath, NULL) : NULL;
    onyx_set_egl_library(path);
    if (path) {
        (*env)->ReleaseStringUTFChars(env, eglPath, path);
    }
}

EXTERNAL_API JNIEXPORT void JNICALL
Java_com_xrezt_javalauncher_engine_OnyxNativeBridge_nativeSetEnv(
    JNIEnv* env, jclass clazz, jstring key, jstring value
) {
    const char* k = (*env)->GetStringUTFChars(env, key, NULL);
    const char* v = (*env)->GetStringUTFChars(env, value, NULL);
    if (k && v) {
        setenv(k, v, 1);
    }
    if (k) (*env)->ReleaseStringUTFChars(env, key, k);
    if (v) (*env)->ReleaseStringUTFChars(env, value, v);
}

EXTERNAL_API JNIEXPORT jboolean JNICALL
Java_com_xrezt_javalauncher_engine_OnyxNativeBridge_nativeDlopen(
    JNIEnv* env, jclass clazz, jstring libPath
) {
    const char* path = (*env)->GetStringUTFChars(env, libPath, NULL);
    bool ok = false;
    if (path) {
        ok = onyx_dlopen_global(path);
        (*env)->ReleaseStringUTFChars(env, libPath, path);
    }
    return ok ? JNI_TRUE : JNI_FALSE;
}

EXTERNAL_API JNIEXPORT void JNICALL
Java_com_xrezt_javalauncher_engine_OnyxNativeBridge_nativeAttachSurface(
    JNIEnv* env, jclass clazz, jobject surface, jint width, jint height
) {
    ANativeWindow* win = surface ? ANativeWindow_fromSurface(env, surface) : NULL;
    onyx_egl_set_surface(win, (int)width, (int)height);
}

EXTERNAL_API JNIEXPORT jint JNICALL
Java_com_xrezt_javalauncher_engine_OnyxNativeBridge_nativeLaunchJvm(
    JNIEnv* env, jclass clazz, jstring jliPath, jobjectArray argsArray
) {
    if (atomic_exchange(&g_onyx.jvmRunning, true)) {
        onyx_write_log("[Onyx JRE] JVM already running in this process.");
        return -1;
    }

    onyx_install_exit_hook();
    redirect_stdio_to_log();

    const char* jliStr = (*env)->GetStringUTFChars(env, jliPath, NULL);
    if (!jliStr) {
        atomic_store(&g_onyx.jvmRunning, false);
        return -2;
    }

    dlerror();
    void* libjli = dlopen(jliStr, RTLD_LAZY | RTLD_GLOBAL);
    if (!libjli) {
        const char* err = dlerror();
        onyx_write_logf("[Onyx JRE] dlopen(%s) failed: %s", jliStr, err ? err : "unknown error");
        (*env)->ReleaseStringUTFChars(env, jliPath, jliStr);
        atomic_store(&g_onyx.jvmRunning, false);
        onyx_notify_kotlin_exit(-2);
        return -2;
    }
    onyx_write_logf("[Onyx JRE] Loaded libjli.so from %s", jliStr);
    (*env)->ReleaseStringUTFChars(env, jliPath, jliStr);

    JLI_Launch_t pJLI_Launch = (JLI_Launch_t)dlsym(libjli, "JLI_Launch");
    if (!pJLI_Launch) {
        onyx_write_log("[Onyx JRE] JLI_Launch symbol missing in libjli.so!");
        atomic_store(&g_onyx.jvmRunning, false);
        onyx_notify_kotlin_exit(-3);
        return -3;
    }

    jsize argc = (*env)->GetArrayLength(env, argsArray);
    char** argv = (char**)calloc((size_t)argc + 1, sizeof(char*));
    if (!argv) {
        atomic_store(&g_onyx.jvmRunning, false);
        return -4;
    }

    for (jsize i = 0; i < argc; ++i) {
        jstring jstr = (jstring)(*env)->GetObjectArrayElement(env, argsArray, i);
        const char* utf = jstr ? (*env)->GetStringUTFChars(env, jstr, NULL) : NULL;
        argv[i] = strdup(utf ? utf : "");
        if (utf) (*env)->ReleaseStringUTFChars(env, jstr, utf);
        if (jstr) (*env)->DeleteLocalRef(env, jstr);
    }

    reset_signals_for_hotspot();

    const char* prog = (argc > 0 && argv[0]) ? argv[0] : "java";
    onyx_write_logf("[Onyx JRE] Calling JLI_Launch with %d arguments (signals reset)...", (int)argc);

    jint exitCode = pJLI_Launch(
        (int)argc,
        argv,
        0, NULL,
        0, NULL,
        "1.8.0-internal",
        "1.8",
        prog,
        prog,
        JNI_FALSE,
        JNI_FALSE,
        JNI_FALSE,
        0
    );

    for (jsize i = 0; i < argc; ++i) {
        free(argv[i]);
    }
    free(argv);

    atomic_store(&g_onyx.jvmRunning, false);
    onyx_write_logf("[Onyx JRE] JLI_Launch returned with exit code %d", (int)exitCode);
    onyx_notify_kotlin_exit((int)exitCode);
    return exitCode;
}
