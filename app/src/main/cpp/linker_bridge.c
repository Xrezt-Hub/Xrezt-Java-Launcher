#include "onyx_environ.h"

#include <dlfcn.h>
#include <stdlib.h>
#include <string.h>

typedef void (*android_update_LD_LIBRARY_PATH_t)(const char* ld_library_path);

bool onyx_update_ld_library_path(const char* ldPath) {
    if (!ldPath || ldPath[0] == '\0') return false;

    setenv("LD_LIBRARY_PATH", ldPath, 1);

    void* libdl = dlopen("libdl.so", RTLD_LAZY);
    android_update_LD_LIBRARY_PATH_t updateFn = NULL;

    if (libdl) {
        updateFn = (android_update_LD_LIBRARY_PATH_t)dlsym(libdl, "android_update_LD_LIBRARY_PATH");
        if (!updateFn) {
            /* Android 8+ Bionic linker exports the symbol with __loader_ prefix */
            updateFn = (android_update_LD_LIBRARY_PATH_t)dlsym(libdl, "__loader_android_update_LD_LIBRARY_PATH");
        }
    }

    if (!updateFn) {
        updateFn = (android_update_LD_LIBRARY_PATH_t)dlsym(RTLD_DEFAULT, "android_update_LD_LIBRARY_PATH");
    }
    if (!updateFn) {
        updateFn = (android_update_LD_LIBRARY_PATH_t)dlsym(RTLD_DEFAULT, "__loader_android_update_LD_LIBRARY_PATH");
    }

    if (updateFn) {
        updateFn(ldPath);
        onyx_write_logf("[Onyx Linker] Bionic LD_LIBRARY_PATH updated (%zu bytes).", strlen(ldPath));
        return true;
    }

    onyx_write_log("[Onyx Linker] Bionic LD_LIBRARY_PATH updater unavailable; using env fallback.");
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
