# Onyx Launcher

Android Minecraft launcher built from scratch with Kotlin, Jetpack Compose, and a native NDK runtime bridge (`libonyx_runtime.so`). Features a custom isometric Onyx logo, live version catalog (oldest `rd-132211` to newest release/snapshot), automatic ARM64 OpenJDK + LWJGL3 + GL4ES/MobileGlues/Zink setup, multiplayer username + server manager, custom settings, and an on-screen WASD + center Sneak HUD overlay.

## Features
- **Real Game Runtime (`OnyxNativeBridge` + `RuntimeManager` + `MinecraftProcessLauncher`):**
  - Automatically downloads and unpacks the matching Android ARM64 OpenJDK runtime (`8`, `17`, `21`, or `25`), Android-patched LWJGL3 libraries, OpenGL renderers (**GL4ES**, **MobileGlues**, **Zink/OSMesa**), OpenAL Soft, and Caciocavallo AWT bridge.
  - Attaches a fullscreen Android `TextureView` (`ANativeWindow`) and boots the real Minecraft client via `JLI_Launch`.
- **Complete Live Version Browser:** Fetches every official release, snapshot, old beta, and old alpha (`rd-132211` → latest) with search, category filters, and **Oldest ↔ Newest** sorting.
- **Multiplayer & Server Manager:** Custom username with automatic offline UUIDv3 generation, saved servers list, and 1-tap quick join.
- **Custom Settings & Screenshot-Matched Touch HUD:**
  - Top-left Onyx quick menu button + live console toggle
  - Top utility bar: `ESC`, `F3`, `F5`, `T`, `TAB`, `Q`, `MOUSE`, `HUD`, `IME`
  - Left 3×3 cluster: `PRI` / `W` / `SEC`, `A` / `SNEAK` / `D`, `S`
  - Right cluster: Circular `JUMP` + rounded-square `INV`

## License & Copyright
**Copyright © 2026 Xrezt-Hub. All Rights Reserved.**

This project is proprietary software. No permission is granted to copy, modify, distribute, or create derivative works from this repository without express written permission from the author. See the [LICENSE](LICENSE) file for full terms.
