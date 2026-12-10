#pragma once

#include <jni.h>
#include <stdint.h>
#include <stdbool.h>
#include <stdatomic.h>
#include <pthread.h>
#include <android/native_window.h>
#include <EGL/egl.h>

#define EXTERNAL_API __attribute__((visibility("default"), used))
#define ONYX_LOG_TAG "OnyxEngine"
#define ONYX_EVENT_QUEUE_SIZE 512

typedef enum {
    ONYX_EVT_NONE = 0,
    ONYX_EVT_KEY = 1,
    ONYX_EVT_CHAR = 2,
    ONYX_EVT_CHAR_MODS = 3,
    ONYX_EVT_MOUSE_BUTTON = 4,
    ONYX_EVT_CURSOR_POS = 5,
    ONYX_EVT_SCROLL = 6,
    ONYX_EVT_WINDOW_SIZE = 7
} OnyxEventType;

typedef struct {
    OnyxEventType type;
    int i1;
    int i2;
    int i3;
    int i4;
    double d1;
    double d2;
} OnyxInputEvent;

typedef void (*GLFWkeyfun_t)(void* window, int key, int scancode, int action, int mods);
typedef void (*GLFWcharfun_t)(void* window, unsigned int codepoint);
typedef void (*GLFWcharmodsfun_t)(void* window, unsigned int codepoint, int mods);
typedef void (*GLFWcursorposfun_t)(void* window, double xpos, double ypos);
typedef void (*GLFWcursorenterfun_t)(void* window, int entered);
typedef void (*GLFWmousebuttonfun_t)(void* window, int button, int action, int mods);
typedef void (*GLFWscrollfun_t)(void* window, double xoffset, double yoffset);
typedef void (*GLFWframebuffersizefun_t)(void* window, int width, int height);
typedef void (*GLFWwindowsizefun_t)(void* window, int width, int height);
typedef void (*GLFWwindowposfun_t)(void* window, int xpos, int ypos);

typedef struct {
    JavaVM* dalvikVm;
    JavaVM* runtimeVm;
    jclass bridgeClass;
    jmethodID onNativeLogMethod;
    jmethodID onJvmExitMethod;

    pthread_mutex_t windowLock;
    ANativeWindow* nativeWindow;
    atomic_int windowWidth;
    atomic_int windowHeight;
    atomic_bool surfaceDirty;

    EGLDisplay eglDisplay;
    EGLConfig eglConfig;
    EGLSurface eglSurface;
    EGLContext eglCurrentContext;
    void* rendererHandle;
    void* eglHandle;
    char eglLibPath[512];

    void* showingWindow;
    atomic_bool jvmRunning;
    atomic_bool inputReady;
    atomic_bool isGrabbing;
    atomic_bool stopPumping;
    atomic_int currentFps;
    atomic_int lastExitCode;

    double cursorX;
    double cursorY;

    pthread_mutex_t eventLock;
    pthread_cond_t eventCond;
    bool eventWaitStopped;
    OnyxInputEvent eventQueue[ONYX_EVENT_QUEUE_SIZE];
    int eventHead;
    int eventTail;

    GLFWkeyfun_t cbKey;
    GLFWcharfun_t cbChar;
    GLFWcharmodsfun_t cbCharMods;
    GLFWcursorposfun_t cbCursorPos;
    GLFWcursorenterfun_t cbCursorEnter;
    GLFWmousebuttonfun_t cbMouseButton;
    GLFWscrollfun_t cbScroll;
    GLFWframebuffersizefun_t cbFramebufferSize;
    GLFWwindowsizefun_t cbWindowSize;
    GLFWwindowposfun_t cbWindowPos;
} OnyxEnviron;

extern OnyxEnviron g_onyx;

/* Logging & Exit Hook */
void onyx_init_log_file(const char* path);
int onyx_get_log_fd(void);
void onyx_write_log(const char* line);
void onyx_write_log_file_only(const char* line);
void onyx_write_logf(const char* fmt, ...);
void onyx_install_exit_hook(void);
void onyx_notify_kotlin_exit(int code);

/* Linker Bridge */
bool onyx_update_ld_library_path(const char* ldPath);
bool onyx_dlopen_global(const char* path);

/* Input Queue */
void onyx_input_init(void);
void onyx_push_event(const OnyxInputEvent* evt);
void onyx_wake_event_wait(void);
EXTERNAL_API void pojavPumpEvents(void* target);
EXTERNAL_API void pojavStopPumping(void);

/* EGL Bridge */
void onyx_set_egl_library(const char* path);
void onyx_egl_set_surface(ANativeWindow* win, int width, int height);
EXTERNAL_API int pojavInit(void);
EXTERNAL_API int pojavInitContext(void);
EXTERNAL_API void pojavInitOpenGL(void);
EXTERNAL_API void* pojavCreateContext(void* shareCtx);
EXTERNAL_API void pojavMakeCurrent(void* ctx);
EXTERNAL_API void* pojavGetCurrentContext(void);
EXTERNAL_API void pojavSwapBuffers(void);
EXTERNAL_API void pojavSwapInterval(int interval);
EXTERNAL_API void pojavSetWindowHint(int hint, int value);
EXTERNAL_API void pojavTerminate(void);
EXTERNAL_API void* pojavGetProcAddress(const char* name);
