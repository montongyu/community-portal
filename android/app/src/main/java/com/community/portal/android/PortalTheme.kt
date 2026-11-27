package com.community.portal.android

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import androidx.compose.ui.Alignment
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val PortalColors = lightColorScheme(
    primary = Color(0xFF1F546D),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFDCEEF5),
    onPrimaryContainer = Color(0xFF103445),
    secondary = Color(0xFF3E6C7A),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFE7F0F3),
    onSecondaryContainer = Color(0xFF1A3A44),
    background = Color(0xFFF3F6F9),
    onBackground = Color(0xFF14212B),
    surface = Color.White,
    onSurface = Color(0xFF14212B),
    surfaceVariant = Color(0xFFEDF2F6),
    onSurfaceVariant = Color(0xFF536574),
    outline = Color(0xFFB5C4D0),
    outlineVariant = Color(0xFFE1E8EE),
    error = Color(0xFFC23B3B),
    onError = Color.White,
    errorContainer = Color(0xFFFDECEC),
    onErrorContainer = Color(0xFF7A1D1D),
)

private val PortalDarkColors = darkColorScheme(
    primary = Color(0xFF9DD1E8), onPrimary = Color(0xFF103445),
    primaryContainer = Color(0xFF214E64), onPrimaryContainer = Color(0xFFDAF1FF),
    secondary = Color(0xFFAACDD8), secondaryContainer = Color(0xFF2F4852),
    background = Color(0xFF141A20), onBackground = Color(0xFFE6EDF2),
    surface = Color(0xFF1D252D), onSurface = Color(0xFFE6EDF2),
    surfaceVariant = Color(0xFF2A3540), onSurfaceVariant = Color(0xFFBBCAD5),
    outline = Color(0xFF718393), outlineVariant = Color(0xFF41515F),
    error = Color(0xFFFFB4AE), errorContainer = Color(0xFF76241D),
)

private val PortalShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
)

private val PortalTypography = Typography(
    headlineMedium = TextStyle(fontSize = 22.sp, lineHeight = 30.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.2).sp),
    headlineSmall = TextStyle(fontSize = 19.sp, lineHeight = 26.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.1).sp),
    titleLarge = TextStyle(fontSize = 17.sp, lineHeight = 24.sp, fontWeight = FontWeight.Bold),
    titleMedium = TextStyle(fontSize = 15.5.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold),
    titleSmall = TextStyle(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold),
    bodyLarge = TextStyle(fontSize = 14.5.sp, lineHeight = 21.sp, fontWeight = FontWeight.Normal),
    bodyMedium = TextStyle(fontSize = 13.5.sp, lineHeight = 20.sp, fontWeight = FontWeight.Normal),
    bodySmall = TextStyle(fontSize = 12.sp, lineHeight = 17.sp, fontWeight = FontWeight.Normal),
    labelLarge = TextStyle(fontSize = 13.5.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium),
    labelMedium = TextStyle(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium),
    labelSmall = TextStyle(fontSize = 11.sp, lineHeight = 14.sp, fontWeight = FontWeight.Medium),
)

@Composable
internal fun PortalTheme(dark: Boolean, hue: Int?, content: @Composable () -> Unit) {
    val base = if (dark) PortalDarkColors else PortalColors
    val colors = if (hue == null) base else {
        val angle = hue.toFloat()
        base.copy(
            primary = if (dark) Color.hsl(angle, 0.67f, 0.76f) else Color.hsl(angle, 0.53f, 0.28f),
            onPrimary = if (dark) Color(0xFF14212B) else Color.White,
            primaryContainer = if (dark) Color.hsl(angle, 0.34f, 0.27f) else Color.hsl(angle, 0.51f, 0.92f),
            onPrimaryContainer = if (dark) Color.hsl(angle, 0.57f, 0.94f) else Color.hsl(angle, 0.54f, 0.22f),
        )
    }
    MaterialTheme(colorScheme = colors, typography = PortalTypography, shapes = PortalShapes, content = content)
}

@Composable
internal fun UnreadDot(modifier: Modifier = Modifier) {
    Box(modifier.size(7.dp).background(Color(0xFFED444C), CircleShape))
}

internal enum class PortalTone(val background: Color, val content: Color) {
    Primary(Color(0xFFDCEEF5), Color(0xFF15455B)),
    Success(Color(0xFFE1F3EA), Color(0xFF1C6B43)),
    Warning(Color(0xFFFFF2DB), Color(0xFF9A5B00)),
    Danger(Color(0xFFFDECEC), Color(0xFFB3261E)),
    Neutral(Color(0xFFECF1F5), Color(0xFF4C5E6D)),
}

@Composable
internal fun StatusPill(text: String, tone: PortalTone, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        shape = CircleShape,
        color = tone.background,
    ) {
        Text(
            text = text,
            color = tone.content,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
        )
    }
}

@Composable
internal fun PortalTopBar(
    title: String,
    backLabel: String,
    onBack: () -> Unit,
    busy: Boolean,
    subtitle: String = "",
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    val primary = MaterialTheme.colorScheme.primary
    val primaryContainer = MaterialTheme.colorScheme.primaryContainer
    var showProgress by remember { mutableStateOf(false) }
    LaunchedEffect(busy) {
        if (busy) {
            delay(160)
            showProgress = true
        } else {
            showProgress = false
        }
    }
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shadowElevation = 2.dp,
    ) {
        Column(Modifier.fillMaxWidth().statusBarsPadding()) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Surface(
                    onClick = onBack,
                    shape = CircleShape,
                    color = primaryContainer,
                    border = BorderStroke(1.dp, primary.copy(alpha = 0.22f)),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 11.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Canvas(Modifier.size(14.dp)) {
                            val stroke = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                            val midY = size.height / 2f
                            drawLine(primary, Offset(size.width * 0.85f, midY), Offset(size.width * 0.2f, midY), strokeWidth = stroke.width, cap = StrokeCap.Round)
                            drawLine(primary, Offset(size.width * 0.48f, size.height * 0.2f), Offset(size.width * 0.18f, midY), strokeWidth = stroke.width, cap = StrokeCap.Round)
                            drawLine(primary, Offset(size.width * 0.48f, size.height * 0.8f), Offset(size.width * 0.18f, midY), strokeWidth = stroke.width, cap = StrokeCap.Round)
                        }
                        Text(
                            text = backLabel.ifBlank { "返回" },
                            color = primary,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                        )
                    }
                }
                Column(
                    modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (subtitle.isNotBlank()) {
                        Text(
                            subtitle,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (actionLabel != null && onAction != null) {
                    TextButton(
                        onClick = { if (!busy) onAction() },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    ) {
                        Text(actionLabel, fontWeight = FontWeight.Medium)
                    }
                } else {
                    Spacer(Modifier.width(64.dp))
                }
            }
            Box(Modifier.fillMaxWidth().height(3.dp)) {
                HorizontalDivider(
                    color = MaterialTheme.colorScheme.outlineVariant,
                    modifier = Modifier.align(Alignment.BottomCenter),
                )
                if (showProgress) {
                    LinearProgressIndicator(Modifier.fillMaxSize())
                }
            }
        }
    }
}

@Composable
internal fun PortalBanner(text: String, isError: Boolean, modifier: Modifier = Modifier) {
    val bg = if (isError) PortalTone.Danger.background else PortalTone.Success.background
    val fg = if (isError) PortalTone.Danger.content else PortalTone.Success.content
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = bg,
        border = BorderStroke(1.dp, fg.copy(alpha = 0.2f)),
    ) {
        Text(
            text = text,
            color = fg,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
        )
    }
}

internal fun portalPageTransition(forward: Boolean = true): ContentTransform {
    val dir = if (forward) 1 else -1
    val fadeInSpec = tween<Float>(durationMillis = 210, easing = FastOutSlowInEasing)
    val fadeOutSpec = tween<Float>(durationMillis = 150, easing = FastOutSlowInEasing)
    return ContentTransform(
        targetContentEnter = slideInHorizontally(animationSpec = tween(240, easing = FastOutSlowInEasing)) { full -> dir * (full / 6) } +
            fadeIn(animationSpec = fadeInSpec),
        initialContentExit = slideOutHorizontally(animationSpec = tween(200, easing = FastOutSlowInEasing)) { full -> -dir * (full / 10) } +
            fadeOut(animationSpec = fadeOutSpec),
        sizeTransform = null,
    )
}

@Composable
internal fun <T> PortalPageTransition(
    targetState: T,
    modifier: Modifier = Modifier,
    forward: Boolean = true,
    content: @Composable (T) -> Unit,
) {
    AnimatedContent(
        targetState = targetState,
        modifier = modifier,
        transitionSpec = { portalPageTransition(forward) },
        label = "portal-page",
    ) { state ->
        content(state)
    }
}

@Composable
internal fun <T> PortalFadeContent(
    targetState: T,
    modifier: Modifier = Modifier,
    content: @Composable (T) -> Unit,
) {
    Crossfade(
        targetState = targetState,
        modifier = modifier,
        animationSpec = tween(durationMillis = 160, easing = FastOutSlowInEasing),
        label = "portal-fade",
        content = content,
    )
}

@Composable
internal fun PortalExpandable(
    visible: Boolean,
    content: @Composable () -> Unit,
) {
    AnimatedVisibility(
        visible = visible,
        enter = expandVertically(animationSpec = tween(180, easing = FastOutSlowInEasing)) +
            fadeIn(animationSpec = tween(180, easing = FastOutSlowInEasing)),
        exit = shrinkVertically(animationSpec = tween(140, easing = FastOutSlowInEasing)) +
            fadeOut(animationSpec = tween(140, easing = FastOutSlowInEasing)),
    ) {
        content()
    }
}

@Composable
internal fun PortalCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = RoundedCornerShape(16.dp)
    val border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    val colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    val elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    if (onClick != null) {
        val interaction = remember { MutableInteractionSource() }
        val pressed by interaction.collectIsPressedAsState()
        val scale by animateFloatAsState(
            targetValue = if (pressed) 0.98f else 1f,
            animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMedium),
            label = "card-press",
        )
        Card(
            onClick = onClick,
            interactionSource = interaction,
            modifier = modifier.fillMaxWidth().graphicsLayer { scaleX = scale; scaleY = scale },
            shape = shape,
            colors = colors,
            border = border,
            elevation = elevation,
        ) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp), content = content)
        }
    } else {
        Card(
            modifier = modifier.fillMaxWidth(),
            shape = shape,
            colors = colors,
            border = border,
            elevation = elevation,
        ) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp), content = content)
        }
    }
}

@Composable
internal fun PortalEmptyCard(text: String) {
    PortalCard {
        Box(
            modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

internal fun statusTone(label: String): PortalTone = when {
    label.contains("失败") || label.contains("退回") || label.contains("拒绝") || label.contains("终止") ||
        label.contains("撤销") || label.contains("逾期") -> PortalTone.Danger
    label.contains("完成") || label.contains("验收") || label.contains("确认") || label.contains("送达") ||
        label.contains("核对") || label.contains("生效") || label.contains("已生成") -> PortalTone.Success
    label.contains("待") || label.contains("未读") || label.contains("处理") || label.contains("配送") ||
        label.contains("备餐") || label.contains("派单") || label.contains("审核") -> PortalTone.Warning
    label.contains("取消") || label.contains("暂停") || label.contains("已读") -> PortalTone.Neutral
    else -> PortalTone.Primary
}

@Composable
internal fun PortalInfoRow(label: String, value: String) {
    if (value.isBlank()) return
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.widthIn(min = 68.dp),
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.End,
            modifier = Modifier.weight(1f),
        )
    }
}
