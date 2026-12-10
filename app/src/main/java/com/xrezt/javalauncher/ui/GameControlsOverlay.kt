package com.xrezt.javalauncher.ui

import android.graphics.SurfaceTexture
import android.view.Surface
import android.view.TextureView
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.xrezt.javalauncher.data.LauncherSettings
import com.xrezt.javalauncher.engine.GlfwBridge
import com.xrezt.javalauncher.engine.GlfwKeys
import com.xrezt.javalauncher.engine.OnyxNativeBridge
import com.xrezt.javalauncher.runtime.MinecraftProcessLauncher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/**
 * Live Minecraft viewport (TextureView -> ANativeWindow -> libpojavexec EGL bridge)
 * with your custom screenshot-matched touch HUD floating on top.
 */
@Composable
fun GamePlayScreen(
    settings: LauncherSettings,
    onOpenSettings: () -> Unit,
    onExitToLauncher: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val jvmExitCode by OnyxNativeBridge.jvmExitCode.collectAsState()
    val logListState = rememberLazyListState()

    var liveLogLines by remember { mutableStateOf<List<String>>(listOf("[Onyx] Starting engine...")) }
    var hudVisible by remember { mutableStateOf(settings.showHudOnStart) }
    var mouseEnabled by remember { mutableStateOf(false) }
    var sneakToggled by remember { mutableStateOf(false) }
    var showQuickMenu by remember { mutableStateOf(false) }
    var showConsoleOverlay by remember { mutableStateOf(true) }
    var autoHidConsole by remember { mutableStateOf(false) }
    var showImeInput by remember { mutableStateOf(false) }
    var imeText by remember { mutableStateOf("") }
    var cursorOffset by remember { mutableStateOf(Offset(420f, 220f)) }
    var launchTriggered by remember { mutableStateOf(false) }
    var fps by remember { mutableIntStateOf(0) }

    LaunchedEffect(liveLogLines.size) {
        if (liveLogLines.isNotEmpty()) {
            logListState.scrollToItem(liveLogLines.lastIndex)
        }
    }

    // Poll live EGL swap FPS + tail persistent latest.log into on-screen console
    LaunchedEffect(Unit) {
        while (true) {
            delay(400L)
            val curFps = GlfwBridge.getFps()
            fps = curFps
            if (curFps > 0 && !autoHidConsole) {
                autoHidConsole = true
                showConsoleOverlay = false
            }
            if (showConsoleOverlay) {
                val tail = withContext(Dispatchers.IO) {
                    OnyxNativeBridge.readLatestLog(context)
                        .lineSequence()
                        .filter { it.isNotBlank() }
                        .toList()
                        .takeLast(80)
                }
                if (tail.isNotEmpty()) {
                    liveLogLines = tail
                }
            }
        }
    }

    val dpadSize = (54f * settings.controlScale).dp
    val topBtnHeight = (38f * settings.controlScale).dp
    val topBtnWidth = (54f * settings.controlScale).dp
    val jumpSize = (78f * settings.controlScale).dp
    val invSize = (54f * settings.controlScale).dp

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        // 1. Live Android Native Game Surface (TextureView -> ANativeWindow)
        AndroidView(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(mouseEnabled) {
                    detectDragGestures { change, dragAmount ->
                        change.consume()
                        if (mouseEnabled) {
                            cursorOffset = Offset(
                                x = (cursorOffset.x + dragAmount.x).coerceAtLeast(0f),
                                y = (cursorOffset.y + dragAmount.y).coerceAtLeast(0f)
                            )
                            GlfwBridge.sendCursorPos(cursorOffset.x, cursorOffset.y)
                        } else {
                            GlfwBridge.sendCursorDelta(dragAmount.x, dragAmount.y)
                        }
                    }
                },
            factory = { ctx ->
                TextureView(ctx).apply {
                    isOpaque = true
                    surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                        override fun onSurfaceTextureAvailable(
                            surfaceTexture: SurfaceTexture,
                            width: Int,
                            height: Int
                        ) {
                            val surface = Surface(surfaceTexture)
                            OnyxNativeBridge.attachSurface(surface, width, height)
                            if (!launchTriggered) {
                                launchTriggered = true
                                scope.launch {
                                    try {
                                        MinecraftProcessLauncher.launchGame(
                                            context = ctx,
                                            settings = settings,
                                            surfaceWidth = width,
                                            surfaceHeight = height
                                        )
                                    } catch (t: Throwable) {
                                        OnyxNativeBridge.appendLog(
                                            "[Onyx Fatal] ${t.javaClass.simpleName}: ${t.message}"
                                        )
                                        OnyxNativeBridge.onJvmExit(-98)
                                    }
                                }
                            }
                        }

                        override fun onSurfaceTextureSizeChanged(
                            surfaceTexture: SurfaceTexture,
                            width: Int,
                            height: Int
                        ) {
                            val surface = Surface(surfaceTexture)
                            OnyxNativeBridge.attachSurface(surface, width, height)
                        }

                        override fun onSurfaceTextureDestroyed(surfaceTexture: SurfaceTexture): Boolean {
                            OnyxNativeBridge.attachSurface(null, 0, 0)
                            return true
                        }

                        override fun onSurfaceTextureUpdated(surfaceTexture: SurfaceTexture) = Unit
                    }
                }
            }
        )

        // 2. Live Boot / Runtime Console Banner (auto-hides once frames render)
        if (showConsoleOverlay) {
            Column(
                modifier = Modifier
                    .align(Alignment.Center)
                    .widthIn(max = 540.dp)
                    .heightIn(max = 210.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color(0xD9080D17))
                    .border(1.dp, OnyxColors.BorderBright, RoundedCornerShape(14.dp))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OnyxLogo(size = 20.dp)
                        Text(
                            text = "ONYX ENGINE • ${settings.selectedVersion} (${settings.username})",
                            color = OnyxColors.EmeraldBright,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                    }
                    TextButton(
                        onClick = { showConsoleOverlay = false },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                    ) {
                        Text("Hide Log", color = OnyxColors.TextSecondary, fontSize = 10.sp)
                    }
                }

                LazyColumn(
                    state = logListState,
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    items(liveLogLines) { line ->
                        Text(
                            text = line,
                            color = if (line.contains("Error", ignoreCase = true) ||
                                line.contains("Exception", ignoreCase = true) ||
                                line.contains("Fatal", ignoreCase = true) ||
                                line.contains("failed", ignoreCase = true)
                            )
                                OnyxColors.Crimson
                            else
                                OnyxColors.TextSecondary,
                            fontSize = 10.sp,
                            fontFamily = FontFamily.Monospace
                        )
                    }
                }

                if (jvmExitCode != null) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Exited (code $jvmExitCode). Full log saved in Logs tab.",
                            color = OnyxColors.Amber,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Button(
                            onClick = onExitToLauncher,
                            colors = ButtonDefaults.buttonColors(containerColor = OnyxColors.Emerald),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                        ) {
                            Text("Back to Launcher", color = Color(0xFF04140E), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }

        // 3. Top-Left Onyx Menu Button + Live FPS pill
        Row(
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(start = 12.dp, top = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (showQuickMenu) OnyxColors.Emerald.copy(alpha = 0.3f) else Color(0xBB0D131F))
                    .border(
                        width = 1.2.dp,
                        color = if (showQuickMenu) OnyxColors.EmeraldBright else Color.White.copy(alpha = 0.7f),
                        shape = RoundedCornerShape(12.dp)
                    )
                    .pointerInput(Unit) {
                        awaitEachGesture {
                            awaitFirstDown(requireUnconsumed = false)
                            waitForUpOrCancellation()
                            showQuickMenu = !showQuickMenu
                        }
                    },
                contentAlignment = Alignment.Center
            ) {
                OnyxLogo(size = 28.dp)
            }

            if (fps > 0 && hudVisible) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color(0x99080D17))
                        .border(1.dp, OnyxColors.Emerald.copy(alpha = 0.45f), RoundedCornerShape(8.dp))
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = "$fps FPS",
                        color = OnyxColors.EmeraldBright,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }

        // 4. Top Row Buttons: ESC, F3, F5, T, TAB, Q, MOUSE, HUD, IME
        Row(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(start = 66.dp, end = 12.dp, top = 8.dp)
                .alpha(settings.controlOpacity),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (hudVisible) {
                HoldOverlayButton("ESC", topBtnWidth, topBtnHeight) { down ->
                    GlfwBridge.sendKey("ESC", GlfwKeys.ESCAPE, down)
                }
                HoldOverlayButton("F3", topBtnWidth, topBtnHeight) { down ->
                    GlfwBridge.sendKey("F3", GlfwKeys.F3, down)
                }
                HoldOverlayButton("F5", topBtnWidth, topBtnHeight) { down ->
                    GlfwBridge.sendKey("F5", GlfwKeys.F5, down)
                }
                HoldOverlayButton("T", topBtnWidth, topBtnHeight) { down ->
                    GlfwBridge.sendKey("T", GlfwKeys.T, down)
                }
                HoldOverlayButton("TAB", topBtnWidth, topBtnHeight) { down ->
                    GlfwBridge.sendKey("TAB", GlfwKeys.TAB, down)
                }
                HoldOverlayButton("Q", topBtnWidth, topBtnHeight) { down ->
                    GlfwBridge.sendKey("Q", GlfwKeys.Q, down)
                }
                TapOverlayButton(
                    label = "MOUSE",
                    width = (62f * settings.controlScale).dp,
                    height = topBtnHeight,
                    isActive = mouseEnabled
                ) {
                    mouseEnabled = !mouseEnabled
                }
            }

            TapOverlayButton(
                label = "HUD",
                width = topBtnWidth,
                height = topBtnHeight,
                isActive = !hudVisible
            ) {
                hudVisible = !hudVisible
            }

            if (hudVisible) {
                TapOverlayButton(
                    label = "IME",
                    width = topBtnWidth,
                    height = topBtnHeight,
                    isActive = showImeInput
                ) {
                    showImeInput = !showImeInput
                }
            }
        }

        // 5. Bottom-Left WASD + Center SNEAK + PRI / SEC Cluster
        if (hudVisible) {
            Column(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(start = 16.dp, bottom = 14.dp)
                    .alpha(settings.controlOpacity),
                verticalArrangement = Arrangement.spacedBy(5.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    HoldOverlayButton("PRI", dpadSize, dpadSize) { down ->
                        GlfwBridge.sendMouseButton("PRI", GlfwKeys.MOUSE_LEFT, down)
                    }
                    HoldOverlayButton("W", dpadSize, dpadSize) { down ->
                        GlfwBridge.sendKey("W", GlfwKeys.W, down)
                    }
                    HoldOverlayButton("SEC", dpadSize, dpadSize) { down ->
                        GlfwBridge.sendMouseButton("SEC", GlfwKeys.MOUSE_RIGHT, down)
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    HoldOverlayButton("A", dpadSize, dpadSize) { down ->
                        GlfwBridge.sendKey("A", GlfwKeys.A, down)
                    }
                    if (settings.sneakToggleMode) {
                        TapOverlayButton(
                            label = "SNEAK",
                            width = dpadSize,
                            height = dpadSize,
                            isActive = sneakToggled,
                            fontSizeSp = 11f
                        ) {
                            sneakToggled = !sneakToggled
                            GlfwBridge.sendKey("SNEAK", GlfwKeys.LEFT_SHIFT, sneakToggled)
                        }
                    } else {
                        HoldOverlayButton("SNEAK", dpadSize, dpadSize, fontSizeSp = 11f) { down ->
                            GlfwBridge.sendKey("SNEAK", GlfwKeys.LEFT_SHIFT, down)
                        }
                    }
                    HoldOverlayButton("D", dpadSize, dpadSize) { down ->
                        GlfwBridge.sendKey("D", GlfwKeys.D, down)
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    Spacer(modifier = Modifier.size(dpadSize))
                    HoldOverlayButton("S", dpadSize, dpadSize) { down ->
                        GlfwBridge.sendKey("S", GlfwKeys.S, down)
                    }
                    Spacer(modifier = Modifier.size(dpadSize))
                }
            }

            // 6. Bottom-Right: Circular JUMP + Rounded-Square INV
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 22.dp, bottom = 18.dp)
                    .alpha(settings.controlOpacity)
            ) {
                Row(
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.spacedBy(18.dp)
                ) {
                    HoldOverlayButton(
                        label = "INV",
                        width = invSize,
                        height = invSize,
                        shape = RoundedCornerShape(14.dp),
                        fontSizeSp = 13f
                    ) { down ->
                        GlfwBridge.sendKey("INV", GlfwKeys.E, down)
                    }

                    Box(modifier = Modifier.padding(bottom = 34.dp)) {
                        HoldOverlayButton(
                            label = "JUMP",
                            width = jumpSize,
                            height = jumpSize,
                            shape = CircleShape,
                            fontSizeSp = 14f
                        ) { down ->
                            GlfwBridge.sendKey("JUMP", GlfwKeys.SPACE, down)
                        }
                    }
                }
            }
        }

        // Virtual Mouse Pointer
        if (mouseEnabled) {
            Box(
                modifier = Modifier
                    .offset { IntOffset(cursorOffset.x.roundToInt(), cursorOffset.y.roundToInt()) }
                    .size(18.dp)
                    .background(OnyxColors.EmeraldBright, CircleShape)
                    .border(2.dp, Color.White, CircleShape)
            )
        }

        // IME Quick Chat Bar
        if (showImeInput) {
            Row(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 56.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color(0xF00F172A))
                    .border(1.dp, OnyxColors.EmeraldBright.copy(alpha = 0.6f), RoundedCornerShape(14.dp))
                    .padding(8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OnyxTextField(
                    value = imeText,
                    onValueChange = { imeText = it },
                    label = "Chat / Command",
                    placeholder = "Type message...",
                    modifier = Modifier.width(270.dp)
                )
                Button(
                    onClick = {
                        if (imeText.isNotBlank()) {
                            GlfwBridge.sendText(imeText)
                            imeText = ""
                        }
                        showImeInput = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = OnyxColors.Emerald),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text("Send", color = Color(0xFF04140E), fontWeight = FontWeight.Bold)
                }
            }
        }

        // Quick Menu Drawer
        if (showQuickMenu) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(start = 12.dp, top = 60.dp)
                    .width(270.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color(0xF20D1422))
                    .border(1.dp, OnyxColors.Emerald.copy(alpha = 0.55f), RoundedCornerShape(16.dp))
                    .padding(14.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OnyxLogo(size = 24.dp)
                        Text(
                            "ONYX QUICK MENU",
                            color = OnyxColors.TextPrimary,
                            fontWeight = FontWeight.Black,
                            fontSize = 13.sp,
                            letterSpacing = 1.sp
                        )
                    }
                    OutlinedButton(
                        onClick = {
                            showConsoleOverlay = !showConsoleOverlay
                            showQuickMenu = false
                        },
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            if (showConsoleOverlay) "Hide Runtime Console" else "Show Runtime Console",
                            color = OnyxColors.CyanBright,
                            fontSize = 12.sp
                        )
                    }
                    Button(
                        onClick = {
                            showQuickMenu = false
                            onOpenSettings()
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = OnyxColors.Emerald),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Custom Settings", color = Color(0xFF04140E), fontWeight = FontWeight.Bold)
                    }
                    OutlinedButton(
                        onClick = {
                            showQuickMenu = false
                            onExitToLauncher()
                        },
                        shape = RoundedCornerShape(10.dp),
                        border = androidx.compose.foundation.BorderStroke(1.dp, OnyxColors.Crimson.copy(alpha = 0.7f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Exit to Launcher", color = OnyxColors.Crimson, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}

@Composable
private fun HoldOverlayButton(
    label: String,
    width: Dp,
    height: Dp,
    shape: Shape = RoundedCornerShape(12.dp),
    fontSizeSp: Float = 13f,
    onPressChange: (Boolean) -> Unit
) {
    var pressed by remember { mutableStateOf(false) }

    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .width(width)
            .height(height)
            .background(
                color = if (pressed) OnyxColors.Emerald.copy(alpha = 0.85f) else Color(0x99121721),
                shape = shape
            )
            .border(
                width = 1.3.dp,
                color = if (pressed) Color.White else Color.White.copy(alpha = 0.72f),
                shape = shape
            )
            .pointerInput(label) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    pressed = true
                    onPressChange(true)
                    waitForUpOrCancellation()
                    pressed = false
                    onPressChange(false)
                }
            }
    ) {
        Text(
            text = label,
            color = if (pressed) Color(0xFF04140E) else Color.White,
            fontSize = fontSizeSp.sp,
            fontWeight = FontWeight.Bold
        )
    }
}

@Composable
private fun TapOverlayButton(
    label: String,
    width: Dp,
    height: Dp,
    shape: Shape = RoundedCornerShape(12.dp),
    isActive: Boolean = false,
    fontSizeSp: Float = 12f,
    opacity: Float = 1f,
    onClick: () -> Unit
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .alpha(opacity)
            .width(width)
            .height(height)
            .background(
                color = if (isActive) OnyxColors.Cyan.copy(alpha = 0.85f) else Color(0x99121721),
                shape = shape
            )
            .border(
                width = 1.3.dp,
                color = if (isActive) Color.White else Color.White.copy(alpha = 0.72f),
                shape = shape
            )
            .pointerInput(label) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    waitForUpOrCancellation()
                    onClick()
                }
            }
    ) {
        Text(
            text = label,
            color = if (isActive) Color(0xFF03151B) else Color.White,
            fontSize = fontSizeSp.sp,
            fontWeight = FontWeight.Bold
        )
    }
}
