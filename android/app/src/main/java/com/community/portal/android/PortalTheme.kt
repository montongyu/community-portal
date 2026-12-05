package com.community.portal.android

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

internal enum class PortalFontStyle(val label: String, val family: FontFamily) {
    Sans("默认现代", FontFamily.SansSerif),
    Serif("优雅衬线", FontFamily.Serif),
    Mono("科技等宽", FontFamily.Monospace),
}

internal val LocalPortalDark = compositionLocalOf { false }
internal val LocalHasBackground = compositionLocalOf { false }

private val PortalColors = lightColorScheme(
    primary = Color(0xFF165B75),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFE2F1F7),
    onPrimaryContainer = Color(0xFF0E3B4D),
    secondary = Color(0xFF3E6C7A),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFE7F0F3),
    onSecondaryContainer = Color(0xFF1A3A44),
    background = Color(0xFFF5F7FA),
    onBackground = Color(0xFF0F172A),
    surface = Color.White,
    onSurface = Color(0xFF0F172A),
    surfaceVariant = Color(0xFFEDF2F7),
    onSurfaceVariant = Color(0xFF5A6B7C),
    outline = Color(0xFFCBD5E1),
    outlineVariant = Color(0xFFE2E8F0),
    error = Color(0xFFC23B3B),
    onError = Color.White,
    errorContainer = Color(0xFFFDECEC),
    onErrorContainer = Color(0xFF7A1D1D),
)

private val PortalDarkColors = darkColorScheme(
    primary = Color(0xFF8AD0EA),
    onPrimary = Color(0xFF0D2C3A),
    primaryContainer = Color(0xFF1C4456),
    onPrimaryContainer = Color(0xFFDBF3FF),
    secondary = Color(0xFFAACDD8),
    secondaryContainer = Color(0xFF2B414D),
    background = Color(0xFF0E141B),
    onBackground = Color(0xFFEDF2F7),
    surface = Color(0xFF161F29),
    onSurface = Color(0xFFEDF2F7),
    surfaceVariant = Color(0xFF212C39),
    onSurfaceVariant = Color(0xFF9FB0C2),
    outline = Color(0xFF64748B),
    outlineVariant = Color(0xFF2B3847),
    error = Color(0xFFFFB4AE),
    errorContainer = Color(0xFF66221D),
)

private val PortalShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(20.dp),
)

private fun portalTypography(family: FontFamily) = Typography(
    headlineMedium = TextStyle(fontFamily = family, fontSize = 22.sp, lineHeight = 30.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.2).sp),
    headlineSmall = TextStyle(fontFamily = family, fontSize = 19.sp, lineHeight = 26.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.1).sp),
    titleLarge = TextStyle(fontFamily = family, fontSize = 17.sp, lineHeight = 24.sp, fontWeight = FontWeight.Bold),
    titleMedium = TextStyle(fontFamily = family, fontSize = 15.5.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold),
    titleSmall = TextStyle(fontFamily = family, fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold),
    bodyLarge = TextStyle(fontFamily = family, fontSize = 14.5.sp, lineHeight = 21.sp, fontWeight = FontWeight.Normal),
    bodyMedium = TextStyle(fontFamily = family, fontSize = 13.5.sp, lineHeight = 20.sp, fontWeight = FontWeight.Normal),
    bodySmall = TextStyle(fontFamily = family, fontSize = 12.sp, lineHeight = 17.sp, fontWeight = FontWeight.Normal),
    labelLarge = TextStyle(fontFamily = family, fontSize = 13.5.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium),
    labelMedium = TextStyle(fontFamily = family, fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium),
    labelSmall = TextStyle(fontFamily = family, fontSize = 11.sp, lineHeight = 14.sp, fontWeight = FontWeight.Medium),
)

@Composable
internal fun PortalTheme(
    dark: Boolean,
    hue: Int?,
    fontStyle: PortalFontStyle = PortalFontStyle.Sans,
    hasBackground: Boolean = false,
    content: @Composable () -> Unit,
) {
    val base = if (dark) PortalDarkColors else PortalColors
    val colors = if (hue == null) base else {
        val angle = hue.toFloat()
        base.copy(
            primary = if (dark) Color.hsl(angle, 0.67f, 0.76f) else Color.hsl(angle, 0.53f, 0.28f),
            onPrimary = if (dark) Color(0xFF0D2C3A) else Color.White,
            primaryContainer = if (dark) Color.hsl(angle, 0.34f, 0.25f) else Color.hsl(angle, 0.51f, 0.92f),
            onPrimaryContainer = if (dark) Color.hsl(angle, 0.57f, 0.94f) else Color.hsl(angle, 0.54f, 0.22f),
        )
    }
    CompositionLocalProvider(
        LocalPortalDark provides dark,
        LocalHasBackground provides hasBackground,
    ) {
        MaterialTheme(
            colorScheme = colors,
            typography = portalTypography(fontStyle.family),
            shapes = PortalShapes,
            content = content,
        )
    }
}

@Composable
internal fun UnreadDot(modifier: Modifier = Modifier) {
    Box(modifier.size(7.dp).background(Color(0xFFED444C), CircleShape))
}

@Composable
internal fun UnreadBadge(count: Long, modifier: Modifier = Modifier) {
    if (count <= 0) return
    val text = if (count > 99) "99+" else count.toString()
    Surface(
        modifier = modifier,
        shape = CircleShape,
        color = Color(0xFFE53935),
    ) {
        Text(
            text = text,
            color = Color.White,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
        )
    }
}

@Composable
internal fun CountBadge(value: Long, modifier: Modifier = Modifier) {
    val active = value > 0
    val background = if (active) Color(0xFFE53935) else MaterialTheme.colorScheme.surfaceVariant
    val content = if (active) Color.White else MaterialTheme.colorScheme.onSurfaceVariant
    Box(
        modifier = modifier
            .sizeIn(minWidth = 22.dp, minHeight = 22.dp)
            .background(background, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = if (value > 99) "99+" else value.toString(),
            color = content,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 6.dp),
        )
    }
}

internal enum class PortalTone(
    val background: Color,
    val content: Color,
    private val darkBackground: Color,
    private val darkContent: Color,
) {
    Primary(Color(0xFFE2F1F7), Color(0xFF0E475D), Color(0xFF1A3A4A), Color(0xFF93D5EE)),
    Success(Color(0xFFE3F5EC), Color(0xFF16653C), Color(0xFF153B28), Color(0xFF7AD9A6)),
    Warning(Color(0xFFFFF3DD), Color(0xFF925300), Color(0xFF3F2B0D), Color(0xFFF6C26B)),
    Danger(Color(0xFFFDECEC), Color(0xFFB3261E), Color(0xFF471D1D), Color(0xFFF79C96)),
    Neutral(Color(0xFFEEF2F6), Color(0xFF475569), Color(0xFF25303D), Color(0xFFB3C0CE));

    @Composable
    fun backgroundColor(): Color = if (LocalPortalDark.current) darkBackground else background

    @Composable
    fun contentColor(): Color = if (LocalPortalDark.current) darkContent else content
}

@Composable
internal fun StatusPill(text: String, tone: PortalTone, modifier: Modifier = Modifier) {
    val bg = tone.backgroundColor()
    val fg = tone.contentColor()
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(999.dp),
        color = bg,
        border = BorderStroke(1.dp, fg.copy(alpha = 0.22f)),
    ) {
        Text(
            text = text,
            color = fg,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.5.dp),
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
    val hasBg = LocalHasBackground.current
    var showProgress by remember { mutableStateOf(false) }
    LaunchedEffect(busy) {
        if (busy) {
            delay(160)
            showProgress = true
        } else {
            showProgress = false
        }
    }
    val backInteraction = remember { MutableInteractionSource() }
    val backPressed by backInteraction.collectIsPressedAsState()
    val backScale by animateFloatAsState(
        targetValue = if (backPressed) 0.94f else 1f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMedium),
        label = "back-press",
    )
    Surface(
        color = MaterialTheme.colorScheme.surface.copy(alpha = if (hasBg) 0.90f else 1f),
        tonalElevation = 0.dp,
    ) {
        Column(Modifier.fillMaxWidth().statusBarsPadding()) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Surface(
                    onClick = onBack,
                    interactionSource = backInteraction,
                    modifier = Modifier.graphicsLayer { scaleX = backScale; scaleY = backScale },
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f),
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
                    Surface(
                        onClick = { if (!busy) onAction() },
                        shape = RoundedCornerShape(999.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.72f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    ) {
                        Text(
                            text = actionLabel,
                            color = MaterialTheme.colorScheme.primary,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        )
                    }
                } else {
                    Spacer(Modifier.width(64.dp))
                }
            }
            Box(Modifier.fillMaxWidth().height(2.5.dp)) {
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
    val tone = if (isError) PortalTone.Danger else PortalTone.Success
    val bg = tone.backgroundColor()
    val fg = tone.contentColor()
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = bg,
        border = BorderStroke(1.dp, fg.copy(alpha = 0.25f)),
    ) {
        Row(Modifier.height(IntrinsicSize.Min)) {
            Box(Modifier.width(4.dp).fillMaxHeight().background(fg.copy(alpha = 0.85f)))
            Text(
                text = text,
                color = fg,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f).padding(horizontal = 13.dp, vertical = 10.dp),
            )
        }
    }
}

internal fun portalPageTransition(forward: Boolean = true): ContentTransform {
    val dir = if (forward) 1 else -1
    val fadeInSpec = tween<Float>(durationMillis = 220, easing = FastOutSlowInEasing)
    val fadeOutSpec = tween<Float>(durationMillis = 160, easing = FastOutSlowInEasing)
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
        animationSpec = tween(durationMillis = 180, easing = FastOutSlowInEasing),
        label = "portal-fade",
        content = content,
    )
}

@Composable
internal fun <T> PortalTabContent(
    targetState: T,
    modifier: Modifier = Modifier,
    content: @Composable (T) -> Unit,
) {
    AnimatedContent(
        targetState = targetState,
        modifier = modifier,
        transitionSpec = {
            ContentTransform(
                targetContentEnter = slideInVertically(
                    animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing),
                ) { height -> (height / 14).coerceIn(14, 36) } +
                    fadeIn(animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing)),
                initialContentExit = slideOutVertically(
                    animationSpec = tween(durationMillis = 120, easing = FastOutSlowInEasing),
                ) { height -> -(height / 24).coerceIn(6, 16) } +
                    fadeOut(animationSpec = tween(durationMillis = 120, easing = FastOutSlowInEasing)),
                sizeTransform = null,
            )
        },
        label = "portal-tab-content",
    ) { state ->
        content(state)
    }
}

@Composable
internal fun <T> PortalSegmentedTabs(
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    scrollable: Boolean = false,
) {
    if (options.isEmpty()) return
    val selectedIdx = options.indexOfFirst { it.first == selected }.coerceAtLeast(0)
    val trackBg = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = if (LocalHasBackground.current) 0.88f else 1f)
    val pillBg = MaterialTheme.colorScheme.surface
    val trackBorder = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    val pillShape = RoundedCornerShape(10.dp)

    if (!scrollable) {
        Surface(
            modifier = modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            color = trackBg,
            border = trackBorder,
        ) {
            BoxWithConstraints(Modifier.fillMaxWidth().padding(4.dp)) {
                val count = options.size.coerceAtLeast(1)
                val tabWidth = maxWidth / count
                val indicatorOffset by animateDpAsState(
                    targetValue = tabWidth * selectedIdx,
                    animationSpec = spring(dampingRatio = 0.86f, stiffness = Spring.StiffnessMediumLow),
                    label = "seg-offset",
                )
                Box(
                    Modifier
                        .offset(x = indicatorOffset)
                        .width(tabWidth)
                        .height(36.dp)
                        .clip(pillShape)
                        .background(pillBg)
                        .border(BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.75f)), pillShape),
                )
                Row(Modifier.fillMaxWidth()) {
                    options.forEachIndexed { idx, (value, label) ->
                        val active = idx == selectedIdx
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(36.dp)
                                .clip(pillShape)
                                .clickable(
                                    enabled = enabled,
                                    role = Role.Tab,
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null,
                                ) { if (value != selected) onSelect(value) },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                                color = if (active) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 8.dp),
                            )
                        }
                    }
                }
            }
        }
    } else {
        val scroll = rememberScrollState()
        val bounds = remember(options.size) { mutableStateMapOf<Int, Pair<Float, Float>>() }
        val density = LocalDensity.current
        LaunchedEffect(selectedIdx, bounds[selectedIdx]) {
            val activeBounds = bounds[selectedIdx] ?: return@LaunchedEffect
            val viewWidth = scroll.viewportSize
            if (viewWidth > 0) {
                val targetScroll = (activeBounds.first + activeBounds.second / 2f - viewWidth / 2f)
                    .toInt().coerceIn(0, scroll.maxValue)
                scroll.animateScrollTo(targetScroll)
            }
        }
        Surface(
            modifier = modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            color = trackBg,
            border = trackBorder,
        ) {
            Box(
                Modifier
                    .horizontalScroll(scroll)
                    .padding(4.dp),
            ) {
                val activeBounds = bounds[selectedIdx]
                if (activeBounds != null && activeBounds.second > 0f) {
                    val targetX = with(density) { activeBounds.first.toDp() }
                    val targetW = with(density) { activeBounds.second.toDp() }
                    val animX by animateDpAsState(
                        targetValue = targetX,
                        animationSpec = spring(dampingRatio = 0.86f, stiffness = Spring.StiffnessMediumLow),
                        label = "scroll-seg-x",
                    )
                    val animW by animateDpAsState(
                        targetValue = targetW,
                        animationSpec = spring(dampingRatio = 0.86f, stiffness = Spring.StiffnessMediumLow),
                        label = "scroll-seg-w",
                    )
                    Box(
                        Modifier
                            .offset(x = animX)
                            .width(animW)
                            .height(36.dp)
                            .clip(pillShape)
                            .background(pillBg)
                            .border(BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.75f)), pillShape),
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    options.forEachIndexed { idx, (value, label) ->
                        val active = idx == selectedIdx
                        Box(
                            modifier = Modifier
                                .height(36.dp)
                                .onGloballyPositioned { coords ->
                                    val x = coords.positionInParent().x
                                    val w = coords.size.width.toFloat()
                                    if (bounds[idx]?.first != x || bounds[idx]?.second != w) {
                                        bounds[idx] = x to w
                                    }
                                }
                                .clip(pillShape)
                                .clickable(
                                    enabled = enabled,
                                    role = Role.Tab,
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null,
                                ) { if (value != selected) onSelect(value) }
                                .padding(horizontal = 13.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                                color = if (active) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun PortalMetricTile(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    accent: Boolean = false,
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = if (LocalHasBackground.current) 0.72f else 0.58f),
        border = BorderStroke(
            1.dp,
            if (accent) MaterialTheme.colorScheme.primary.copy(alpha = 0.30f) else MaterialTheme.colorScheme.outlineVariant,
        ),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = value,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = if (accent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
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
    val hasBg = LocalHasBackground.current
    val surfaceColor = MaterialTheme.colorScheme.surface.copy(alpha = if (hasBg) 0.92f else 1f)
    val border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    val colors = CardDefaults.cardColors(containerColor = surfaceColor)
    val elevation = CardDefaults.cardElevation(defaultElevation = if (hasBg) 0.dp else 0.5.dp)
    if (onClick != null) {
        val interaction = remember { MutableInteractionSource() }
        val pressed by interaction.collectIsPressedAsState()
        val scale by animateFloatAsState(
            targetValue = if (pressed) 0.985f else 1f,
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
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp), content = content)
        }
    } else {
        Card(
            modifier = modifier.fillMaxWidth(),
            shape = shape,
            colors = colors,
            border = border,
            elevation = elevation,
        ) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp), content = content)
        }
    }
}

@Composable
internal fun PortalEmptyCard(text: String) {
    PortalCard {
        Column(
            modifier = Modifier.fillMaxWidth().padding(vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier.size(40.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    PortalVectorIcon(
                        PortalIconKind.Default,
                        MaterialTheme.colorScheme.onSurfaceVariant,
                        size = 18.dp,
                    )
                }
            }
            Text(
                text,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium,
                textAlign = TextAlign.Center,
            )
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
