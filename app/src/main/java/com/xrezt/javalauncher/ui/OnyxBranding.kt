package com.xrezt.javalauncher.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

object OnyxColors {
    val BgDark = Color(0xFF07090F)
    val BgMid = Color(0xFF0C1220)
    val Sidebar = Color(0xE60B0F1A)
    val Surface = Color(0xCC111827)
    val SurfaceElevated = Color(0xE6182234)
    val Border = Color(0xFF253247)
    val BorderBright = Color(0xFF334763)

    val Emerald = Color(0xFF10B981)
    val EmeraldBright = Color(0xFF34D399)
    val Cyan = Color(0xFF06B6D4)
    val CyanBright = Color(0xFF22D3EE)
    val Amber = Color(0xFFF59E0B)
    val Crimson = Color(0xFFEF4444)

    val TextPrimary = Color(0xFFF8FAFC)
    val TextSecondary = Color(0xFF94A3B8)
    val TextMuted = Color(0xFF64748B)
}

/**
 * Custom geometric isometric Onyx Cube + Emerald Core brand logo.
 */
@Composable
fun OnyxLogo(
    size: Dp = 44.dp,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val cx = w / 2f
        val cy = h / 2f

        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(OnyxColors.Emerald.copy(alpha = 0.35f), Color.Transparent),
                center = Offset(cx, cy),
                radius = w * 0.54f
            ),
            radius = w * 0.54f,
            center = Offset(cx, cy)
        )

        val top = Offset(cx, h * 0.08f)
        val topRight = Offset(w * 0.87f, h * 0.29f)
        val botRight = Offset(w * 0.87f, h * 0.71f)
        val bottom = Offset(cx, h * 0.92f)
        val botLeft = Offset(w * 0.13f, h * 0.71f)
        val topLeft = Offset(w * 0.13f, h * 0.29f)
        val center = Offset(cx, cy)

        val topFace = Path().apply {
            moveTo(top.x, top.y)
            lineTo(topRight.x, topRight.y)
            lineTo(center.x, center.y)
            lineTo(topLeft.x, topLeft.y)
            close()
        }
        drawPath(
            path = topFace,
            brush = Brush.linearGradient(
                colors = listOf(Color(0xFF6EE7B7), OnyxColors.Emerald),
                start = top,
                end = center
            )
        )

        val leftFace = Path().apply {
            moveTo(topLeft.x, topLeft.y)
            lineTo(center.x, center.y)
            lineTo(bottom.x, bottom.y)
            lineTo(botLeft.x, botLeft.y)
            close()
        }
        drawPath(path = leftFace, color = Color(0xFF0F172A))

        val leftBevel = Path().apply {
            moveTo(topLeft.x, topLeft.y)
            lineTo(center.x, center.y)
            lineTo(center.x, center.y + h * 0.09f)
            lineTo(topLeft.x, topLeft.y + h * 0.09f)
            close()
        }
        drawPath(path = leftBevel, color = Color(0xFF059669))

        val rightFace = Path().apply {
            moveTo(topRight.x, topRight.y)
            lineTo(center.x, center.y)
            lineTo(bottom.x, bottom.y)
            lineTo(botRight.x, botRight.y)
            close()
        }
        drawPath(path = rightFace, color = Color(0xFF1E293B))

        val rightBevel = Path().apply {
            moveTo(topRight.x, topRight.y)
            lineTo(center.x, center.y)
            lineTo(center.x, center.y + h * 0.09f)
            lineTo(topRight.x, topRight.y + h * 0.09f)
            close()
        }
        drawPath(path = rightBevel, color = OnyxColors.Cyan)

        val coreOuter = Path().apply {
            moveTo(cx, cy - h * 0.14f)
            lineTo(cx + w * 0.13f, cy)
            lineTo(cx, cy + h * 0.14f)
            lineTo(cx - w * 0.13f, cy)
            close()
        }
        drawPath(path = coreOuter, color = OnyxColors.Emerald)

        val coreInner = Path().apply {
            moveTo(cx, cy - h * 0.07f)
            lineTo(cx + w * 0.065f, cy)
            lineTo(cx, cy + h * 0.07f)
            lineTo(cx - w * 0.065f, cy)
            close()
        }
        drawPath(path = coreInner, color = Color(0xFFD1FAE5))

        val outline = Path().apply {
            moveTo(top.x, top.y)
            lineTo(topRight.x, topRight.y)
            lineTo(botRight.x, botRight.y)
            lineTo(bottom.x, bottom.y)
            lineTo(botLeft.x, botLeft.y)
            lineTo(topLeft.x, topLeft.y)
            close()
        }
        drawPath(
            path = outline,
            color = Color(0xFFA7F3D0).copy(alpha = 0.85f),
            style = Stroke(width = w * 0.032f, join = StrokeJoin.Round, cap = StrokeCap.Round)
        )
    }
}

enum class OnyxIconType {
    PLAY,
    VERSIONS,
    SERVERS,
    LOGS,
    SETTINGS,
    DOWNLOAD,
    CHECK,
    SEARCH,
    SORT,
    PLUS,
    TRASH
}

@Composable
fun OnyxIcon(
    type: OnyxIconType,
    tint: Color,
    size: Dp = 20.dp,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val stroke = Stroke(width = w * 0.1f, cap = StrokeCap.Round, join = StrokeJoin.Round)

        when (type) {
            OnyxIconType.PLAY -> {
                val p = Path().apply {
                    moveTo(w * 0.28f, h * 0.18f)
                    lineTo(w * 0.84f, h * 0.50f)
                    lineTo(w * 0.28f, h * 0.82f)
                    close()
                }
                drawPath(p, color = tint)
            }

            OnyxIconType.VERSIONS -> {
                val topLayer = Path().apply {
                    moveTo(w * 0.50f, h * 0.14f)
                    lineTo(w * 0.88f, h * 0.34f)
                    lineTo(w * 0.50f, h * 0.54f)
                    lineTo(w * 0.12f, h * 0.34f)
                    close()
                }
                drawPath(topLayer, color = tint, style = stroke)
                val midLayer = Path().apply {
                    moveTo(w * 0.12f, h * 0.54f)
                    lineTo(w * 0.50f, h * 0.74f)
                    lineTo(w * 0.88f, h * 0.54f)
                }
                drawPath(midLayer, color = tint, style = stroke)
                val botLayer = Path().apply {
                    moveTo(w * 0.12f, h * 0.72f)
                    lineTo(w * 0.50f, h * 0.90f)
                    lineTo(w * 0.88f, h * 0.72f)
                }
                drawPath(botLayer, color = tint, style = stroke)
            }

            OnyxIconType.SERVERS -> {
                drawCircle(color = tint, radius = w * 0.38f, style = stroke)
                drawLine(tint, Offset(w * 0.12f, h * 0.50f), Offset(w * 0.88f, h * 0.50f), strokeWidth = w * 0.08f)
                drawLine(tint, Offset(w * 0.50f, h * 0.12f), Offset(w * 0.50f, h * 0.88f), strokeWidth = w * 0.08f)
            }

            OnyxIconType.LOGS -> {
                // Terminal prompt >_
                val chevron = Path().apply {
                    moveTo(w * 0.18f, h * 0.28f)
                    lineTo(w * 0.44f, h * 0.50f)
                    lineTo(w * 0.18f, h * 0.72f)
                }
                drawPath(chevron, color = tint, style = stroke)
                drawLine(tint, Offset(w * 0.52f, h * 0.72f), Offset(w * 0.84f, h * 0.72f), strokeWidth = w * 0.10f, cap = StrokeCap.Round)
            }

            OnyxIconType.SETTINGS -> {
                drawLine(tint, Offset(w * 0.14f, h * 0.26f), Offset(w * 0.86f, h * 0.26f), strokeWidth = w * 0.09f, cap = StrokeCap.Round)
                drawCircle(tint, radius = w * 0.10f, center = Offset(w * 0.36f, h * 0.26f))
                drawLine(tint, Offset(w * 0.14f, h * 0.50f), Offset(w * 0.86f, h * 0.50f), strokeWidth = w * 0.09f, cap = StrokeCap.Round)
                drawCircle(tint, radius = w * 0.10f, center = Offset(w * 0.68f, h * 0.50f))
                drawLine(tint, Offset(w * 0.14f, h * 0.74f), Offset(w * 0.86f, h * 0.74f), strokeWidth = w * 0.09f, cap = StrokeCap.Round)
                drawCircle(tint, radius = w * 0.10f, center = Offset(w * 0.44f, h * 0.74f))
            }

            OnyxIconType.DOWNLOAD -> {
                drawLine(tint, Offset(w * 0.50f, h * 0.16f), Offset(w * 0.50f, h * 0.66f), strokeWidth = w * 0.1f, cap = StrokeCap.Round)
                val arrow = Path().apply {
                    moveTo(w * 0.28f, h * 0.48f)
                    lineTo(w * 0.50f, h * 0.70f)
                    lineTo(w * 0.72f, h * 0.48f)
                }
                drawPath(arrow, color = tint, style = stroke)
                drawLine(tint, Offset(w * 0.18f, h * 0.84f), Offset(w * 0.82f, h * 0.84f), strokeWidth = w * 0.1f, cap = StrokeCap.Round)
            }

            OnyxIconType.CHECK -> {
                val p = Path().apply {
                    moveTo(w * 0.20f, h * 0.52f)
                    lineTo(w * 0.42f, h * 0.74f)
                    lineTo(w * 0.82f, h * 0.28f)
                }
                drawPath(p, color = tint, style = stroke)
            }

            OnyxIconType.SEARCH -> {
                drawCircle(tint, radius = w * 0.28f, center = Offset(w * 0.44f, h * 0.44f), style = stroke)
                drawLine(tint, Offset(w * 0.66f, h * 0.66f), Offset(w * 0.86f, h * 0.86f), strokeWidth = w * 0.11f, cap = StrokeCap.Round)
            }

            OnyxIconType.SORT -> {
                drawLine(tint, Offset(w * 0.30f, h * 0.20f), Offset(w * 0.30f, h * 0.80f), strokeWidth = w * 0.09f, cap = StrokeCap.Round)
                drawLine(tint, Offset(w * 0.16f, h * 0.36f), Offset(w * 0.30f, h * 0.20f), strokeWidth = w * 0.09f, cap = StrokeCap.Round)
                drawLine(tint, Offset(w * 0.70f, h * 0.20f), Offset(w * 0.70f, h * 0.80f), strokeWidth = w * 0.09f, cap = StrokeCap.Round)
                drawLine(tint, Offset(w * 0.84f, h * 0.64f), Offset(w * 0.70f, h * 0.80f), strokeWidth = w * 0.09f, cap = StrokeCap.Round)
            }

            OnyxIconType.PLUS -> {
                drawLine(tint, Offset(w * 0.50f, h * 0.20f), Offset(w * 0.50f, h * 0.80f), strokeWidth = w * 0.11f, cap = StrokeCap.Round)
                drawLine(tint, Offset(w * 0.20f, h * 0.50f), Offset(w * 0.80f, h * 0.50f), strokeWidth = w * 0.11f, cap = StrokeCap.Round)
            }

            OnyxIconType.TRASH -> {
                drawLine(tint, Offset(w * 0.20f, h * 0.28f), Offset(w * 0.80f, h * 0.28f), strokeWidth = w * 0.09f, cap = StrokeCap.Round)
                drawLine(tint, Offset(w * 0.38f, h * 0.16f), Offset(w * 0.62f, h * 0.16f), strokeWidth = w * 0.09f, cap = StrokeCap.Round)
                val bin = Path().apply {
                    moveTo(w * 0.28f, h * 0.28f)
                    lineTo(w * 0.32f, h * 0.84f)
                    lineTo(w * 0.68f, h * 0.84f)
                    lineTo(w * 0.72f, h * 0.28f)
                }
                drawPath(bin, color = tint, style = stroke)
            }
        }
    }
}
