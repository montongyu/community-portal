package com.community.portal.android

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

internal enum class PortalIconKind {
    Community, Repair, Message, Meal, Pet, Bill, Calendar, Recurring, Incident, Square, Envelope, Sun, Moon, Monitor, Palette, Refresh, Eye, EyeOff, ChevronRight, Menu, Image, Plus, Minus, Typeface, ThumbUp, ThumbUpFilled, Flag, Heart, Gift, ShieldCheck, BuildingMap, Health, Search, Location, Clock, Close, Send, Default
}

@Composable
internal fun PortalIconBadge(
    icon: PortalIconKind,
    background: Color,
    foreground: Color,
    modifier: Modifier = Modifier,
    sizeDp: Int = 36,
    cornerDp: Int = 10,
) {
    val dark = LocalPortalDark.current
    val neutral = background == Color.Unspecified
    val resolvedBg = when {
        neutral -> MaterialTheme.colorScheme.surfaceVariant
        dark -> foreground.copy(alpha = 0.18f)
        else -> background
    }
    val resolvedFg = when {
        neutral -> MaterialTheme.colorScheme.onSurface
        dark -> lerp(foreground, Color.White, 0.44f)
        else -> foreground
    }
    val borderStroke = if (neutral) {
        BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant)
    } else if (dark) {
        BorderStroke(0.75.dp, foreground.copy(alpha = 0.28f))
    } else null
    Box(
        modifier = modifier
            .size(sizeDp.dp)
            .clip(RoundedCornerShape(cornerDp.dp))
            .background(resolvedBg)
            .then(if (borderStroke != null) Modifier.border(borderStroke, RoundedCornerShape(cornerDp.dp)) else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        PortalVectorIcon(icon = icon, tint = resolvedFg, size = (sizeDp * 0.54f).dp)
    }
}

@Composable
internal fun PortalSquircleIconBadge(
    icon: PortalIconKind,
    startColor: Color,
    endColor: Color,
    modifier: Modifier = Modifier,
    sizeDp: Int = 46,
    cornerDp: Int = 15,
) {
    val shape = RoundedCornerShape(cornerDp.dp)
    val dark = LocalPortalDark.current
    Box(
        modifier = modifier
            .size(sizeDp.dp)
            .shadow(if (dark) 0.dp else 2.dp, shape)
            .clip(shape)
            .background(Brush.linearGradient(listOf(startColor, endColor))),
        contentAlignment = Alignment.Center,
    ) {
        PortalVectorIcon(icon = icon, tint = Color.White, size = (sizeDp * 0.48f).dp)
    }
}

@Composable
internal fun PortalVectorIcon(icon: PortalIconKind, tint: Color, size: Dp = 22.dp) {
    Canvas(modifier = Modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val stroke = Stroke(width = w * 0.09f, cap = StrokeCap.Round, join = StrokeJoin.Round)

        when (icon) {
            PortalIconKind.Community -> {
                // Minimalist roof + house body + window dot
                val roof = Path().apply {
                    moveTo(w * 0.14f, h * 0.48f)
                    lineTo(w * 0.50f, h * 0.16f)
                    lineTo(w * 0.86f, h * 0.48f)
                }
                drawPath(roof, tint, style = stroke)
                val body = Path().apply {
                    moveTo(w * 0.24f, h * 0.46f)
                    lineTo(w * 0.24f, h * 0.84f)
                    lineTo(w * 0.76f, h * 0.84f)
                    lineTo(w * 0.76f, h * 0.46f)
                }
                drawPath(body, tint, style = stroke)
                drawRoundRect(
                    color = tint,
                    topLeft = Offset(w * 0.42f, h * 0.58f),
                    size = Size(w * 0.16f, h * 0.26f),
                    cornerRadius = CornerRadius(w * 0.05f, w * 0.05f),
                    style = stroke,
                )
            }

            PortalIconKind.Repair -> {
                // Minimalist diagonal wrench
                drawLine(tint, Offset(w * 0.22f, h * 0.78f), Offset(w * 0.62f, h * 0.38f), strokeWidth = w * 0.11f, cap = StrokeCap.Round)
                drawArc(
                    color = tint,
                    startAngle = 35f,
                    sweepAngle = 260f,
                    useCenter = false,
                    topLeft = Offset(w * 0.48f, h * 0.14f),
                    size = Size(w * 0.36f, h * 0.36f),
                    style = stroke,
                )
                drawCircle(tint, radius = w * 0.06f, center = Offset(w * 0.24f, h * 0.76f))
            }

            PortalIconKind.Message -> {
                // Speech bubble with two lines
                val bubble = Path().apply {
                    moveTo(w * 0.20f, h * 0.22f)
                    lineTo(w * 0.80f, h * 0.22f)
                    quadraticTo(w * 0.88f, h * 0.22f, w * 0.88f, h * 0.30f)
                    lineTo(w * 0.88f, h * 0.64f)
                    quadraticTo(w * 0.88f, h * 0.72f, w * 0.80f, h * 0.72f)
                    lineTo(w * 0.44f, h * 0.72f)
                    lineTo(w * 0.24f, h * 0.86f)
                    lineTo(w * 0.26f, h * 0.72f)
                    lineTo(w * 0.20f, h * 0.72f)
                    quadraticTo(w * 0.12f, h * 0.72f, w * 0.12f, h * 0.64f)
                    lineTo(w * 0.12f, h * 0.30f)
                    quadraticTo(w * 0.12f, h * 0.22f, w * 0.20f, h * 0.22f)
                    close()
                }
                drawPath(bubble, tint, style = stroke)
                drawLine(tint, Offset(w * 0.30f, h * 0.42f), Offset(w * 0.70f, h * 0.42f), strokeWidth = w * 0.08f, cap = StrokeCap.Round)
                drawLine(tint, Offset(w * 0.30f, h * 0.56f), Offset(w * 0.56f, h * 0.56f), strokeWidth = w * 0.08f, cap = StrokeCap.Round)
            }

            PortalIconKind.Meal -> {
                // Warm bowl + steam lines
                drawArc(
                    color = tint,
                    startAngle = 0f,
                    sweepAngle = 180f,
                    useCenter = false,
                    topLeft = Offset(w * 0.16f, h * 0.28f),
                    size = Size(w * 0.68f, h * 0.50f),
                    style = stroke,
                )
                drawLine(tint, Offset(w * 0.14f, h * 0.52f), Offset(w * 0.86f, h * 0.52f), strokeWidth = w * 0.09f, cap = StrokeCap.Round)
                drawLine(tint, Offset(w * 0.36f, h * 0.82f), Offset(w * 0.64f, h * 0.82f), strokeWidth = w * 0.09f, cap = StrokeCap.Round)
                drawLine(tint, Offset(w * 0.36f, h * 0.34f), Offset(w * 0.36f, h * 0.20f), strokeWidth = w * 0.08f, cap = StrokeCap.Round)
                drawLine(tint, Offset(w * 0.50f, h * 0.30f), Offset(w * 0.50f, h * 0.16f), strokeWidth = w * 0.08f, cap = StrokeCap.Round)
                drawLine(tint, Offset(w * 0.64f, h * 0.34f), Offset(w * 0.64f, h * 0.20f), strokeWidth = w * 0.08f, cap = StrokeCap.Round)
            }

            PortalIconKind.Pet -> {
                // Minimalist paw print
                drawCircle(tint, radius = w * 0.09f, center = Offset(w * 0.24f, h * 0.42f))
                drawCircle(tint, radius = w * 0.095f, center = Offset(w * 0.42f, h * 0.27f))
                drawCircle(tint, radius = w * 0.095f, center = Offset(w * 0.60f, h * 0.27f))
                drawCircle(tint, radius = w * 0.09f, center = Offset(w * 0.76f, h * 0.42f))
                drawOval(
                    color = tint,
                    topLeft = Offset(w * 0.30f, h * 0.48f),
                    size = Size(w * 0.40f, h * 0.32f),
                )
            }

            PortalIconKind.Bill -> {
                // Water droplet with inner highlight
                val drop = Path().apply {
                    moveTo(w * 0.50f, h * 0.14f)
                    cubicTo(w * 0.74f, h * 0.42f, w * 0.80f, h * 0.56f, w * 0.80f, h * 0.64f)
                    cubicTo(w * 0.80f, h * 0.78f, w * 0.67f, h * 0.86f, w * 0.50f, h * 0.86f)
                    cubicTo(w * 0.33f, h * 0.86f, w * 0.20f, h * 0.78f, w * 0.20f, h * 0.64f)
                    cubicTo(w * 0.20f, h * 0.56f, w * 0.26f, h * 0.42f, w * 0.50f, h * 0.14f)
                    close()
                }
                drawPath(drop, tint, style = stroke)
                drawArc(
                    color = tint,
                    startAngle = 110f,
                    sweepAngle = 60f,
                    useCenter = false,
                    topLeft = Offset(w * 0.32f, h * 0.50f),
                    size = Size(w * 0.36f, h * 0.26f),
                    style = stroke,
                )
            }

            PortalIconKind.Calendar -> {
                // Calendar outline + top rings + date dots
                drawRoundRect(
                    color = tint,
                    topLeft = Offset(w * 0.16f, h * 0.26f),
                    size = Size(w * 0.68f, h * 0.58f),
                    cornerRadius = CornerRadius(w * 0.12f, w * 0.12f),
                    style = stroke,
                )
                drawLine(tint, Offset(w * 0.16f, h * 0.44f), Offset(w * 0.84f, h * 0.44f), strokeWidth = w * 0.08f)
                drawLine(tint, Offset(w * 0.34f, h * 0.16f), Offset(w * 0.34f, h * 0.32f), strokeWidth = w * 0.09f, cap = StrokeCap.Round)
                drawLine(tint, Offset(w * 0.66f, h * 0.16f), Offset(w * 0.66f, h * 0.32f), strokeWidth = w * 0.09f, cap = StrokeCap.Round)
                drawCircle(tint, radius = w * 0.05f, center = Offset(w * 0.36f, h * 0.60f))
                drawCircle(tint, radius = w * 0.05f, center = Offset(w * 0.50f, h * 0.60f))
                drawCircle(tint, radius = w * 0.05f, center = Offset(w * 0.64f, h * 0.60f))
            }

            PortalIconKind.Recurring -> {
                // Circular repeat arrows
                drawArc(
                    color = tint,
                    startAngle = -140f,
                    sweepAngle = 150f,
                    useCenter = false,
                    topLeft = Offset(w * 0.18f, h * 0.18f),
                    size = Size(w * 0.64f, h * 0.64f),
                    style = stroke,
                )
                drawArc(
                    color = tint,
                    startAngle = 40f,
                    sweepAngle = 150f,
                    useCenter = false,
                    topLeft = Offset(w * 0.18f, h * 0.18f),
                    size = Size(w * 0.64f, h * 0.64f),
                    style = stroke,
                )
                drawCircle(tint, radius = w * 0.07f, center = Offset(w * 0.50f, h * 0.50f))
            }

            PortalIconKind.Incident -> {
                val tri = Path().apply {
                    moveTo(w * 0.50f, h * 0.16f)
                    lineTo(w * 0.86f, h * 0.80f)
                    lineTo(w * 0.14f, h * 0.80f)
                    close()
                }
                drawPath(tri, tint, style = stroke)
                drawLine(tint, Offset(w * 0.50f, h * 0.38f), Offset(w * 0.50f, h * 0.58f), strokeWidth = w * 0.09f, cap = StrokeCap.Round)
                drawCircle(tint, radius = w * 0.055f, center = Offset(w * 0.50f, h * 0.69f))
            }

            PortalIconKind.Square -> {
                drawCircle(tint, radius = w * 0.14f, center = Offset(w * 0.36f, h * 0.36f), style = stroke)
                drawCircle(tint, radius = w * 0.12f, center = Offset(w * 0.68f, h * 0.40f), style = stroke)
                drawArc(
                    color = tint,
                    startAngle = 180f,
                    sweepAngle = 180f,
                    useCenter = false,
                    topLeft = Offset(w * 0.14f, h * 0.56f),
                    size = Size(w * 0.44f, h * 0.34f),
                    style = stroke,
                )
                drawArc(
                    color = tint,
                    startAngle = 195f,
                    sweepAngle = 150f,
                    useCenter = false,
                    topLeft = Offset(w * 0.50f, h * 0.58f),
                    size = Size(w * 0.36f, h * 0.30f),
                    style = stroke,
                )
            }

            PortalIconKind.Envelope -> {
                drawRoundRect(tint, topLeft = Offset(w * 0.11f, h * 0.22f), size = Size(w * 0.78f, h * 0.56f),
                    cornerRadius = CornerRadius(w * 0.1f), style = stroke)
                val flap = Path().apply {
                    moveTo(w * 0.14f, h * 0.29f)
                    lineTo(w * 0.5f, h * 0.56f)
                    lineTo(w * 0.86f, h * 0.29f)
                }
                drawPath(flap, tint, style = stroke)
            }
            PortalIconKind.Sun -> {
                drawCircle(tint, radius = w * 0.2f, style = stroke)
                for (ray in 0..7) {
                    val angle = ray * kotlin.math.PI / 4
                    val direction = Offset(kotlin.math.cos(angle).toFloat(), kotlin.math.sin(angle).toFloat())
                    drawLine(tint, center + direction * (w * 0.32f), center + direction * (w * 0.43f),
                        strokeWidth = stroke.width, cap = StrokeCap.Round)
                }
            }
            PortalIconKind.Moon -> {
                val crescent = Path().apply {
                    moveTo(w * 0.51f, h * 0.13f)
                    cubicTo(w * 0.34f, h * 0.55f, w * 0.55f, h * 0.73f, w * 0.86f, h * 0.66f)
                    cubicTo(w * 0.68f, h * 1.0f, w * 0.23f, h * 0.91f, w * 0.17f, h * 0.57f)
                    cubicTo(w * 0.13f, h * 0.35f, w * 0.29f, h * 0.17f, w * 0.51f, h * 0.13f)
                    close()
                }
                drawPath(crescent, tint, style = stroke)
            }
            PortalIconKind.Monitor -> {
                drawRoundRect(tint, topLeft = Offset(w * 0.10f, h * 0.15f), size = Size(w * 0.80f, h * 0.55f),
                    cornerRadius = CornerRadius(w * 0.08f), style = stroke)
                drawLine(tint, Offset(w * 0.50f, h * 0.70f), Offset(w * 0.50f, h * 0.86f),
                    strokeWidth = stroke.width, cap = StrokeCap.Round)
                drawLine(tint, Offset(w * 0.32f, h * 0.86f), Offset(w * 0.68f, h * 0.86f),
                    strokeWidth = stroke.width, cap = StrokeCap.Round)
            }
            PortalIconKind.Palette -> {
                val palette = Path().apply {
                    moveTo(w * 0.46f, h * 0.88f)
                    cubicTo(w * 0.18f, h * 0.88f, w * 0.09f, h * 0.65f, w * 0.13f, h * 0.45f)
                    cubicTo(w * 0.20f, h * 0.12f, w * 0.63f, h * 0.05f, w * 0.82f, h * 0.25f)
                    cubicTo(w * 1.00f, h * 0.43f, w * 0.89f, h * 0.61f, w * 0.70f, h * 0.60f)
                    cubicTo(w * 0.51f, h * 0.58f, w * 0.66f, h * 0.88f, w * 0.46f, h * 0.88f)
                    close()
                }
                drawPath(palette, tint, style = stroke)
                listOf(Offset(0.30f, 0.48f), Offset(0.42f, 0.29f), Offset(0.64f, 0.31f)).forEach {
                    drawCircle(tint, radius = w * 0.045f, center = Offset(w * it.x, h * it.y))
                }
            }

            PortalIconKind.Refresh -> {
                drawArc(
                    color = tint, startAngle = -50f, sweepAngle = 300f, useCenter = false,
                    topLeft = Offset(w * 0.17f, h * 0.17f), size = Size(w * 0.66f, h * 0.66f),
                    style = stroke,
                )
                val end = Offset(w * 0.71f, h * 0.25f)
                drawLine(tint, end, Offset(w * 0.85f, h * 0.25f), strokeWidth = stroke.width, cap = StrokeCap.Round)
                drawLine(tint, end, Offset(w * 0.71f, h * 0.10f), strokeWidth = stroke.width, cap = StrokeCap.Round)
            }
            PortalIconKind.Eye, PortalIconKind.EyeOff -> {
                val archTop = Path().apply {
                    moveTo(w * 0.12f, h * 0.50f)
                    cubicTo(w * 0.30f, h * 0.22f, w * 0.70f, h * 0.22f, w * 0.88f, h * 0.50f)
                    cubicTo(w * 0.70f, h * 0.78f, w * 0.30f, h * 0.78f, w * 0.12f, h * 0.50f)
                    close()
                }
                drawPath(archTop, tint, style = stroke)
                drawCircle(tint, radius = w * 0.12f, center = Offset(w * 0.50f, h * 0.50f), style = stroke)
                if (icon == PortalIconKind.EyeOff) {
                    drawLine(tint, Offset(w * 0.18f, h * 0.82f), Offset(w * 0.82f, h * 0.18f),
                        strokeWidth = stroke.width, cap = StrokeCap.Round)
                }
            }
            PortalIconKind.ChevronRight -> {
                drawLine(tint, Offset(w * 0.38f, h * 0.22f), Offset(w * 0.68f, h * 0.50f),
                    strokeWidth = stroke.width, cap = StrokeCap.Round)
                drawLine(tint, Offset(w * 0.68f, h * 0.50f), Offset(w * 0.38f, h * 0.78f),
                    strokeWidth = stroke.width, cap = StrokeCap.Round)
            }
            PortalIconKind.Menu -> {
                drawLine(tint, Offset(w * 0.16f, h * 0.28f), Offset(w * 0.84f, h * 0.28f),
                    strokeWidth = stroke.width, cap = StrokeCap.Round)
                drawLine(tint, Offset(w * 0.16f, h * 0.50f), Offset(w * 0.84f, h * 0.50f),
                    strokeWidth = stroke.width, cap = StrokeCap.Round)
                drawLine(tint, Offset(w * 0.16f, h * 0.72f), Offset(w * 0.84f, h * 0.72f),
                    strokeWidth = stroke.width, cap = StrokeCap.Round)
            }
            PortalIconKind.Image -> {
                drawRoundRect(tint, topLeft = Offset(w * 0.14f, h * 0.18f), size = Size(w * 0.72f, h * 0.64f),
                    cornerRadius = CornerRadius(w * 0.10f), style = stroke)
                drawCircle(tint, radius = w * 0.07f, center = Offset(w * 0.34f, h * 0.36f))
                val mountain = Path().apply {
                    moveTo(w * 0.22f, h * 0.74f)
                    lineTo(w * 0.44f, h * 0.50f)
                    lineTo(w * 0.58f, h * 0.64f)
                    lineTo(w * 0.68f, h * 0.54f)
                    lineTo(w * 0.80f, h * 0.74f)
                }
                drawPath(mountain, tint, style = stroke)
            }
            PortalIconKind.Plus -> {
                drawLine(tint, Offset(w * 0.22f, h * 0.50f), Offset(w * 0.78f, h * 0.50f),
                    strokeWidth = stroke.width, cap = StrokeCap.Round)
                drawLine(tint, Offset(w * 0.50f, h * 0.22f), Offset(w * 0.50f, h * 0.78f),
                    strokeWidth = stroke.width, cap = StrokeCap.Round)
            }
            PortalIconKind.Minus -> {
                drawLine(tint, Offset(w * 0.22f, h * 0.50f), Offset(w * 0.78f, h * 0.50f),
                    strokeWidth = stroke.width, cap = StrokeCap.Round)
            }
            PortalIconKind.Typeface -> {
                drawLine(tint, Offset(w * 0.20f, h * 0.24f), Offset(w * 0.80f, h * 0.24f),
                    strokeWidth = stroke.width, cap = StrokeCap.Round)
                drawLine(tint, Offset(w * 0.50f, h * 0.24f), Offset(w * 0.50f, h * 0.80f),
                    strokeWidth = stroke.width, cap = StrokeCap.Round)
                drawLine(tint, Offset(w * 0.36f, h * 0.80f), Offset(w * 0.64f, h * 0.80f),
                    strokeWidth = stroke.width, cap = StrokeCap.Round)
            }
            PortalIconKind.ThumbUp, PortalIconKind.ThumbUpFilled -> {
                drawRoundRect(
                    tint,
                    topLeft = Offset(w * 0.14f, h * 0.44f),
                    size = Size(w * 0.18f, h * 0.40f),
                    cornerRadius = CornerRadius(w * 0.04f),
                    style = if (icon == PortalIconKind.ThumbUpFilled) androidx.compose.ui.graphics.drawscope.Fill else stroke,
                )
                val body = Path().apply {
                    moveTo(w * 0.34f, h * 0.44f)
                    lineTo(w * 0.48f, h * 0.18f)
                    cubicTo(w * 0.55f, h * 0.14f, w * 0.60f, h * 0.20f, w * 0.58f, h * 0.34f)
                    lineTo(w * 0.56f, h * 0.40f)
                    lineTo(w * 0.79f, h * 0.40f)
                    cubicTo(w * 0.87f, h * 0.40f, w * 0.90f, h * 0.47f, w * 0.88f, h * 0.54f)
                    lineTo(w * 0.82f, h * 0.77f)
                    cubicTo(w * 0.80f, h * 0.82f, w * 0.75f, h * 0.84f, w * 0.69f, h * 0.84f)
                    lineTo(w * 0.34f, h * 0.84f)
                    close()
                }
                if (icon == PortalIconKind.ThumbUpFilled) {
                    drawPath(body, tint)
                } else {
                    drawPath(body, tint, style = stroke)
                }
            }
            PortalIconKind.Flag -> {
                drawLine(tint, Offset(w * 0.24f, h * 0.16f), Offset(w * 0.24f, h * 0.86f),
                    strokeWidth = stroke.width, cap = StrokeCap.Round)
                val pennant = Path().apply {
                    moveTo(w * 0.24f, h * 0.20f)
                    lineTo(w * 0.78f, h * 0.20f)
                    lineTo(w * 0.66f, h * 0.38f)
                    lineTo(w * 0.78f, h * 0.56f)
                    lineTo(w * 0.24f, h * 0.56f)
                    close()
                }
                drawPath(pennant, tint, style = stroke)
            }
            PortalIconKind.Heart -> {
                val heart = Path().apply {
                    moveTo(w * 0.50f, h * 0.82f)
                    cubicTo(w * 0.18f, h * 0.62f, w * 0.12f, h * 0.38f, w * 0.26f, h * 0.25f)
                    cubicTo(w * 0.36f, h * 0.16f, w * 0.46f, h * 0.22f, w * 0.50f, h * 0.32f)
                    cubicTo(w * 0.54f, h * 0.22f, w * 0.64f, h * 0.16f, w * 0.74f, h * 0.25f)
                    cubicTo(w * 0.88f, h * 0.38f, w * 0.82f, h * 0.62f, w * 0.50f, h * 0.82f)
                    close()
                }
                drawPath(heart, tint, style = stroke)
            }
            PortalIconKind.Gift -> {
                drawRoundRect(
                    tint,
                    topLeft = Offset(w * 0.18f, h * 0.42f),
                    size = Size(w * 0.64f, h * 0.40f),
                    cornerRadius = CornerRadius(w * 0.06f),
                    style = stroke,
                )
                drawLine(tint, Offset(w * 0.15f, h * 0.42f), Offset(w * 0.85f, h * 0.42f),
                    strokeWidth = stroke.width, cap = StrokeCap.Round)
                drawLine(tint, Offset(w * 0.50f, h * 0.28f), Offset(w * 0.50f, h * 0.82f),
                    strokeWidth = stroke.width, cap = StrokeCap.Round)
                drawCircle(tint, radius = w * 0.10f, center = Offset(w * 0.37f, h * 0.28f), style = stroke)
                drawCircle(tint, radius = w * 0.10f, center = Offset(w * 0.63f, h * 0.28f), style = stroke)
            }
            PortalIconKind.ShieldCheck -> {
                val shield = Path().apply {
                    moveTo(w * 0.50f, h * 0.14f)
                    lineTo(w * 0.80f, h * 0.26f)
                    lineTo(w * 0.80f, h * 0.52f)
                    cubicTo(w * 0.80f, h * 0.70f, w * 0.66f, h * 0.81f, w * 0.50f, h * 0.86f)
                    cubicTo(w * 0.34f, h * 0.81f, w * 0.20f, h * 0.70f, w * 0.20f, h * 0.52f)
                    lineTo(w * 0.20f, h * 0.26f)
                    close()
                }
                drawPath(shield, tint, style = stroke)
                val check = Path().apply {
                    moveTo(w * 0.36f, h * 0.51f)
                    lineTo(w * 0.47f, h * 0.62f)
                    lineTo(w * 0.66f, h * 0.41f)
                }
                drawPath(check, tint, style = stroke)
            }
            PortalIconKind.BuildingMap -> {
                drawRoundRect(
                    tint,
                    topLeft = Offset(w * 0.16f, h * 0.30f),
                    size = Size(w * 0.30f, h * 0.54f),
                    cornerRadius = CornerRadius(w * 0.05f),
                    style = stroke,
                )
                drawRoundRect(
                    tint,
                    topLeft = Offset(w * 0.54f, h * 0.18f),
                    size = Size(w * 0.30f, h * 0.66f),
                    cornerRadius = CornerRadius(w * 0.05f),
                    style = stroke,
                )
                drawLine(tint, Offset(w * 0.26f, h * 0.44f), Offset(w * 0.36f, h * 0.44f),
                    strokeWidth = stroke.width, cap = StrokeCap.Round)
                drawLine(tint, Offset(w * 0.26f, h * 0.58f), Offset(w * 0.36f, h * 0.58f),
                    strokeWidth = stroke.width, cap = StrokeCap.Round)
                drawLine(tint, Offset(w * 0.64f, h * 0.34f), Offset(w * 0.74f, h * 0.34f),
                    strokeWidth = stroke.width, cap = StrokeCap.Round)
                drawLine(tint, Offset(w * 0.64f, h * 0.48f), Offset(w * 0.74f, h * 0.48f),
                    strokeWidth = stroke.width, cap = StrokeCap.Round)
                drawLine(tint, Offset(w * 0.64f, h * 0.62f), Offset(w * 0.74f, h * 0.62f),
                    strokeWidth = stroke.width, cap = StrokeCap.Round)
            }
            PortalIconKind.Health -> {
                val pulse = Path().apply {
                    moveTo(w * 0.14f, h * 0.52f)
                    lineTo(w * 0.30f, h * 0.52f)
                    lineTo(w * 0.40f, h * 0.25f)
                    lineTo(w * 0.56f, h * 0.76f)
                    lineTo(w * 0.66f, h * 0.52f)
                    lineTo(w * 0.86f, h * 0.52f)
                }
                drawPath(pulse, tint, style = stroke)
            }
            PortalIconKind.Search -> {
                drawCircle(
                    tint,
                    radius = w * 0.26f,
                    center = Offset(w * 0.44f, h * 0.44f),
                    style = stroke,
                )
                drawLine(
                    tint,
                    Offset(w * 0.63f, h * 0.63f),
                    Offset(w * 0.83f, h * 0.83f),
                    strokeWidth = stroke.width,
                    cap = StrokeCap.Round,
                )
            }
            PortalIconKind.Location -> {
                val pin = Path().apply {
                    moveTo(w * 0.50f, h * 0.87f)
                    cubicTo(w * 0.50f, h * 0.87f, w * 0.20f, h * 0.58f, w * 0.20f, h * 0.39f)
                    cubicTo(w * 0.20f, h * 0.22f, w * 0.33f, h * 0.13f, w * 0.50f, h * 0.13f)
                    cubicTo(w * 0.67f, h * 0.13f, w * 0.80f, h * 0.22f, w * 0.80f, h * 0.39f)
                    cubicTo(w * 0.80f, h * 0.58f, w * 0.50f, h * 0.87f, w * 0.50f, h * 0.87f)
                    close()
                }
                drawPath(pin, tint, style = stroke)
                drawCircle(tint, radius = w * 0.10f, center = Offset(w * 0.50f, h * 0.39f), style = stroke)
            }
            PortalIconKind.Clock -> {
                drawCircle(tint, radius = w * 0.34f, center = Offset(w * 0.50f, h * 0.50f), style = stroke)
                drawLine(
                    tint,
                    Offset(w * 0.50f, h * 0.30f),
                    Offset(w * 0.50f, h * 0.52f),
                    strokeWidth = stroke.width,
                    cap = StrokeCap.Round,
                )
                drawLine(
                    tint,
                    Offset(w * 0.50f, h * 0.52f),
                    Offset(w * 0.64f, h * 0.60f),
                    strokeWidth = stroke.width,
                    cap = StrokeCap.Round,
                )
            }
            PortalIconKind.Close -> {
                drawLine(tint, Offset(w * 0.26f, h * 0.26f), Offset(w * 0.74f, h * 0.74f), strokeWidth = stroke.width, cap = StrokeCap.Round)
                drawLine(tint, Offset(w * 0.74f, h * 0.26f), Offset(w * 0.26f, h * 0.74f), strokeWidth = stroke.width, cap = StrokeCap.Round)
            }
            PortalIconKind.Send -> {
                val plane = Path().apply {
                    moveTo(w * 0.86f, h * 0.16f)
                    lineTo(w * 0.14f, h * 0.46f)
                    lineTo(w * 0.45f, h * 0.57f)
                    lineTo(w * 0.57f, h * 0.86f)
                    close()
                }
                drawPath(plane, tint, style = stroke)
                drawLine(
                    tint,
                    Offset(w * 0.86f, h * 0.16f),
                    Offset(w * 0.45f, h * 0.57f),
                    strokeWidth = stroke.width,
                    cap = StrokeCap.Round,
                )
            }
            PortalIconKind.Default -> {
                val r = w * 0.11f
                drawCircle(tint, radius = r, center = Offset(w * 0.32f, h * 0.32f))
                drawCircle(tint, radius = r, center = Offset(w * 0.68f, h * 0.32f))
                drawCircle(tint, radius = r, center = Offset(w * 0.32f, h * 0.68f))
                drawCircle(tint, radius = r, center = Offset(w * 0.68f, h * 0.68f))
            }
        }
    }
}
