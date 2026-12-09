# Xrezt Java Launcher

Android **Minecraft: Java Edition** launcher built in Kotlin & Jetpack Compose with multiplayer username/UUID support, a Mojang file downloader, custom settings menu, and a mobile touch HUD matching the classic WASD + center Sneak layout.

## Features
- **Multiplayer Username & Offline UUID:** Generates standard Java Edition `OfflinePlayer:<username>` UUIDv3 plus optional `--quickPlayMultiplayer` server IP support.
- **Mobile File Downloader:** Downloads version metadata (`.json`), client `.jar`, asset index, and required Java libraries directly from Mojang's `piston-meta` manifest into internal storage.
- **Custom Settings Menu:** Configure RAM (`-Xmx`), OpenGL renderer (`GL4ES`, `HolyGL4ES`, `Zink`), button scale, HUD opacity, Sneak mode (**Toggle** or **Hold**), and custom JVM args.
- **On-Screen Touch Overlay:**
  - **Top-left:** `✦` Quick Menu button
  - **Top bar:** `ESC`, `F3`, `F5`, `T`, `TAB`, `Q`, `MOUSE`, `HUD`, `IME`
  - **Left cluster:** `PRI`, `W`, `SEC` / `A`, `SNEAK`, `D` / `S`
  - **Right cluster:** Circular `JUMP` + rounded-square `INV`

## Build APK with GitHub Actions
Add `.github/workflows/build-apk.yml` in GitHub to automatically build an installable APK on every push:

```yaml
name: Build Android APK

on:
  push:
    branches: [ main ]
  workflow_dispatch:

jobs:
  build:
    runs-on: ubuntu-latest
    steps:
      - uses: actions/checkout@v4
      - uses: actions/setup-java@v4
        with:
          distribution: temurin
          java-version: 17
      - uses: gradle/actions/setup-gradle@v4
        with:
          gradle-version: '8.7'
      - name: Build Debug APK
        run: gradle assembleDebug --stacktrace
      - uses: actions/upload-artifact@v4
        with:
          name: Xrezt-Java-Launcher-debug-apk
          path: app/build/outputs/apk/debug/app-debug.apk
```
