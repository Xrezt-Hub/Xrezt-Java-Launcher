#include <jni.h>
#include <dlfcn.h>
#include <pthread.h>
#include <unistd.h>
#include <cstdlib>
#include <cstring>
#include <cstdio>
#include <string>
#include <vector>
#include <atomic>
#include <android/log.h>
#include <android/native_window.h>
#include <android/native_window_jni.h>

#define LOG_TAG "OnyxRuntime"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

static JavaVM* g_dalvikVm = nullptr;
static jclass g_bridgeClass = nullptr;
static jmethodID g_onNativeLogMethod = nullptr;
static jmethodID g_onJvmExitMethod = nullptr;

static ANativeWindow* g_nativeWindow = nullptr;
static std::atomic<int> g_windowWidth{1280};
static std::atomic<int> g_windowHeight{720};
static std::atomic<bool> g_jvmRunning{false};
static std::atomic<bool> g_grabbing{false};
static std::atomic<float> g_cursorX{640.0f};
static std::atomic<float> g_cursorY{360.0f};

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

static void emitLogToKotlin(const char* line) {
    if (!g_dalvikVm || !g_bridgeClass || !g_onNativeLogMethod || !line) return;
    JNIEnv* env = nullptr;
    bool attached = false;
    if (g_dalvikVm->GetEnv(reinterpret_cast<void**>(&env), JNI_VERSION_1_6) != JNI_OK) {
        if (g_dalvikVm->AttachCurrentThread(&env, nullptr) != JNI_OK) return;
        attached = true;
    }
    jstring jline = env->NewStringUTF(line);
    if (jline) {
        env->CallStaticVoidMethod(g_bridgeClass, g_onNativeLogMethod, jline);
        env->DeleteLocalRef(jline);
    }
    if (env->ExceptionCheck()) {
        env->ExceptionClear();
    }
    if (attached) {
        g_dalvikVm->DetachCurrentThread();
    }
}

static void* stdioReaderThread(void* arg) {
    int readFd = *reinterpret_cast<int*>(arg);
    free(arg);

    char buffer[1024];
    std::string lineAccum;
    ssize_t n;
    while ((n = read(readFd, buffer, sizeof(buffer) - 1)) > 0) {
        buffer[n] = '\0';
        for (ssize_t i = 0; i < n; ++i) {
            char c = buffer[i];
            if (c == '\n') {
                if (!lineAccum.empty()) {
                    LOGI("[JVM] %s", lineAccum.c_str());
                    emitLogToKotlin(lineAccum.c_str());
                    lineAccum.clear();
                }
            } else if (c != '\r') {
                lineAccum.push_back(c);
                if (lineAccum.size() >= 900) {
                    emitLogToKotlin(lineAccum.c_str());
                    lineAccum.clear();
                }
            }
        }
    }
    close(readFd);
    return nullptr;
}

extern "C" JNIEXPORT jint JNICALL JNI_OnLoad(JavaVM* vm, void* /*reserved*/) {
    g_dalvikVm = vm;
    JNIEnv* env = nullptr;
    if (vm->GetEnv(reinterpret_cast<void**>(&env), JNI_VERSION_1_6) == JNI_OK) {
        jclass cls = env->FindClass("com/xrezt/javalauncher/engine/OnyxNativeBridge");
        if (cls) {
            g_bridgeClass = reinterpret_cast<jclass>(env->NewGlobalRef(cls));
            g_onNativeLogMethod = env->GetStaticMethodID(
                g_bridgeClass, "onNativeLog", "(Ljava/lang/String;)V"
            );
            g_onJvmExitMethod = env->GetStaticMethodID(
                g_bridgeClass, "onJvmExit", "(I)V"
            );
        }
    }
    return JNI_VERSION_1_6;
}

extern "C" JNIEXPORT void JNICALL
Java_com_xrezt_javalauncher_engine_OnyxNativeBridge_nativeSetEnv(
    JNIEnv* env, jclass /*clazz*/, jstring key, jstring value
) {
    const char* k = env->GetStringUTFChars(key, nullptr);
    const char* v = env->GetStringUTFChars(value, nullptr);
    if (k && v) {
        setenv(k, v, 1);
    }
    if (k) env->ReleaseStringUTFChars(key, k);
    if (v) env->ReleaseStringUTFChars(value, v);
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_xrezt_javalauncher_engine_OnyxNativeBridge_nativeDlopen(
    JNIEnv* env, jclass /*clazz*/, jstring libPath
) {
    const char* path = env->GetStringUTFChars(libPath, nullptr);
    if (!path) return JNI_FALSE;
    void* handle = dlopen(path, RTLD_NOW | RTLD_GLOBAL);
    if (!handle) {
        const char* err = dlerror();
        LOGE("dlopen(%s) failed: %s", path, err ? err : "unknown");
        emitLogToKotlin(err ? err : "dlopen failed");
        env->ReleaseStringUTFChars(libPath, path);
        return JNI_FALSE;
    }
    LOGI("dlopen(%s) succeeded", path);
    env->ReleaseStringUTFChars(libPath, path);
    return JNI_TRUE;
}

extern "C" JNIEXPORT void JNICALL
Java_com_xrezt_javalauncher_engine_OnyxNativeBridge_nativeAttachSurface(
    JNIEnv* env, jclass /*clazz*/, jobject surface, jint width, jint height
) {
    if (g_nativeWindow != nullptr) {
        ANativeWindow_release(g_nativeWindow);
        g_nativeWindow = nullptr;
    }
    if (surface != nullptr) {
        g_nativeWindow = ANativeWindow_fromSurface(env, surface);
        if (g_nativeWindow != nullptr) {
            int w = width > 0 ? width : ANativeWindow_getWidth(g_nativeWindow);
            int h = height > 0 ? height : ANativeWindow_getHeight(g_nativeWindow);
            g_windowWidth.store(w);
            g_windowHeight.store(h);
            ANativeWindow_setBuffersGeometry(g_nativeWindow, w, h, WINDOW_FORMAT_RGBA_8888);

            char wBuf[32], hBuf[32], ptrBuf[64];
            snprintf(wBuf, sizeof(wBuf), "%d", w);
            snprintf(hBuf, sizeof(hBuf), "%d", h);
            snprintf(ptrBuf, sizeof(ptrBuf), "%lld", static_cast<long long>(reinterpret_cast<intptr_t>(g_nativeWindow)));
            setenv("ONYX_WINDOW_WIDTH", wBuf, 1);
            setenv("ONYX_WINDOW_HEIGHT", hBuf, 1);
            setenv("ONYX_NATIVE_WINDOW", ptrBuf, 1);
            LOGI("Attached ANativeWindow %p (%dx%d)", g_nativeWindow, w, h);
        }
    }
}

extern "C" JNIEXPORT jint JNICALL
Java_com_xrezt_javalauncher_engine_OnyxNativeBridge_nativeLaunchJvm(
    JNIEnv* env, jclass /*clazz*/, jstring jliPath, jobjectArray argsArray
) {
    if (g_jvmRunning.exchange(true)) {
        emitLogToKotlin("JVM instance already running.");
        return -1;
    }

    // Redirect stdout/stderr into live launcher log stream
    int pipeFds[2];
    if (pipe(pipeFds) == 0) {
        dup2(pipeFds[1], STDOUT_FILENO);
        dup2(pipeFds[1], STDERR_FILENO);
        close(pipeFds[1]);
        int* readFdPtr = static_cast<int*>(malloc(sizeof(int)));
        *readFdPtr = pipeFds[0];
        pthread_t tid;
        pthread_create(&tid, nullptr, stdioReaderThread, readFdPtr);
        pthread_detach(tid);
    }

    const char* jliStr = env->GetStringUTFChars(jliPath, nullptr);
    void* libjli = dlopen(jliStr, RTLD_NOW | RTLD_GLOBAL);
    if (!libjli) {
        const char* err = dlerror();
        LOGE("Failed to load libjli.so (%s): %s", jliStr, err ? err : "unknown");
        emitLogToKotlin(err ? err : "Failed to load libjli.so");
        env->ReleaseStringUTFChars(jliPath, jliStr);
        g_jvmRunning.store(false);
        return -2;
    }
    env->ReleaseStringUTFChars(jliPath, jliStr);

    auto pJLI_Launch = reinterpret_cast<JLI_Launch_t>(dlsym(libjli, "JLI_Launch"));
    if (!pJLI_Launch) {
        emitLogToKotlin("JLI_Launch symbol missing in libjli.so");
        g_jvmRunning.store(false);
        return -3;
    }

    jsize argc = env->GetArrayLength(argsArray);
    std::vector<char*> argv(argc + 1, nullptr);
    for (jsize i = 0; i < argc; ++i) {
        auto jstr = reinterpret_cast<jstring>(env->GetObjectArrayElement(argsArray, i));
        const char* utf = env->GetStringUTFChars(jstr, nullptr);
        argv[i] = strdup(utf ? utf : "");
        if (utf) env->ReleaseStringUTFChars(jstr, utf);
        env->DeleteLocalRef(jstr);
    }

    emitLogToKotlin("Starting OpenJDK JLI_Launch...");
    jint exitCode = pJLI_Launch(
        argc,
        argv.data(),
        0, nullptr,
        0, nullptr,
        "1.8.0-internal",
        "1.8",
        "java",
        "openjdk",
        JNI_FALSE,
        JNI_FALSE,
        JNI_FALSE,
        0
    );

    for (jsize i = 0; i < argc; ++i) {
        free(argv[i]);
    }
    g_jvmRunning.store(false);

    if (g_bridgeClass && g_onJvmExitMethod) {
        env->CallStaticVoidMethod(g_bridgeClass, g_onJvmExitMethod, exitCode);
    }
    return exitCode;
}

extern "C" JNIEXPORT void JNICALL
Java_com_xrezt_javalauncher_engine_OnyxNativeBridge_nativeSendKey(
    JNIEnv* /*env*/, jclass /*clazz*/, jint keyCode, jboolean isDown
) {
    LOGI("Key event: code=%d down=%d", keyCode, isDown ? 1 : 0);
}

extern "C" JNIEXPORT void JNICALL
Java_com_xrezt_javalauncher_engine_OnyxNativeBridge_nativeSendMouseButton(
    JNIEnv* /*env*/, jclass /*clazz*/, jint button, jboolean isDown
) {
    LOGI("Mouse button: btn=%d down=%d", button, isDown ? 1 : 0);
}

extern "C" JNIEXPORT void JNICALL
Java_com_xrezt_javalauncher_engine_OnyxNativeBridge_nativeSendCursorPos(
    JNIEnv* /*env*/, jclass /*clazz*/, jfloat x, jfloat y
) {
    g_cursorX.store(x);
    g_cursorY.store(y);
}

extern "C" JNIEXPORT void JNICALL
Java_com_xrezt_javalauncher_engine_OnyxNativeBridge_nativeSendChar(
    JNIEnv* /*env*/, jclass /*clazz*/, jint codePoint
) {
    LOGI("Char input: U+%04X", codePoint);
}

// Compatibility exports for LWJGL3 CallbackBridge
extern "C" JNIEXPORT jboolean JNICALL
Java_org_lwjgl_glfw_CallbackBridge_nativeAttachThreadToOther(
    JNIEnv* /*env*/, jclass /*clazz*/, jboolean /*isAndroid*/, jboolean /*isUseStackQueue*/
) {
    return JNI_TRUE;
}

extern "C" JNIEXPORT void JNICALL
Java_org_lwjgl_glfw_CallbackBridge_nativeSetUseInputStackQueue(
    JNIEnv* /*env*/, jclass /*clazz*/, jboolean /*useInputStackQueue*/
) {}

extern "C" JNIEXPORT void JNICALL
Java_org_lwjgl_glfw_CallbackBridge_nativeSetGrabbing(
    JNIEnv* /*env*/, jclass /*clazz*/, jboolean grabbing
) {
    g_grabbing.store(grabbing == JNI_TRUE);
}

extern "C" JNIEXPORT void JNICALL
Java_org_lwjgl_glfw_CallbackBridge_nativeSendKey(
    JNIEnv* /*env*/, jclass /*clazz*/, jint key, jint /*scancode*/, jint action, jint /*mods*/
) {
    LOGI("GLFW CallbackBridge Key: key=%d action=%d", key, action);
}

extern "C" JNIEXPORT void JNICALL
Java_org_lwjgl_glfw_CallbackBridge_nativeSendMouseButton(
    JNIEnv* /*env*/, jclass /*clazz*/, jint button, jint action, jint /*mods*/
) {
    LOGI("GLFW CallbackBridge Mouse: btn=%d action=%d", button, action);
}

extern "C" JNIEXPORT void JNICALL
Java_org_lwjgl_glfw_CallbackBridge_nativeSendCursorPos(
    JNIEnv* /*env*/, jclass /*clazz*/, jfloat x, jfloat y
) {
    g_cursorX.store(x);
    g_cursorY.store(y);
}

extern "C" JNIEXPORT void JNICALL
Java_org_lwjgl_glfw_CallbackBridge_nativeSendChar(
    JNIEnv* /*env*/, jclass /*clazz*/, jchar codepoint
) {
    LOGI("GLFW CallbackBridge Char: %d", codepoint);
}

extern "C" JNIEXPORT void JNICALL
Java_org_lwjgl_glfw_CallbackBridge_nativeSendCharMods(
    JNIEnv* /*env*/, jclass /*clazz*/, jchar codepoint, jint /*mods*/
) {
    LOGI("GLFW CallbackBridge CharMods: %d", codepoint);
}

extern "C" JNIEXPORT void JNICALL
Java_org_lwjgl_glfw_CallbackBridge_nativeSendScroll(
    JNIEnv* /*env*/, jclass /*clazz*/, jdouble /*xoffset*/, jdouble /*yoffset*/
) {}

extern "C" JNIEXPORT void JNICALL
Java_org_lwjgl_glfw_CallbackBridge_nativeSendScreenSize(
    JNIEnv* /*env*/, jclass /*clazz*/, jint width, jint height
) {
    g_windowWidth.store(width);
    g_windowHeight.store(height);
}
