package com.xrezt.javalauncher.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xrezt.javalauncher.data.LauncherSettings
import com.xrezt.javalauncher.downloader.MinecraftFileDownloader
import com.xrezt.javalauncher.engine.GlfwBridge
import com.xrezt.javalauncher.engine.GlfwKeys
import kotlin.math.roundToInt

/**
 * In-game screen matching the requested layout:
 * - Top-left: Star launcher menu button (✦)
 * - Top bar: ESC, F3, F5, T, TAB, Q, MOUSE, HUD, IME
 * - Bottom-left 3x3 cluster:
 *      [PRI] [  W  ] [SEC]
 *      [ A ] [SNEAK] [ D ]
 *            [  S  ]
 * - Bottom-right: Circular JUMP button + rounded-square INV button
 */
@Composable
fun GamePlayScreen(
    settings: LauncherSettings,
    onOpenSettings: () -> Unit,
    onExitToLauncher: () -> Unit
) {
    val context = LocalContext.current
    val activeInputs by GlfwBridge.activeInputs.collectAsState()
    val lastEvent by GlfwBridge.lastEvent.collectAsState()

    var hudVisible by remember { mutableStateOf(settings.showHudOnStart) }
    var mouseEnabled by remember { mutableStateOf(false) }
    var sneakToggled by remember { mutableStateOf(false) }
    var showQuickMenu by remember { mutableStateOf(false) }
    var showImeInput by remember { mutableStateOf(false) }
    var imeText by remember { mutableStateOf("") }
    var cursorOffset by remember { mutableStateOf(Offset(420f, 220f)) }

    val launchArgs = remember(settings) {
        MinecraftFileDownloader.buildLaunchArgs(context, settings)
    }

    val dpadSize = (54f * settings.controlScale).dp
    val topBtnHeight = (38f * settings.controlScale).dp
    val topBtnWidth = (54f * settings.controlScale).dp
    val jumpSize = (78f * settings.controlScale).dp
    val invSize = (54f * settings.controlScale).dp

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(Color(0xFF1A2639), Color(0xFF101824), Color(0xFF0A0E14))
                )
            )
            .pointerInput(mouseEnabled) {
                if (mouseEnabled) {
                    detectDragGestures { change, dragAmount ->
                        change.consume()
                        cursorOffset = Offset(
                            x = (cursorOffset.x + dragAmount.x).coerceAtLeast(0f),
                            y = (cursorOffset.y + dragAmount.y).coerceAtLeast(0f)
                        )
                        GlfwBridge.sendCursorPos(cursorOffset.x, cursorOffset.y)
                    }
                }
            }
    ) {
        // Center Viewport Status / Multiplayer Session Info
        Column(
            modifier = Modifier
                .align(Alignment.Center)
                .padding(horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = "Play Multiplayer • ${settings.selectedVersion}",
                color = Color.White,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = if (settings.serverAddress.isBlank())
                    "Scanning for games on your local network  •  User: ${settings.username}"
                else
                    "Target Server: ${settings.serverAddress}  •  User: ${settings.username}",
                color = Color(0xFFCBD5E1),
                fontSize = 13.sp
            )
            Text(
                text = "Active Inputs: ${if (activeInputs.isEmpty()) "None" else activeInputs.joinToString(", ")}",
                color = Color(0xFF3FB950),
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = lastEvent,
                color = Color(0xFF94A3B8),
                fontSize = 11.sp
            )
        }

        // Top-Left Star Menu Button (always visible)
        Box(
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(start = 12.dp, top = 8.dp)
        ) {
            TapOverlayButton(
                label = "✦",
                width = 44.dp,
                height = 44.dp,
                shape = RoundedCornerShape(12.dp),
                isActive = showQuickMenu,
                fontSizeSp = 22f,
                opacity = 0.9f
            ) {
                showQuickMenu = !showQuickMenu
            }
        }

        // Top Row Buttons: ESC, F3, F5, T, TAB, Q, MOUSE, HUD, IME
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

        // Bottom-Left WASD + Center SNEAK + PRI / SEC Cluster
        if (hudVisible) {
            Column(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(start = 16.dp, bottom = 14.dp)
                    .alpha(settings.controlOpacity),
                verticalArrangement = Arrangement.spacedBy(5.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                // Row 1: PRI | W | SEC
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

                // Row 2: A | SNEAK | D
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

                // Row 3: [spacer] | S | [spacer]
                Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    Spacer(modifier = Modifier.size(dpadSize))
                    HoldOverlayButton("S", dpadSize, dpadSize) { down ->
                        GlfwBridge.sendKey("S", GlfwKeys.S, down)
                    }
                    Spacer(modifier = Modifier.size(dpadSize))
                }
            }

            // Bottom-Right: Circular JUMP + Rounded-Square INV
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

        // Virtual Mouse Cursor Overlay
        if (mouseEnabled) {
            Box(
                modifier = Modifier
                    .offset { IntOffset(cursorOffset.x.roundToInt(), cursorOffset.y.roundToInt()) }
                    .size(18.dp)
                    .background(Color.White, CircleShape)
                    .border(2.dp, Color.Black, CircleShape)
            )
        }

        // IME Quick Chat / Server Input Bar
        if (showImeInput) {
            Row(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 56.dp)
                    .background(Color(0xEE161B22), RoundedCornerShape(12.dp))
                    .border(1.dp, Color.White.copy(alpha = 0.4f), RoundedCornerShape(12.dp))
                    .padding(8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = imeText,
                    onValueChange = { imeText = it },
                    placeholder = { Text("Type chat or server IP...") },
                    singleLine = true,
                    modifier = Modifier.width(280.dp)
                )
                Button(onClick = {
                    if (imeText.isNotBlank()) {
                        GlfwBridge.sendText(imeText)
                        imeText = ""
                    }
                    showImeInput = false
                }) {
                    Text("Send")
                }
            }
        }

        // Quick Menu Dialog opened by the Top-Left Star (✦) Button
        if (showQuickMenu) {
            Card(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(start = 12.dp, top = 60.dp)
                    .width(280.dp),
                colors = CardDefaults.cardColors(containerColor = Color(0xF0161B22)),
                shape = RoundedCornerShape(14.dp)
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        "Xrezt Quick Menu",
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp
                    )
                    Text(
                        "Launch Args: ${launchArgs.take(6).joinToString(" ")} ...",
                        color = Color(0xFF8B949E),
                        fontSize = 11.sp
                    )
                    Button(
                        onClick = {
                            showQuickMenu = false
                            onOpenSettings()
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Custom Settings")
                    }
                    OutlinedButton(
                        onClick = {
                            showQuickMenu = false
                            onExitToLauncher()
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Return to Launcher Menu", color = Color(0xFFF85149))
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
                color = if (pressed) Color(0xCC2EA043) else Color(0x8816181D),
                shape = shape
            )
            .border(
                width = 1.2.dp,
                color = if (pressed) Color.White else Color.White.copy(alpha = 0.7f),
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
            color = Color.White,
            fontSize = fontSizeSp.sp,
            fontWeight = FontWeight.SemiBold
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
                color = if (isActive) Color(0xCC1F6FEB) else Color(0x8816181D),
                shape = shape
            )
            .border(
                width = 1.2.dp,
                color = if (isActive) Color(0xFF79C0FF) else Color.White.copy(alpha = 0.7f),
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
            color = Color.White,
            fontSize = fontSizeSp.sp,
            fontWeight = FontWeight.SemiBold
        )
    }
}
