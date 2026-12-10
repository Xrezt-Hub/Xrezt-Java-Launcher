#include "onyx_environ.h"

#include <android/native_window_jni.h>
#include <dlfcn.h>
#include <signal.h>
#include <stdarg.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <unistd.h>

OnyxEnviron g_onyx;
static atomic_bool g_inited = false;
static atomic_bool g_stdioRedirected = false;

typedef jint (*JNI_CreateJavaVM_t)(JavaVM** pvm, void** penv, void* args);

/* HotSpot JVM diagnostic hooks registered via JavaVMOption */
static jint JNICALL onyx_jvm_vfprintf(FILE* fp, const char* format, va_list args) {
    (void)fp;
    char buf[2048];
    int n = vsnprintf(buf, sizeof(buf), format, args);
    if (n > 0) {
        /* Strip trailing newline to avoid double spacing in log */
        size_t len = strlen(buf);
        while (len > 0 && (buf[len - 1] == '\n' || buf[len - 1] == '\r')) {
            buf[--len] = '\0';
        }
        if (len > 0) {
            onyx_write_log_file_only(buf);
        }
    }
    return n;
}

static void JNICALL onyx_jvm_exit_hook(jint code) {
    onyx_write_logf("[Onyx JVM] HotSpot exit hook called with code %d", (int)code);
    atomic_store(&g_onyx.jvmRunning, false);
    onyx_notify_kotlin_exit((int)code);
    /* Pause briefly so latest.log flushes cleanly before process teardown */
    int fd = onyx_get_log_fd();
    if (fd >= 0) fsync(fd);
    pthread_exit(NULL);
}

static void JNICALL onyx_jvm_abort_hook(void) {
    onyx_write_log("[Onyx JVM] HotSpot abort hook triggered!");
    int fd = onyx_get_log_fd();
    if (fd >= 0) fsync(fd);
    atomic_store(&g_onyx.jvmRunning, false);
    onyx_notify_kotlin_exit(-6);
    pthread_exit(NULL);
}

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

static void log_java_throwable(JNIEnv* jvmEnv, jthrowable exc, int depth) {
    if (!exc || depth > 4) return;

    jclass throwableCls = (*jvmEnv)->FindClass(jvmEnv, "java/lang/Throwable");
    if (!throwableCls) return;

    jmethodID toStringMid = (*jvmEnv)->GetMethodID(jvmEnv, throwableCls, "toString", "()Ljava/lang/String;");
    jmethodID getStackMid = (*jvmEnv)->GetMethodID(jvmEnv, throwableCls, "getStackTrace", "()[Ljava/lang/StackTraceElement;");
    jmethodID getCauseMid = (*jvmEnv)->GetMethodID(jvmEnv, throwableCls, "getCause", "()Ljava/lang/Throwable;");

    if (toStringMid) {
        jstring str = (jstring)(*jvmEnv)->CallObjectMethod(jvmEnv, exc, toStringMid);
        if (str) {
            const char* utf = (*jvmEnv)->GetStringUTFChars(jvmEnv, str, NULL);
            if (utf) {
                onyx_write_logf("%s%s", depth == 0 ? "[Java Exception] " : "Caused by: ", utf);
                (*jvmEnv)->ReleaseStringUTFChars(jvmEnv, str, utf);
            }
            (*jvmEnv)->DeleteLocalRef(jvmEnv, str);
        }
    }

    if (getStackMid) {
        jobjectArray frames = (jobjectArray)(*jvmEnv)->CallObjectMethod(jvmEnv, exc, getStackMid);
        if (frames) {
            jsize count = (*jvmEnv)->GetArrayLength(jvmEnv, frames);
            jclass steCls = (*jvmEnv)->FindClass(jvmEnv, "java/lang/StackTraceElement");
            jmethodID steToStr = steCls ? (*jvmEnv)->GetMethodID(jvmEnv, steCls, "toString", "()Ljava/lang/String;") : NULL;
            jsize limit = count < 18 ? count : 18;
            for (jsize i = 0; i < limit; ++i) {
                jobject frame = (*jvmEnv)->GetObjectArrayElement(jvmEnv, frames, i);
                if (frame && steToStr) {
                    jstring fstr = (jstring)(*jvmEnv)->CallObjectMethod(jvmEnv, frame, steToStr);
                    if (fstr) {
                        const char* futf = (*jvmEnv)->GetStringUTFChars(jvmEnv, fstr, NULL);
                        if (futf) {
                            onyx_write_logf("    at %s", futf);
                            (*jvmEnv)->ReleaseStringUTFChars(jvmEnv, fstr, futf);
                        }
                        (*jvmEnv)->DeleteLocalRef(jvmEnv, fstr);
                    }
                    (*jvmEnv)->DeleteLocalRef(jvmEnv, frame);
                }
            }
            if (count > limit) {
                onyx_write_logf("    ... %d more frames", (int)(count - limit));
            }
            (*jvmEnv)->DeleteLocalRef(jvmEnv, frames);
        }
    }

    if (getCauseMid) {
        jthrowable cause = (jthrowable)(*jvmEnv)->CallObjectMethod(jvmEnv, exc, getCauseMid);
        if (cause) {
            log_java_throwable(jvmEnv, cause, depth + 1);
            (*jvmEnv)->DeleteLocalRef(jvmEnv, cause);
        }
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
    JNIEnv* env,
    jclass clazz,
    jstring jvmLibPath,
    jstring gameDirPath,
    jobjectArray jvmOptionsArray,
    jstring mainClassName,
    jobjectArray gameArgsArray
) {
    if (atomic_exchange(&g_onyx.jvmRunning, true)) {
        onyx_write_log("[Onyx JVM] JVM already running in this process.");
        return -1;
    }

    onyx_install_exit_hook();
    redirect_stdio_to_log();

    /* Ignore SIGPIPE cleanly while keeping Android ART SIGUSR1/SIGSEGV intact */
    signal(SIGPIPE, SIG_IGN);

    const char* gameDirStr = gameDirPath ? (*env)->GetStringUTFChars(env, gameDirPath, NULL) : NULL;
    if (gameDirStr) {
        if (chdir(gameDirStr) == 0) {
            onyx_write_logf("[Onyx JVM] Working directory set to %s", gameDirStr);
        }
        (*env)->ReleaseStringUTFChars(env, gameDirPath, gameDirStr);
    }

    const char* jvmStr = jvmLibPath ? (*env)->GetStringUTFChars(env, jvmLibPath, NULL) : NULL;
    if (!jvmStr) {
        atomic_store(&g_onyx.jvmRunning, false);
        return -2;
    }

    dlerror();
    void* libjvm = dlopen(jvmStr, RTLD_NOW | RTLD_GLOBAL);
    if (!libjvm) {
        const char* err = dlerror();
        onyx_write_logf("[Onyx JVM] dlopen(%s) failed: %s", jvmStr, err ? err : "unknown error");
        (*env)->ReleaseStringUTFChars(env, jvmLibPath, jvmStr);
        atomic_store(&g_onyx.jvmRunning, false);
        onyx_notify_kotlin_exit(-2);
        return -2;
    }
    (*env)->ReleaseStringUTFChars(env, jvmLibPath, jvmStr);

    JNI_CreateJavaVM_t pCreateJavaVM = (JNI_CreateJavaVM_t)dlsym(libjvm, "JNI_CreateJavaVM");
    if (!pCreateJavaVM) {
        onyx_write_log("[Onyx JVM] JNI_CreateJavaVM symbol not found in libjvm.so!");
        atomic_store(&g_onyx.jvmRunning, false);
        onyx_notify_kotlin_exit(-3);
        return -3;
    }

    jsize optCount = (*env)->GetArrayLength(env, jvmOptionsArray);
    jsize totalOpts = optCount + 3; /* +vfprintf, +exit, +abort */
    JavaVMOption* options = (JavaVMOption*)calloc((size_t)totalOpts, sizeof(JavaVMOption));
    char** optStrings = (char**)calloc((size_t)optCount, sizeof(char*));

    for (jsize i = 0; i < optCount; ++i) {
        jstring jopt = (jstring)(*env)->GetObjectArrayElement(env, jvmOptionsArray, i);
        const char* utf = jopt ? (*env)->GetStringUTFChars(env, jopt, NULL) : NULL;
        optStrings[i] = strdup(utf ? utf : "");
        options[i].optionString = optStrings[i];
        options[i].extraInfo = NULL;
        if (utf) (*env)->ReleaseStringUTFChars(env, jopt, utf);
        if (jopt) (*env)->DeleteLocalRef(env, jopt);
    }

    options[optCount].optionString = (char*)"vfprintf";
    options[optCount].extraInfo = (void*)onyx_jvm_vfprintf;
    options[optCount + 1].optionString = (char*)"exit";
    options[optCount + 1].extraInfo = (void*)onyx_jvm_exit_hook;
    options[optCount + 2].optionString = (char*)"abort";
    options[optCount + 2].extraInfo = (void*)onyx_jvm_abort_hook;

    /* Copy mainClass and gameArgs BEFORE creating HotSpot VM so we don't touch ART env later */
    const char* mainClsUtf = (*env)->GetStringUTFChars(env, mainClassName, NULL);
    char* mainClsInternal = strdup(mainClsUtf ? mainClsUtf : "net/minecraft/client/main/Main");
    if (mainClsUtf) (*env)->ReleaseStringUTFChars(env, mainClassName, mainClsUtf);
    for (char* p = mainClsInternal; *p; ++p) {
        if (*p == '.') *p = '/';
    }

    jsize gameArgCount = (*env)->GetArrayLength(env, gameArgsArray);
    char** gameArgsCopy = (char**)calloc((size_t)gameArgCount + 1, sizeof(char*));
    for (jsize i = 0; i < gameArgCount; ++i) {
        jstring jarg = (jstring)(*env)->GetObjectArrayElement(env, gameArgsArray, i);
        const char* utf = jarg ? (*env)->GetStringUTFChars(env, jarg, NULL) : NULL;
        gameArgsCopy[i] = strdup(utf ? utf : "");
        if (utf) (*env)->ReleaseStringUTFChars(env, jarg, utf);
        if (jarg) (*env)->DeleteLocalRef(env, jarg);
    }

    JavaVMInitArgs vmArgs;
    vmArgs.version = JNI_VERSION_1_8;
    vmArgs.nOptions = totalOpts;
    vmArgs.options = options;
    vmArgs.ignoreUnrecognized = JNI_TRUE;

    onyx_write_logf("[Onyx JVM] Calling JNI_CreateJavaVM (%d options)...", (int)totalOpts);
    JavaVM* runtimeVm = NULL;
    JNIEnv* jvmEnv = NULL;
    jint createRes = pCreateJavaVM(&runtimeVm, (void**)&jvmEnv, &vmArgs);

    for (jsize i = 0; i < optCount; ++i) {
        free(optStrings[i]);
    }
    free(optStrings);
    free(options);

    if (createRes != JNI_OK || !runtimeVm || !jvmEnv) {
        onyx_write_logf("[Onyx JVM] JNI_CreateJavaVM failed with code %d", (int)createRes);
        for (jsize i = 0; i < gameArgCount; ++i) free(gameArgsCopy[i]);
        free(gameArgsCopy);
        free(mainClsInternal);
        atomic_store(&g_onyx.jvmRunning, false);
        onyx_notify_kotlin_exit((int)createRes);
        return createRes;
    }

    g_onyx.runtimeVm = runtimeVm;
    onyx_write_logf("[Onyx JVM] HotSpot VM started! Loading main class: %s", mainClsInternal);

    jint exitCode = 0;
    jclass mainCls = (*jvmEnv)->FindClass(jvmEnv, mainClsInternal);
    if (!mainCls) {
        onyx_write_logf("[Onyx JVM] FindClass(%s) failed!", mainClsInternal);
        if ((*jvmEnv)->ExceptionCheck(jvmEnv)) {
            jthrowable exc = (*jvmEnv)->ExceptionOccurred(jvmEnv);
            (*jvmEnv)->ExceptionClear(jvmEnv);
            log_java_throwable(jvmEnv, exc, 0);
            (*jvmEnv)->DeleteLocalRef(jvmEnv, exc);
        }
        exitCode = -20;
    } else {
        jmethodID mainMid = (*jvmEnv)->GetStaticMethodID(jvmEnv, mainCls, "main", "([Ljava/lang/String;)V");
        if (!mainMid) {
            onyx_write_log("[Onyx JVM] main(String[]) method not found!");
            exitCode = -21;
        } else {
            jclass stringCls = (*jvmEnv)->FindClass(jvmEnv, "java/lang/String");
            jobjectArray jArgs = (*jvmEnv)->NewObjectArray(jvmEnv, gameArgCount, stringCls, NULL);
            for (jsize i = 0; i < gameArgCount; ++i) {
                jstring s = (*jvmEnv)->NewStringUTF(jvmEnv, gameArgsCopy[i]);
                (*jvmEnv)->SetObjectArrayElement(jvmEnv, jArgs, i, s);
                (*jvmEnv)->DeleteLocalRef(jvmEnv, s);
            }

            onyx_write_logf("[Onyx JVM] Invoking %s.main(%d args)...", mainClsInternal, (int)gameArgCount);
            (*jvmEnv)->CallStaticVoidMethod(jvmEnv, mainCls, mainMid, jArgs);

            if ((*jvmEnv)->ExceptionCheck(jvmEnv)) {
                jthrowable exc = (*jvmEnv)->ExceptionOccurred(jvmEnv);
                (*jvmEnv)->ExceptionClear(jvmEnv);
                log_java_throwable(jvmEnv, exc, 0);
                (*jvmEnv)->DeleteLocalRef(jvmEnv, exc);
                exitCode = 1;
            }
            (*jvmEnv)->DeleteLocalRef(jvmEnv, jArgs);
        }
        (*jvmEnv)->DeleteLocalRef(jvmEnv, mainCls);
    }

    for (jsize i = 0; i < gameArgCount; ++i) free(gameArgsCopy[i]);
    free(gameArgsCopy);
    free(mainClsInternal);

    onyx_write_logf("[Onyx JVM] Main returned (exitCode=%d).", (int)exitCode);
    (*runtimeVm)->DestroyJavaVM(runtimeVm);

    atomic_store(&g_onyx.jvmRunning, false);
    onyx_notify_kotlin_exit((int)exitCode);
    return exitCode;
}
