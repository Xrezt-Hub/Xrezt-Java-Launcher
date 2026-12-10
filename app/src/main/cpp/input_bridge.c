#include "onyx_environ.h"

#include <errno.h>
#include <math.h>
#include <string.h>
#include <time.h>

void onyx_input_init(void) {
    pthread_mutex_init(&g_onyx.eventLock, NULL);
    pthread_cond_init(&g_onyx.eventCond, NULL);
    g_onyx.eventHead = 0;
    g_onyx.eventTail = 0;
    g_onyx.eventWaitStopped = false;
    atomic_store(&g_onyx.stopPumping, false);
    g_onyx.cursorX = 640.0;
    g_onyx.cursorY = 360.0;
}

void onyx_push_event(const OnyxInputEvent* evt) {
    if (!evt) return;
    pthread_mutex_lock(&g_onyx.eventLock);
    int nextTail = (g_onyx.eventTail + 1) % ONYX_EVENT_QUEUE_SIZE;
    if (nextTail == g_onyx.eventHead) {
        g_onyx.eventHead = (g_onyx.eventHead + 1) % ONYX_EVENT_QUEUE_SIZE;
    }
    g_onyx.eventQueue[g_onyx.eventTail] = *evt;
    g_onyx.eventTail = nextTail;
    pthread_cond_broadcast(&g_onyx.eventCond);
    pthread_mutex_unlock(&g_onyx.eventLock);
}

void onyx_wake_event_wait(void) {
    pthread_mutex_lock(&g_onyx.eventLock);
    pthread_cond_broadcast(&g_onyx.eventCond);
    pthread_mutex_unlock(&g_onyx.eventLock);
}

static bool pop_event(OnyxInputEvent* out) {
    pthread_mutex_lock(&g_onyx.eventLock);
    if (g_onyx.eventHead == g_onyx.eventTail) {
        pthread_mutex_unlock(&g_onyx.eventLock);
        return false;
    }
    *out = g_onyx.eventQueue[g_onyx.eventHead];
    g_onyx.eventHead = (g_onyx.eventHead + 1) % ONYX_EVENT_QUEUE_SIZE;
    pthread_mutex_unlock(&g_onyx.eventLock);
    return true;
}

EXTERNAL_API void pojavStopPumping(void) {
    atomic_store(&g_onyx.stopPumping, true);
    onyx_wake_event_wait();
}

EXTERNAL_API void pojavPumpEvents(void* target) {
    if (atomic_load(&g_onyx.stopPumping)) return;
    void* win = target ? target : g_onyx.showingWindow;
    OnyxInputEvent evt;
    while (pop_event(&evt)) {
        switch (evt.type) {
            case ONYX_EVT_KEY:
                if (g_onyx.cbKey) {
                    g_onyx.cbKey(win, evt.i1, evt.i2, evt.i3, evt.i4);
                }
                break;
            case ONYX_EVT_CHAR:
                if (g_onyx.cbChar) {
                    g_onyx.cbChar(win, (unsigned int)evt.i1);
                }
                break;
            case ONYX_EVT_CHAR_MODS:
                if (g_onyx.cbCharMods) {
                    g_onyx.cbCharMods(win, (unsigned int)evt.i1, evt.i2);
                } else if (g_onyx.cbChar) {
                    g_onyx.cbChar(win, (unsigned int)evt.i1);
                }
                break;
            case ONYX_EVT_MOUSE_BUTTON:
                if (g_onyx.cbMouseButton) {
                    g_onyx.cbMouseButton(win, evt.i1, evt.i2, evt.i3);
                }
                break;
            case ONYX_EVT_CURSOR_POS:
                if (g_onyx.cbCursorPos) {
                    g_onyx.cbCursorPos(win, evt.d1, evt.d2);
                }
                break;
            case ONYX_EVT_SCROLL:
                if (g_onyx.cbScroll) {
                    g_onyx.cbScroll(win, evt.d1, evt.d2);
                }
                break;
            case ONYX_EVT_WINDOW_SIZE:
                if (g_onyx.cbWindowSize) {
                    g_onyx.cbWindowSize(win, evt.i1, evt.i2);
                }
                if (g_onyx.cbFramebufferSize) {
                    g_onyx.cbFramebufferSize(win, evt.i1, evt.i2);
                }
                break;
            default:
                break;
        }
    }
}

/* ======================== OnyxNativeBridge Input JNI ======================== */

EXTERNAL_API JNIEXPORT void JNICALL
Java_com_xrezt_javalauncher_engine_OnyxNativeBridge_nativeSendKey(
    JNIEnv* env, jclass clazz, jint keyCode, jboolean isDown
) {
    OnyxInputEvent evt;
    memset(&evt, 0, sizeof(evt));
    evt.type = ONYX_EVT_KEY;
    evt.i1 = (int)keyCode;
    evt.i2 = 0;
    evt.i3 = isDown ? 1 : 0; /* GLFW_PRESS=1, GLFW_RELEASE=0 */
    evt.i4 = 0;
    onyx_push_event(&evt);
}

EXTERNAL_API JNIEXPORT void JNICALL
Java_com_xrezt_javalauncher_engine_OnyxNativeBridge_nativeSendMouseButton(
    JNIEnv* env, jclass clazz, jint button, jboolean isDown
) {
    OnyxInputEvent evt;
    memset(&evt, 0, sizeof(evt));
    evt.type = ONYX_EVT_MOUSE_BUTTON;
    evt.i1 = (int)button;
    evt.i2 = isDown ? 1 : 0;
    evt.i3 = 0;
    onyx_push_event(&evt);
}

EXTERNAL_API JNIEXPORT void JNICALL
Java_com_xrezt_javalauncher_engine_OnyxNativeBridge_nativeSendCursorPos(
    JNIEnv* env, jclass clazz, jfloat x, jfloat y
) {
    g_onyx.cursorX = (double)x;
    g_onyx.cursorY = (double)y;
    OnyxInputEvent evt;
    memset(&evt, 0, sizeof(evt));
    evt.type = ONYX_EVT_CURSOR_POS;
    evt.d1 = g_onyx.cursorX;
    evt.d2 = g_onyx.cursorY;
    onyx_push_event(&evt);
}

EXTERNAL_API JNIEXPORT void JNICALL
Java_com_xrezt_javalauncher_engine_OnyxNativeBridge_nativeSendCursorDelta(
    JNIEnv* env, jclass clazz, jfloat dx, jfloat dy
) {
    g_onyx.cursorX += (double)dx;
    g_onyx.cursorY += (double)dy;
    OnyxInputEvent evt;
    memset(&evt, 0, sizeof(evt));
    evt.type = ONYX_EVT_CURSOR_POS;
    evt.d1 = g_onyx.cursorX;
    evt.d2 = g_onyx.cursorY;
    onyx_push_event(&evt);
}

EXTERNAL_API JNIEXPORT void JNICALL
Java_com_xrezt_javalauncher_engine_OnyxNativeBridge_nativeSendChar(
    JNIEnv* env, jclass clazz, jint codePoint
) {
    OnyxInputEvent evt;
    memset(&evt, 0, sizeof(evt));
    evt.type = ONYX_EVT_CHAR;
    evt.i1 = (int)codePoint;
    onyx_push_event(&evt);
}

EXTERNAL_API JNIEXPORT void JNICALL
Java_com_xrezt_javalauncher_engine_OnyxNativeBridge_nativeSendScroll(
    JNIEnv* env, jclass clazz, jdouble xOffset, jdouble yOffset
) {
    OnyxInputEvent evt;
    memset(&evt, 0, sizeof(evt));
    evt.type = ONYX_EVT_SCROLL;
    evt.d1 = (double)xOffset;
    evt.d2 = (double)yOffset;
    onyx_push_event(&evt);
}

EXTERNAL_API JNIEXPORT jint JNICALL
Java_com_xrezt_javalauncher_engine_OnyxNativeBridge_nativeGetFps(JNIEnv* env, jclass clazz) {
    return (jint)atomic_load(&g_onyx.currentFps);
}

EXTERNAL_API JNIEXPORT jboolean JNICALL
Java_com_xrezt_javalauncher_engine_OnyxNativeBridge_nativeIsGrabbing(JNIEnv* env, jclass clazz) {
    return atomic_load(&g_onyx.isGrabbing) ? JNI_TRUE : JNI_FALSE;
}

/* ======================== LWJGL3 org.lwjgl.glfw.GLFW JNI ======================== */

EXTERNAL_API JNIEXPORT void JNICALL
Java_org_lwjgl_glfw_GLFW_nativeInitializeGLFWNativeBridge(JNIEnv* env, jclass clazz) {
    onyx_write_log("[Onyx GLFW] nativeInitializeGLFWNativeBridge attached.");
}

EXTERNAL_API JNIEXPORT void JNICALL
Java_org_lwjgl_glfw_GLFW_nglfwSetShowingWindow(JNIEnv* env, jclass clazz, jlong window) {
    g_onyx.showingWindow = (void*)(intptr_t)window;
}

#define DEFINE_GLFW_CALLBACK_SETTER(NAME, FIELD, TYPE) \
EXTERNAL_API JNIEXPORT jlong JNICALL \
Java_org_lwjgl_glfw_GLFW_nglfwSet##NAME##Callback(JNIEnv* env, jclass clazz, jlong window, jlong callbackPtr) { \
    (void)window; \
    void* prev = (void*)g_onyx.FIELD; \
    g_onyx.FIELD = (TYPE)(intptr_t)callbackPtr; \
    return (jlong)(intptr_t)prev; \
}

DEFINE_GLFW_CALLBACK_SETTER(Key, cbKey, GLFWkeyfun_t)
DEFINE_GLFW_CALLBACK_SETTER(Char, cbChar, GLFWcharfun_t)
DEFINE_GLFW_CALLBACK_SETTER(CharMods, cbCharMods, GLFWcharmodsfun_t)
DEFINE_GLFW_CALLBACK_SETTER(CursorPos, cbCursorPos, GLFWcursorposfun_t)
DEFINE_GLFW_CALLBACK_SETTER(CursorEnter, cbCursorEnter, GLFWcursorenterfun_t)
DEFINE_GLFW_CALLBACK_SETTER(MouseButton, cbMouseButton, GLFWmousebuttonfun_t)
DEFINE_GLFW_CALLBACK_SETTER(Scroll, cbScroll, GLFWscrollfun_t)
DEFINE_GLFW_CALLBACK_SETTER(FramebufferSize, cbFramebufferSize, GLFWframebuffersizefun_t)
DEFINE_GLFW_CALLBACK_SETTER(WindowSize, cbWindowSize, GLFWwindowsizefun_t)
DEFINE_GLFW_CALLBACK_SETTER(WindowPos, cbWindowPos, GLFWwindowposfun_t)

/* GLFW Event Wait (LWJGL 3.3.3 & 3.4.1) */

EXTERNAL_API JNIEXPORT void JNICALL
Java_org_lwjgl_glfw_GLFW_gwResetEventWait(JNIEnv* env, jclass clazz) {
    pthread_mutex_lock(&g_onyx.eventLock);
    g_onyx.eventWaitStopped = false;
    pthread_mutex_unlock(&g_onyx.eventLock);
}

EXTERNAL_API JNIEXPORT void JNICALL
Java_org_lwjgl_glfw_GLFW_gwStopEventWait(JNIEnv* env, jclass clazz) {
    pthread_mutex_lock(&g_onyx.eventLock);
    g_onyx.eventWaitStopped = true;
    pthread_cond_broadcast(&g_onyx.eventCond);
    pthread_mutex_unlock(&g_onyx.eventLock);
}

EXTERNAL_API JNIEXPORT void JNICALL
Java_org_lwjgl_glfw_GLFW_gwPostEmptyEvent(JNIEnv* env, jclass clazz) {
    onyx_wake_event_wait();
}

EXTERNAL_API JNIEXPORT void JNICALL
Java_org_lwjgl_glfw_GLFW_gwWaitEvents(JNIEnv* env, jclass clazz) {
    pthread_mutex_lock(&g_onyx.eventLock);
    if (g_onyx.eventHead == g_onyx.eventTail && !g_onyx.eventWaitStopped) {
        pthread_cond_wait(&g_onyx.eventCond, &g_onyx.eventLock);
    }
    pthread_mutex_unlock(&g_onyx.eventLock);
}

EXTERNAL_API JNIEXPORT void JNICALL
Java_org_lwjgl_glfw_GLFW_gwWaitEventsTimeout(JNIEnv* env, jclass clazz, jdouble timeoutSec) {
    if (timeoutSec <= 0.0) return;
    struct timespec ts;
    clock_gettime(CLOCK_REALTIME, &ts);
    double whole = floor(timeoutSec);
    double frac = timeoutSec - whole;
    ts.tv_sec += (time_t)whole;
    ts.tv_nsec += (long)(frac * 1e9);
    if (ts.tv_nsec >= 1000000000L) {
        ts.tv_sec += 1;
        ts.tv_nsec -= 1000000000L;
    }

    pthread_mutex_lock(&g_onyx.eventLock);
    if (g_onyx.eventHead == g_onyx.eventTail && !g_onyx.eventWaitStopped) {
        pthread_cond_timedwait(&g_onyx.eventCond, &g_onyx.eventLock, &ts);
    }
    pthread_mutex_unlock(&g_onyx.eventLock);
}

/* ======================== LWJGL3 CallbackBridge JNI ======================== */

EXTERNAL_API JNIEXPORT jboolean JNICALL
Java_org_lwjgl_glfw_CallbackBridge_nativeAttachThreadToOther(
    JNIEnv* env, jclass clazz, jboolean isAndroid, jboolean isUseStackQueue
) {
    (void)isAndroid;
    (void)isUseStackQueue;
    return JNI_TRUE;
}

EXTERNAL_API JNIEXPORT void JNICALL
Java_org_lwjgl_glfw_CallbackBridge_nativeSetUseInputStackQueue(
    JNIEnv* env, jclass clazz, jboolean useInputStackQueue
) {
    (void)useInputStackQueue;
}

EXTERNAL_API JNIEXPORT jboolean JNICALL
Java_org_lwjgl_glfw_CallbackBridge_nativeSetInputReady(
    JNIEnv* env, jclass clazz, jboolean ready
) {
    atomic_store(&g_onyx.inputReady, ready == JNI_TRUE);
    return JNI_TRUE;
}

EXTERNAL_API JNIEXPORT void JNICALL
Java_org_lwjgl_glfw_CallbackBridge_nativeSetGrabbing(
    JNIEnv* env, jclass clazz, jboolean grabbing
) {
    atomic_store(&g_onyx.isGrabbing, grabbing == JNI_TRUE);
}

EXTERNAL_API JNIEXPORT jboolean JNICALL
Java_org_lwjgl_glfw_CallbackBridge_nativeIsGrabbing(JNIEnv* env, jclass clazz) {
    return atomic_load(&g_onyx.isGrabbing) ? JNI_TRUE : JNI_FALSE;
}

EXTERNAL_API JNIEXPORT jint JNICALL
Java_org_lwjgl_glfw_CallbackBridge_getCurrentFps(JNIEnv* env, jclass clazz) {
    return (jint)atomic_load(&g_onyx.currentFps);
}

EXTERNAL_API JNIEXPORT void JNICALL
Java_org_lwjgl_glfw_CallbackBridge_nativeSendData(
    JNIEnv* env, jclass clazz, jboolean isAndroid, jint type, jstring data
) {
    (void)isAndroid;
    (void)type;
    (void)data;
}

EXTERNAL_API JNIEXPORT jstring JNICALL
Java_org_lwjgl_glfw_CallbackBridge_nativeClipboard(
    JNIEnv* env, jclass clazz, jint action, jbyteArray copySrc
) {
    (void)action;
    (void)copySrc;
    return (*env)->NewStringUTF(env, "");
}

EXTERNAL_API JNIEXPORT jboolean JNICALL
Java_org_lwjgl_glfw_CallbackBridge_nativeNotifyLauncher(
    JNIEnv* env, jclass clazz, jint type, jintArray action
) {
    (void)type;
    (void)action;
    return JNI_TRUE;
}

EXTERNAL_API JNIEXPORT jboolean JNICALL
Java_org_lwjgl_glfw_CallbackBridge_nativeSendKey(
    JNIEnv* env, jclass clazz, jint key, jint scancode, jint action, jint mods
) {
    OnyxInputEvent evt;
    memset(&evt, 0, sizeof(evt));
    evt.type = ONYX_EVT_KEY;
    evt.i1 = key;
    evt.i2 = scancode;
    evt.i3 = action;
    evt.i4 = mods;
    onyx_push_event(&evt);
    return JNI_TRUE;
}

EXTERNAL_API JNIEXPORT jboolean JNICALL
Java_org_lwjgl_glfw_CallbackBridge_nativeSendChar(
    JNIEnv* env, jclass clazz, jchar codepoint
) {
    OnyxInputEvent evt;
    memset(&evt, 0, sizeof(evt));
    evt.type = ONYX_EVT_CHAR;
    evt.i1 = (int)codepoint;
    onyx_push_event(&evt);
    return JNI_TRUE;
}

EXTERNAL_API JNIEXPORT jboolean JNICALL
Java_org_lwjgl_glfw_CallbackBridge_nativeSendCharMods(
    JNIEnv* env, jclass clazz, jchar codepoint, jint mods
) {
    OnyxInputEvent evt;
    memset(&evt, 0, sizeof(evt));
    evt.type = ONYX_EVT_CHAR_MODS;
    evt.i1 = (int)codepoint;
    evt.i2 = mods;
    onyx_push_event(&evt);
    return JNI_TRUE;
}

EXTERNAL_API JNIEXPORT jboolean JNICALL
Java_org_lwjgl_glfw_CallbackBridge_nativeSendMouseButton(
    JNIEnv* env, jclass clazz, jint button, jint action, jint mods
) {
    OnyxInputEvent evt;
    memset(&evt, 0, sizeof(evt));
    evt.type = ONYX_EVT_MOUSE_BUTTON;
    evt.i1 = button;
    evt.i2 = action;
    evt.i3 = mods;
    onyx_push_event(&evt);
    return JNI_TRUE;
}

EXTERNAL_API JNIEXPORT jboolean JNICALL
Java_org_lwjgl_glfw_CallbackBridge_nativeSendCursorPos(
    JNIEnv* env, jclass clazz, jfloat x, jfloat y
) {
    g_onyx.cursorX = (double)x;
    g_onyx.cursorY = (double)y;
    OnyxInputEvent evt;
    memset(&evt, 0, sizeof(evt));
    evt.type = ONYX_EVT_CURSOR_POS;
    evt.d1 = g_onyx.cursorX;
    evt.d2 = g_onyx.cursorY;
    onyx_push_event(&evt);
    return JNI_TRUE;
}

EXTERNAL_API JNIEXPORT jboolean JNICALL
Java_org_lwjgl_glfw_CallbackBridge_nativeSendScroll(
    JNIEnv* env, jclass clazz, jdouble xoffset, jdouble yoffset
) {
    OnyxInputEvent evt;
    memset(&evt, 0, sizeof(evt));
    evt.type = ONYX_EVT_SCROLL;
    evt.d1 = xoffset;
    evt.d2 = yoffset;
    onyx_push_event(&evt);
    return JNI_TRUE;
}

EXTERNAL_API JNIEXPORT void JNICALL
Java_org_lwjgl_glfw_CallbackBridge_nativeSendScreenSize(
    JNIEnv* env, jclass clazz, jint width, jint height
) {
    atomic_store(&g_onyx.windowWidth, width);
    atomic_store(&g_onyx.windowHeight, height);
    OnyxInputEvent evt;
    memset(&evt, 0, sizeof(evt));
    evt.type = ONYX_EVT_WINDOW_SIZE;
    evt.i1 = width;
    evt.i2 = height;
    onyx_push_event(&evt);
}

EXTERNAL_API JNIEXPORT void JNICALL
Java_org_lwjgl_glfw_CallbackBridge_nativeSendWindowPos(
    JNIEnv* env, jclass clazz, jint x, jint y
) {
    if (g_onyx.cbWindowPos) {
        g_onyx.cbWindowPos(g_onyx.showingWindow, x, y);
    }
}

EXTERNAL_API JNIEXPORT void JNICALL
Java_org_lwjgl_glfw_CallbackBridge_nativeMoveWindow(
    JNIEnv* env, jclass clazz, jint x, jint y
) {
    if (g_onyx.cbWindowPos) {
        g_onyx.cbWindowPos(g_onyx.showingWindow, x, y);
    }
}

EXTERNAL_API JNIEXPORT void JNICALL
Java_org_lwjgl_glfw_CallbackBridge_nativePutMouseEventWithCoords(
    JNIEnv* env, jclass clazz, jint button, jint action, jint x, jint y, jint dz, jlong nanos
) {
    (void)dz;
    (void)nanos;
    Java_org_lwjgl_glfw_CallbackBridge_nativeSendCursorPos(env, clazz, (jfloat)x, (jfloat)y);
    Java_org_lwjgl_glfw_CallbackBridge_nativeSendMouseButton(env, clazz, button, action, 0);
}

EXTERNAL_API JNIEXPORT void JNICALL
Java_org_lwjgl_glfw_CallbackBridge_nativeSetWindowAttrib(
    JNIEnv* env, jclass clazz, jint attrib, jint value
) {
    (void)attrib;
    (void)value;
}
