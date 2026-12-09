#include "onyx_environ.h"

#include <dlfcn.h>
#include <stdlib.h>
#include <string.h>
#include <time.h>

static uint64_t g_fpsLastMs = 0;
static int g_fpsFrameCount = 0;

static uint64_t now_ms(void) {
    struct timespec ts;
    clock_gettime(CLOCK_MONOTONIC, &ts);
    return (uint64_t)ts.tv_sec * 1000ULL + (uint64_t)(ts.tv_nsec / 1000000L);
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
        eglMakeCurrent(g_onyx.eglDisplay, EGL_NO_SURFACE, EGL_NO_SURFACE, EGL_NO_CONTEXT);
        eglDestroySurface(g_onyx.eglDisplay, g_onyx.eglSurface);
        g_onyx.eglSurface = EGL_NO_SURFACE;
    }

    EGLint format = 0;
    if (eglGetConfigAttrib(g_onyx.eglDisplay, g_onyx.eglConfig, EGL_NATIVE_VISUAL_ID, &format)) {
        int w = atomic_load(&g_onyx.windowWidth);
        int h = atomic_load(&g_onyx.windowHeight);
        ANativeWindow_setBuffersGeometry(g_onyx.nativeWindow, w, h, format);
    }

    g_onyx.eglSurface = eglCreateWindowSurface(
        g_onyx.eglDisplay, g_onyx.eglConfig, g_onyx.nativeWindow, NULL
    );
    if (g_onyx.eglSurface == EGL_NO_SURFACE) {
        onyx_write_logf("[Onyx EGL] eglCreateWindowSurface failed: 0x%x", eglGetError());
        return false;
    }
    atomic_store(&g_onyx.surfaceDirty, false);
    return true;
}

EXTERNAL_API int pojavInit(void) {
    pthread_mutex_lock(&g_onyx.windowLock);

    if (g_onyx.eglDisplay == EGL_NO_DISPLAY) {
        g_onyx.eglDisplay = eglGetDisplay(EGL_DEFAULT_DISPLAY);
        if (g_onyx.eglDisplay == EGL_NO_DISPLAY) {
            onyx_write_log("[Onyx EGL] eglGetDisplay(EGL_DEFAULT_DISPLAY) failed.");
            pthread_mutex_unlock(&g_onyx.windowLock);
            return 0;
        }

        EGLint major = 0, minor = 0;
        if (!eglInitialize(g_onyx.eglDisplay, &major, &minor)) {
            onyx_write_logf("[Onyx EGL] eglInitialize failed: 0x%x", eglGetError());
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
        if (!eglChooseConfig(g_onyx.eglDisplay, configAttribsES3, &g_onyx.eglConfig, 1, &numConfigs) || numConfigs == 0) {
            if (!eglChooseConfig(g_onyx.eglDisplay, configAttribsES2, &g_onyx.eglConfig, 1, &numConfigs) || numConfigs == 0) {
                onyx_write_logf("[Onyx EGL] eglChooseConfig failed: 0x%x", eglGetError());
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
        ctx = eglCreateContext(g_onyx.eglDisplay, g_onyx.eglConfig, share, ctxAttribs);
        if (ctx != EGL_NO_CONTEXT) {
            onyx_write_logf("[Onyx EGL] Created GLES %d.%d context %p", versions[i][0], versions[i][1], ctx);
            break;
        }
    }

    if (ctx == EGL_NO_CONTEXT) {
        onyx_write_logf("[Onyx EGL] eglCreateContext failed: 0x%x", eglGetError());
        return NULL;
    }
    return (void*)ctx;
}

EXTERNAL_API void pojavMakeCurrent(void* ctx) {
    pthread_mutex_lock(&g_onyx.windowLock);
    if (g_onyx.eglDisplay == EGL_NO_DISPLAY) {
        pthread_mutex_unlock(&g_onyx.windowLock);
        return;
    }

    if (ctx == NULL) {
        eglMakeCurrent(g_onyx.eglDisplay, EGL_NO_SURFACE, EGL_NO_SURFACE, EGL_NO_CONTEXT);
        g_onyx.eglCurrentContext = EGL_NO_CONTEXT;
        pthread_mutex_unlock(&g_onyx.windowLock);
        return;
    }

    ensure_egl_surface_locked();
    if (!eglMakeCurrent(g_onyx.eglDisplay, g_onyx.eglSurface, g_onyx.eglSurface, (EGLContext)ctx)) {
        onyx_write_logf("[Onyx EGL] eglMakeCurrent(%p) failed: 0x%x", ctx, eglGetError());
    } else {
        g_onyx.eglCurrentContext = (EGLContext)ctx;
    }
    pthread_mutex_unlock(&g_onyx.windowLock);
}

EXTERNAL_API void* pojavGetCurrentContext(void) {
    EGLContext cur = eglGetCurrentContext();
    if (cur != EGL_NO_CONTEXT) return (void*)cur;
    return (void*)g_onyx.eglCurrentContext;
}

EXTERNAL_API void pojavSwapBuffers(void) {
    pthread_mutex_lock(&g_onyx.windowLock);
    if (g_onyx.eglDisplay != EGL_NO_DISPLAY && g_onyx.eglSurface != EGL_NO_SURFACE) {
        if (atomic_load(&g_onyx.surfaceDirty)) {
            if (ensure_egl_surface_locked() && g_onyx.eglCurrentContext != EGL_NO_CONTEXT) {
                eglMakeCurrent(g_onyx.eglDisplay, g_onyx.eglSurface, g_onyx.eglSurface, g_onyx.eglCurrentContext);
            }
        }
        eglSwapBuffers(g_onyx.eglDisplay, g_onyx.eglSurface);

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
    if (g_onyx.eglDisplay != EGL_NO_DISPLAY) {
        eglSwapInterval(g_onyx.eglDisplay, interval);
    }
}

EXTERNAL_API void pojavTerminate(void) {
    pthread_mutex_lock(&g_onyx.windowLock);
    if (g_onyx.eglDisplay != EGL_NO_DISPLAY) {
        eglMakeCurrent(g_onyx.eglDisplay, EGL_NO_SURFACE, EGL_NO_SURFACE, EGL_NO_CONTEXT);
        if (g_onyx.eglCurrentContext != EGL_NO_CONTEXT) {
            eglDestroyContext(g_onyx.eglDisplay, g_onyx.eglCurrentContext);
            g_onyx.eglCurrentContext = EGL_NO_CONTEXT;
        }
        if (g_onyx.eglSurface != EGL_NO_SURFACE) {
            eglDestroySurface(g_onyx.eglDisplay, g_onyx.eglSurface);
            g_onyx.eglSurface = EGL_NO_SURFACE;
        }
        eglTerminate(g_onyx.eglDisplay);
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
    void* sym = dlsym(RTLD_DEFAULT, name);
    if (sym) return sym;
    return (void*)eglGetProcAddress(name);
}
