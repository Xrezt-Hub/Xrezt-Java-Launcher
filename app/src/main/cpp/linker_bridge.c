#include "onyx_environ.h"

#include <dlfcn.h>
#include <stdlib.h>
#include <string.h>

typedef void (*android_update_LD_LIBRARY_PATH_t)(const char* ld_library_path);

bool onyx_update_ld_library_path(const char* ldPath) {
    if (!ldPath || ldPath[0] == '\0') return false;

    setenv("LD_LIBRARY_PATH", ldPath, 1);

    android_update_LD_LIBRARY_PATH_t updateFn =
        (android_update_LD_LIBRARY_PATH_t)dlsym(RTLD_DEFAULT, "android_update_LD_LIBRARY_PATH");

    if (!updateFn) {
        void* libdl = dlopen("libdl.so", RTLD_NOW);
        if (libdl) {
            updateFn = (android_update_LD_LIBRARY_PATH_t)dlsym(libdl, "android_update_LD_LIBRARY_PATH");
        }
    }

    if (!updateFn) {
        void* runtimeLib = dlopen("libandroid_runtime.so", RTLD_NOW);
        if (runtimeLib) {
            updateFn = (android_update_LD_LIBRARY_PATH_t)dlsym(runtimeLib, "android_update_LD_LIBRARY_PATH");
        }
    }

    if (updateFn) {
        updateFn(ldPath);
        onyx_write_logf("[Onyx Linker] android_update_LD_LIBRARY_PATH applied (%zu bytes).", strlen(ldPath));
        return true;
    }

    onyx_write_log("[Onyx Linker] android_update_LD_LIBRARY_PATH symbol unavailable; using env fallback.");
    return false;
}

bool onyx_dlopen_global(const char* path) {
    if (!path || path[0] == '\0') return false;

    dlerror(); /* clear previous error */
    void* handle = dlopen(path, RTLD_NOW | RTLD_GLOBAL);
    if (!handle) {
        const char* err = dlerror();
        onyx_write_logf("[Onyx Linker] dlopen failed for %s: %s", path, err ? err : "unknown error");
        return false;
    }

    if (strstr(path, "gl4es") != NULL ||
        strstr(path, "mobileglues") != NULL ||
        strstr(path, "MobileGlues") != NULL ||
        strstr(path, "OSMesa") != NULL) {
        g_onyx.rendererHandle = handle;
    }

    onyx_write_logf("[Onyx Linker] Loaded native library: %s", path);
    return true;
}
