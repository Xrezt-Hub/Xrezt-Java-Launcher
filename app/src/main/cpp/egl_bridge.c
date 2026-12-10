#include "onyx_environ.h"

#include <dlfcn.h>
#include <stdlib.h>
#include <string.h>
#include <time.h>

typedef EGLDisplay (*pfn_eglGetDisplay)(EGLNativeDisplayType);
typedef EGLBoolean (*pfn_eglInitialize)(EGLDisplay, EGLint*, EGLint*);
typedef EGLBoolean (*pfn_eglChooseConfig)(EGLDisplay, const EGLint*, EGLConfig*, EGLint, EGLint*);
typedef EGLBoolean (*pfn_eglGetConfigAttrib)(EGLDisplay, EGLConfig, EGLint, EGLint*);
typedef EGLSurface (*pfn_eglCreateWindowSurface)(EGLDisplay, EGLConfig, EGLNativeWindowType, const EGLint*);
typedef EGLContext (*pfn_eglCreateContext)(EGLDisplay, EGLConfig, EGLContext, const EGLint*);
typedef EGLBoolean (*pfn_eglMakeCurrent)(EGLDisplay, EGLSurface, EGLSurface, EGLContext);
typedef EGLContext (*pfn_eglGetCurrentContext)(void);
typedef EGLBoolean (*pfn_eglSwapBuffers)(EGLDisplay, EGLSurface);
typedef EGLBoolean (*pfn_eglSwapInterval)(EGLDisplay, EGLint);
typedef EGLBoolean (*pfn_eglDestroySurface)(EGLDisplay, EGLSurface);
typedef EGLBoolean (*pfn_eglDestroyContext)(EGLDisplay, EGLContext);
typedef EGLBoolean (*pfn_eglTerminate)(EGLDisplay);
typedef EGLint (*pfn_eglGetError)(void);
typedef __eglMustCastToProperFunctionPointerType (*pfn_eglGetProcAddress)(const char*);

static pfn_eglGetDisplay fn_eglGetDisplay = NULL;
static pfn_eglInitialize fn_eglInitialize = NULL;
static pfn_eglChooseConfig fn_eglChooseConfig = NULL;
static pfn_eglGetConfigAttrib fn_eglGetConfigAttrib = NULL;
static pfn_eglCreateWindowSurface fn_eglCreateWindowSurface = NULL;
static pfn_eglCreateContext fn_eglCreateContext = NULL;
static pfn_eglMakeCurrent fn_eglMakeCurrent = NULL;
static pfn_eglGetCurrentContext fn_eglGetCurrentContext = NULL;
static pfn_eglSwapBuffers fn_eglSwapBuffers = NULL;
static pfn_eglSwapInterval fn_eglSwapInterval = NULL;
static pfn_eglDestroySurface fn_eglDestroySurface = NULL;
static pfn_eglDestroyContext fn_eglDestroyContext = NULL;
static pfn_eglTerminate fn_eglTerminate = NULL;
static pfn_eglGetError fn_eglGetError = NULL;
static pfn_eglGetProcAddress fn_eglGetProcAddress = NULL;

static uint64_t g_fpsLastMs = 0;
static int g_fpsFrameCount = 0;

static uint64_t now_ms(void) {
    struct timespec ts;
    clock_gettime(CLOCK_MONOTONIC, &ts);
    return (uint64_t)ts.tv_sec * 1000ULL + (uint64_t)(ts.tv_nsec / 1000000L);
}

void onyx_set_egl_library(const char* path) {
    pthread_mutex_lock(&g_onyx.windowLock);
    if (path && path[0] != '\0') {
        strncpy(g_onyx.eglLibPath, path, sizeof(g_onyx.eglLibPath) - 1);
        g_onyx.eglLibPath[sizeof(g_onyx.eglLibPath) - 1] = '\0';
    } else {
        g_onyx.eglLibPath[0] = '\0';
    }
    fn_eglGetDisplay = NULL;
    pthread_mutex_unlock(&g_onyx.windowLock);
}

static void* resolve_egl_sym(void* primary, void* fallback, const char* name) {
    void* sym = primary ? dlsym(primary, name) : NULL;
    if (!sym && fallback) sym = dlsym(fallback, name);
    if (!sym) sym = dlsym(RTLD_DEFAULT, name);
    return sym;
}

static bool load_egl_functions_locked(void) {
    if (fn_eglGetDisplay != NULL) return true;

    void* customHandle = NULL;
    if (g_onyx.eglLibPath[0] != '\0') {
        dlerror();
        customHandle = dlopen(g_onyx.eglLibPath, RTLD_NOW | RTLD_GLOBAL);
        if (customHandle) {
            onyx_write_logf("[Onyx EGL] Using custom EGL provider: %s", g_onyx.eglLibPath);
        } else {
            const char* err = dlerror();
            onyx_write_logf("[Onyx EGL] Custom EGL load failed (%s): %s; falling back to libEGL.so",
                            g_onyx.eglLibPath, err ? err : "unknown");
        }
    }

    void* sysEgl = dlopen("libEGL.so", RTLD_NOW | RTLD_GLOBAL);
    g_onyx.eglHandle = customHandle ? customHandle : sysEgl;

    fn_eglGetDisplay = (pfn_eglGetDisplay)resolve_egl_sym(customHandle, sysEgl, "eglGetDisplay");
    fn_eglInitialize = (pfn_eglInitialize)resolve_egl_sym(customHandle, sysEgl, "eglInitialize");
    fn_eglChooseConfig = (pfn_eglChooseConfig)resolve_egl_sym(customHandle, sysEgl, "eglChooseConfig");
    fn_eglGetConfigAttrib = (pfn_eglGetConfigAttrib)resolve_egl_sym(customHandle, sysEgl, "eglGetConfigAttrib");
    fn_eglCreateWindowSurface = (pfn_eglCreateWindowSurface)resolve_egl_sym(customHandle, sysEgl, "eglCreateWindowSurface");
    fn_eglCreateContext = (pfn_eglCreateContext)resolve_egl_sym(customHandle, sysEgl, "eglCreateContext");
    fn_eglMakeCurrent = (pfn_eglMakeCurrent)resolve_egl_sym(customHandle, sysEgl, "eglMakeCurrent");
    fn_eglGetCurrentContext = (pfn_eglGetCurrentContext)resolve_egl_sym(customHandle, sysEgl, "eglGetCurrentContext");
    fn_eglSwapBuffers = (pfn_eglSwapBuffers)resolve_egl_sym(customHandle, sysEgl, "eglSwapBuffers");
    fn_eglSwapInterval = (pfn_eglSwapInterval)resolve_egl_sym(customHandle, sysEgl, "eglSwapInterval");
    fn_eglDestroySurface = (pfn_eglDestroySurface)resolve_egl_sym(customHandle, sysEgl, "eglDestroySurface");
    fn_eglDestroyContext = (pfn_eglDestroyContext)resolve_egl_sym(customHandle, sysEgl, "eglDestroyContext");
    fn_eglTerminate = (pfn_eglTerminate)resolve_egl_sym(customHandle, sysEgl, "eglTerminate");
    fn_eglGetError = (pfn_eglGetError)resolve_egl_sym(customHandle, sysEgl, "eglGetError");
    fn_eglGetProcAddress = (pfn_eglGetProcAddress)resolve_egl_sym(customHandle, sysEgl, "eglGetProcAddress");

    if (!fn_eglGetDisplay || !fn_eglInitialize || !fn_eglChooseConfig ||
        !fn_eglCreateWindowSurface || !fn_eglCreateContext || !fn_eglMakeCurrent || !fn_eglSwapBuffers) {
        fn_eglGetDisplay = eglGetDisplay;
        fn_eglInitialize = eglInitialize;
        fn_eglChooseConfig = eglChooseConfig;
        fn_eglGetConfigAttrib = eglGetConfigAttrib;
        fn_eglCreateWindowSurface = eglCreateWindowSurface;
        fn_eglCreateContext = eglCreateContext;
        fn_eglMakeCurrent = eglMakeCurrent;
        fn_eglGetCurrentContext = eglGetCurrentContext;
        fn_eglSwapBuffers = eglSwapBuffers;
        fn_eglSwapInterval = eglSwapInterval;
        fn_eglDestroySurface = eglDestroySurface;
        fn_eglDestroyContext = eglDestroyContext;
        fn_eglTerminate = eglTerminate;
        fn_eglGetError = eglGetError;
        fn_eglGetProcAddress = eglGetProcAddress;
    }
    return true;
}

void onyx_egl_set_surface(ANativeWindow* win, int width, int height) {
    pthread_mutex_lock(&g_onyx.windowLock);
    if (g_onyx.nativeWindow != NULL && g_onyx.nativeWindow != win) {
        ANativeWindow_release(g_onyx.nativeWindow);
    }
    g_onyx.nativeWindow = win;
    if (win != NULL) {
        int w = width > 0 ? width : ANativeWindow_getWidth(win);
        int h = height > 0 ? height : ANativeWindow_getHeight(win);
        if (w <= 0) w = 1280;
        if (h <= 0) h = 720;
        atomic_store(&g_onyx.windowWidth, w);
        atomic_store(&g_onyx.windowHeight, h);
        ANativeWindow_setBuffersGeometry(win, w, h, WINDOW_FORMAT_RGBA_8888);
        atomic_store(&g_onyx.surfaceDirty, true);

        OnyxInputEvent evt;
        memset(&evt, 0, sizeof(evt));
        evt.type = ONYX_EVT_WINDOW_SIZE;
        evt.i1 = w;
        evt.i2 = h;
        onyx_push_event(&evt);
    }
    pthread_mutex_unlock(&g_onyx.windowLock);
}

static bool ensure_egl_surface_locked(void) {
    if (g_onyx.eglDisplay == EGL_NO_DISPLAY || g_onyx.eglConfig == NULL) {
        return false;
    }
    if (g_onyx.eglSurface != EGL_NO_SURFACE && !atomic_load(&g_onyx.surfaceDirty)) {
        return true;
    }
    if (g_onyx.nativeWindow == NULL) {
        return false;
    }

    if (g_onyx.eglSurface != EGL_NO_SURFACE) {
        fn_eglMakeCurrent(g_onyx.eglDisplay, EGL_NO_SURFACE, EGL_NO_SURFACE, EGL_NO_CONTEXT);
        fn_eglDestroySurface(g_onyx.eglDisplay, g_onyx.eglSurface);
        g_onyx.eglSurface = EGL_NO_SURFACE;
    }

    EGLint format = 0;
    if (fn_eglGetConfigAttrib && fn_eglGetConfigAttrib(g_onyx.eglDisplay, g_onyx.eglConfig, EGL_NATIVE_VISUAL_ID, &format) && format != 0) {
        int w = atomic_load(&g_onyx.windowWidth);
        int h = atomic_load(&g_onyx.windowHeight);
        ANativeWindow_setBuffersGeometry(g_onyx.nativeWindow, w, h, format);
    }

    g_onyx.eglSurface = fn_eglCreateWindowSurface(
        g_onyx.eglDisplay, g_onyx.eglConfig, g_onyx.nativeWindow, NULL
    );
    if (g_onyx.eglSurface == EGL_NO_SURFACE) {
        onyx_write_logf("[Onyx EGL] eglCreateWindowSurface failed: 0x%x", fn_eglGetError ? fn_eglGetError() : 0);
        return false;
    }
    atomic_store(&g_onyx.surfaceDirty, false);
    return true;
}

EXTERNAL_API int pojavInit(void) {
    pthread_mutex_lock(&g_onyx.windowLock);
    load_egl_functions_locked();

    if (g_onyx.eglDisplay == EGL_NO_DISPLAY) {
        g_onyx.eglDisplay = fn_eglGetDisplay(EGL_DEFAULT_DISPLAY);
        if (g_onyx.eglDisplay == EGL_NO_DISPLAY) {
            onyx_write_log("[Onyx EGL] eglGetDisplay(EGL_DEFAULT_DISPLAY) failed.");
            pthread_mutex_unlock(&g_onyx.windowLock);
            return 0;
        }

        EGLint major = 0, minor = 0;
        if (!fn_eglInitialize(g_onyx.eglDisplay, &major, &minor)) {
            onyx_write_logf("[Onyx EGL] eglInitialize failed: 0x%x", fn_eglGetError ? fn_eglGetError() : 0);
            g_onyx.eglDisplay = EGL_NO_DISPLAY;
            pthread_mutex_unlock(&g_onyx.windowLock);
            return 0;
        }
        onyx_write_logf("[Onyx EGL] Initialized EGL %d.%d", major, minor);

        const EGLint configAttribsES3[] = {
            EGL_SURFACE_TYPE, EGL_WINDOW_BIT,
            EGL_RENDERABLE_TYPE, EGL_OPENGL_ES3_BIT,
            EGL_RED_SIZE, 8,
            EGL_GREEN_SIZE, 8,
            EGL_BLUE_SIZE, 8,
            EGL_ALPHA_SIZE, 8,
            EGL_DEPTH_SIZE, 24,
            EGL_STENCIL_SIZE, 8,
            EGL_NONE
        };
        const EGLint configAttribsES2[] = {
            EGL_SURFACE_TYPE, EGL_WINDOW_BIT,
            EGL_RENDERABLE_TYPE, EGL_OPENGL_ES2_BIT,
            EGL_RED_SIZE, 8,
            EGL_GREEN_SIZE, 8,
            EGL_BLUE_SIZE, 8,
            EGL_ALPHA_SIZE, 8,
            EGL_DEPTH_SIZE, 16,
            EGL_NONE
        };

        EGLint numConfigs = 0;
        if (!fn_eglChooseConfig(g_onyx.eglDisplay, configAttribsES3, &g_onyx.eglConfig, 1, &numConfigs) || numConfigs == 0) {
            if (!fn_eglChooseConfig(g_onyx.eglDisplay, configAttribsES2, &g_onyx.eglConfig, 1, &numConfigs) || numConfigs == 0) {
                onyx_write_logf("[Onyx EGL] eglChooseConfig failed: 0x%x", fn_eglGetError ? fn_eglGetError() : 0);
                pthread_mutex_unlock(&g_onyx.windowLock);
                return 0;
            }
        }
    }

    bool ok = ensure_egl_surface_locked();
    pthread_mutex_unlock(&g_onyx.windowLock);
    return ok ? 1 : 0;
}

EXTERNAL_API int pojavInitContext(void) {
    return pojavInit();
}

EXTERNAL_API void pojavInitOpenGL(void) {
    pojavInit();
}

EXTERNAL_API void pojavSetWindowHint(int hint, int value) {
    (void)hint;
    (void)value;
}

EXTERNAL_API void* pojavCreateContext(void* shareCtx) {
    if (g_onyx.eglDisplay == EGL_NO_DISPLAY) {
        if (!pojavInit()) return NULL;
    }

    EGLContext share = (shareCtx != NULL) ? (EGLContext)shareCtx : EGL_NO_CONTEXT;
    const int versions[][2] = { {3, 2}, {3, 1}, {3, 0}, {2, 0} };

    EGLContext ctx = EGL_NO_CONTEXT;
    for (size_t i = 0; i < 4; ++i) {
        const EGLint ctxAttribs[] = {
            EGL_CONTEXT_MAJOR_VERSION, versions[i][0],
            EGL_CONTEXT_MINOR_VERSION, versions[i][1],
            EGL_NONE
        };
        ctx = fn_eglCreateContext(g_onyx.eglDisplay, g_onyx.eglConfig, share, ctxAttribs);
        if (ctx != EGL_NO_CONTEXT) {
            onyx_write_logf("[Onyx EGL] Created GLES %d.%d context %p", versions[i][0], versions[i][1], ctx);
            break;
        }
    }

    if (ctx == EGL_NO_CONTEXT) {
        onyx_write_logf("[Onyx EGL] eglCreateContext failed: 0x%x", fn_eglGetError ? fn_eglGetError() : 0);
        return NULL;
    }
    return (void*)ctx;
}

EXTERNAL_API void pojavMakeCurrent(void* ctx) {
    pthread_mutex_lock(&g_onyx.windowLock);
    if (g_onyx.eglDisplay == EGL_NO_DISPLAY || !fn_eglMakeCurrent) {
        pthread_mutex_unlock(&g_onyx.windowLock);
        return;
    }

    if (ctx == NULL) {
        fn_eglMakeCurrent(g_onyx.eglDisplay, EGL_NO_SURFACE, EGL_NO_SURFACE, EGL_NO_CONTEXT);
        g_onyx.eglCurrentContext = EGL_NO_CONTEXT;
        pthread_mutex_unlock(&g_onyx.windowLock);
        return;
    }

    ensure_egl_surface_locked();
    if (!fn_eglMakeCurrent(g_onyx.eglDisplay, g_onyx.eglSurface, g_onyx.eglSurface, (EGLContext)ctx)) {
        onyx_write_logf("[Onyx EGL] eglMakeCurrent(%p) failed: 0x%x", ctx, fn_eglGetError ? fn_eglGetError() : 0);
    } else {
        g_onyx.eglCurrentContext = (EGLContext)ctx;
    }
    pthread_mutex_unlock(&g_onyx.windowLock);
}

EXTERNAL_API void* pojavGetCurrentContext(void) {
    if (fn_eglGetCurrentContext) {
        EGLContext cur = fn_eglGetCurrentContext();
        if (cur != EGL_NO_CONTEXT) return (void*)cur;
    }
    return (void*)g_onyx.eglCurrentContext;
}

EXTERNAL_API void pojavSwapBuffers(void) {
    pthread_mutex_lock(&g_onyx.windowLock);
    if (g_onyx.eglDisplay != EGL_NO_DISPLAY && g_onyx.eglSurface != EGL_NO_SURFACE && fn_eglSwapBuffers) {
        if (atomic_load(&g_onyx.surfaceDirty)) {
            if (ensure_egl_surface_locked() && g_onyx.eglCurrentContext != EGL_NO_CONTEXT) {
                fn_eglMakeCurrent(g_onyx.eglDisplay, g_onyx.eglSurface, g_onyx.eglSurface, g_onyx.eglCurrentContext);
            }
        }
        fn_eglSwapBuffers(g_onyx.eglDisplay, g_onyx.eglSurface);

        g_fpsFrameCount++;
        uint64_t now = now_ms();
        if (g_fpsLastMs == 0) {
            g_fpsLastMs = now;
        } else if (now - g_fpsLastMs >= 1000ULL) {
            atomic_store(&g_onyx.currentFps, g_fpsFrameCount);
            g_fpsFrameCount = 0;
            g_fpsLastMs = now;
        }
    }
    pthread_mutex_unlock(&g_onyx.windowLock);
}

EXTERNAL_API void pojavSwapInterval(int interval) {
    if (g_onyx.eglDisplay != EGL_NO_DISPLAY && fn_eglSwapInterval) {
        fn_eglSwapInterval(g_onyx.eglDisplay, interval);
    }
}

EXTERNAL_API void pojavTerminate(void) {
    pthread_mutex_lock(&g_onyx.windowLock);
    if (g_onyx.eglDisplay != EGL_NO_DISPLAY) {
        if (fn_eglMakeCurrent) {
            fn_eglMakeCurrent(g_onyx.eglDisplay, EGL_NO_SURFACE, EGL_NO_SURFACE, EGL_NO_CONTEXT);
        }
        if (g_onyx.eglCurrentContext != EGL_NO_CONTEXT && fn_eglDestroyContext) {
            fn_eglDestroyContext(g_onyx.eglDisplay, g_onyx.eglCurrentContext);
            g_onyx.eglCurrentContext = EGL_NO_CONTEXT;
        }
        if (g_onyx.eglSurface != EGL_NO_SURFACE && fn_eglDestroySurface) {
            fn_eglDestroySurface(g_onyx.eglDisplay, g_onyx.eglSurface);
            g_onyx.eglSurface = EGL_NO_SURFACE;
        }
        if (fn_eglTerminate) {
            fn_eglTerminate(g_onyx.eglDisplay);
        }
        g_onyx.eglDisplay = EGL_NO_DISPLAY;
    }
    pthread_mutex_unlock(&g_onyx.windowLock);
    onyx_write_log("[Onyx EGL] Terminated.");
}

EXTERNAL_API void* pojavGetProcAddress(const char* name) {
    if (!name) return NULL;
    if (g_onyx.rendererHandle) {
        void* sym = dlsym(g_onyx.rendererHandle, name);
        if (sym) return sym;
    }
    if (g_onyx.eglHandle) {
        void* sym = dlsym(g_onyx.eglHandle, name);
        if (sym) return sym;
    }
    if (fn_eglGetProcAddress) {
        void* sym = (void*)fn_eglGetProcAddress(name);
        if (sym) return sym;
    }
    void* sym = dlsym(RTLD_DEFAULT, name);
    if (sym) return sym;
    return (void*)eglGetProcAddress(name);
}
