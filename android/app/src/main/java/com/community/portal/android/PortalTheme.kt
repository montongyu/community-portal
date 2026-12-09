package com.community.portal.android

import android.app.Activity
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
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import kotlinx.coroutines.delay

internal enum class PortalFontStyle(val label: String, val family: FontFamily) {
    Sans("默认现代", FontFamily.SansSerif),
    Serif("优雅衬线", FontFamily.Serif),
    Mono("科技等宽", FontFamily.Monospace),
}

internal data class PortalBrandColors(
    val start: Color,
    val end: Color,
    val deep: Color,
    val softBg: Color,
    val softBorder: Color,
)

internal val LocalPortalDark = compositionLocalOf { false }
internal val LocalHasBackground = compositionLocalOf { false }
internal val LocalElderMode = compositionLocalOf { false }
internal val LocalPortalBrandColors = compositionLocalOf {
    PortalBrandColors(
        start = Color(0xFFFF6A00),
        end = Color(0xFFFF8C24),
        deep = Color(0xFFE55A00),
        softBg = Color(0x1AFF6A00),
        softBorder = Color(0x38FF6A00),
    )
}

@Composable
internal fun portalBrandBrush(): Brush {
    val brand = LocalPortalBrandColors.current
    return Brush.linearGradient(listOf(brand.start, brand.end))
}

@Composable
internal fun PortalStatusBarStyle(lightIcons: Boolean) {
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            runCatching {
                val window = (view.context as? Activity)?.window ?: return@runCatching
                WindowCompat.getInsetsController(window, view).isAppearanceLightStatusBars = !lightIcons
            }
        }
    }
}

private val PortalColors = lightColorScheme(
    primary = Color(0xFFFF6A00),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFFFF1E6),
    onPrimaryContainer = Color(0xFFC24A00),
    secondary = Color(0xFF1677FF),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFEBF3FF),
    onSecondaryContainer = Color(0xFF0958D9),
    background = Color(0xFFF5F6F8),
    onBackground = Color(0xFF111827),
    surface = Color.White,
    onSurface = Color(0xFF111827),
    surfaceVariant = Color(0xFFF1F3F6),
    onSurfaceVariant = Color(0xFF6B7280),
    outline = Color(0xFFD1D5DB),
    outlineVariant = Color(0xFFE9ECF0),
    error = Color(0xFFDC2626),
    onError = Color.White,
    errorContainer = Color(0xFFFEF2F2),
    onErrorContainer = Color(0xFF991B1B),
)

private val PortalDarkColors = darkColorScheme(
    primary = Color(0xFFFF8C38),
    onPrimary = Color.White,
    primaryContainer = Color(0xFF331D0F),
    onPrimaryContainer = Color(0xFFFFD8B8),
    secondary = Color(0xFF60A5FA),
    onSecondary = Color(0xFF0A192F),
    secondaryContainer = Color(0xFF172554),
    onSecondaryContainer = Color(0xFFDBEAFE),
    background = Color(0xFF0F141C),
    onBackground = Color(0xFFF3F4F6),
    surface = Color(0xFF18202C),
    onSurface = Color(0xFFF3F4F6),
    surfaceVariant = Color(0xFF212B3A),
    onSurfaceVariant = Color(0xFF94A3B8),
    outline = Color(0xFF334155),
    outlineVariant = Color(0xFF253042),
    error = Color(0xFFF87171),
    errorContainer = Color(0xFF3F1A1A),
    onErrorContainer = Color(0xFFFECACA),
)

private val PortalShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(20.dp),
)

private fun portalTypography(family: FontFamily, scale: Float = 1f) = Typography(
    headlineMedium = TextStyle(fontFamily = family, fontSize = (22f * scale).sp, lineHeight = (30f * scale).sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.2).sp),
    headlineSmall = TextStyle(fontFamily = family, fontSize = (19f * scale).sp, lineHeight = (26f * scale).sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.1).sp),
    titleLarge = TextStyle(fontFamily = family, fontSize = (17f * scale).sp, lineHeight = (24f * scale).sp, fontWeight = FontWeight.Bold),
    titleMedium = TextStyle(fontFamily = family, fontSize = (15.5f * scale).sp, lineHeight = (22f * scale).sp, fontWeight = FontWeight.SemiBold),
    titleSmall = TextStyle(fontFamily = family, fontSize = (14f * scale).sp, lineHeight = (20f * scale).sp, fontWeight = FontWeight.SemiBold),
    bodyLarge = TextStyle(fontFamily = family, fontSize = (15f * scale).sp, lineHeight = (23f * scale).sp, fontWeight = FontWeight.Normal),
    bodyMedium = TextStyle(fontFamily = family, fontSize = (13.5f * scale).sp, lineHeight = (21f * scale).sp, fontWeight = FontWeight.Normal),
    bodySmall = TextStyle(fontFamily = family, fontSize = (12f * scale).sp, lineHeight = (17f * scale).sp, fontWeight = FontWeight.Normal),
    labelLarge = TextStyle(fontFamily = family, fontSize = (13.5f * scale).sp, lineHeight = (18f * scale).sp, fontWeight = FontWeight.Medium),
    labelMedium = TextStyle(fontFamily = family, fontSize = (12f * scale).sp, lineHeight = (16f * scale).sp, fontWeight = FontWeight.Medium),
    labelSmall = TextStyle(fontFamily = family, fontSize = (11f * scale).sp, lineHeight = (14f * scale).sp, fontWeight = FontWeight.Medium),
)

@Composable
internal fun PortalTheme(
    dark: Boolean,
    hue: Int?,
    fontStyle: PortalFontStyle = PortalFontStyle.Sans,
    hasBackground: Boolean = false,
    elderMode: Boolean = false,
    content: @Composable () -> Unit,
) {
    val base = if (dark) PortalDarkColors else PortalColors
    val (colors, brandColors) = when (hue) {
        null -> {
            val brand = if (dark) {
                PortalBrandColors(
                    start = Color(0xFFD95800),
                    end = Color(0xFFFF7A1A),
                    deep = Color(0xFFB84500),
                    softBg = Color(0x28FF8C38),
                    softBorder = Color(0x52FF8C38),
                )
            } else {
                PortalBrandColors(
                    start = Color(0xFFFF6A00),
                    end = Color(0xFFFF8C24),
                    deep = Color(0xFFE55A00),
                    softBg = Color(0x1AFF6A00),
                    softBorder = Color(0x38FF6A00),
                )
            }
            base to brand
        }
        215 -> {
            val scheme = if (dark) {
                base.copy(
                    primary = Color(0xFF60A5FA),
                    onPrimary = Color(0xFF081A33),
                    primaryContainer = Color(0xFF15294A),
                    onPrimaryContainer = Color(0xFFDBEAFE),
                )
            } else {
                base.copy(
                    primary = Color(0xFF1677FF),
                    onPrimary = Color.White,
                    primaryContainer = Color(0xFFEBF3FF),
                    onPrimaryContainer = Color(0xFF0958D9),
                    background = Color(0xFFF4F6FA),
                    surfaceVariant = Color(0xFFEDF1F7),
                )
            }
            val brand = if (dark) {
                PortalBrandColors(
                    start = Color(0xFF0E56C4),
                    end = Color(0xFF2979FF),
                    deep = Color(0xFF093E94),
                    softBg = Color(0x2660A5FA),
                    softBorder = Color(0x4D60A5FA),
                )
            } else {
                PortalBrandColors(
                    start = Color(0xFF1677FF),
                    end = Color(0xFF389BFF),
                    deep = Color(0xFF0958D9),
                    softBg = Color(0x1A1677FF),
                    softBorder = Color(0x381677FF),
                )
            }
            scheme to brand
        }
        161 -> {
            val scheme = if (dark) {
                base.copy(
                    primary = Color(0xFF34D399),
                    onPrimary = Color(0xFF06291D),
                    primaryContainer = Color(0xFF103528),
                    onPrimaryContainer = Color(0xFFD1FAE5),
                )
            } else {
                base.copy(
                    primary = Color(0xFF07A876),
                    onPrimary = Color.White,
                    primaryContainer = Color(0xFFE7F8F2),
                    onPrimaryContainer = Color(0xFF047854),
                    background = Color(0xFFF3F6F5),
                    surfaceVariant = Color(0xFFECF2F0),
                )
            }
            val brand = if (dark) {
                PortalBrandColors(
                    start = Color(0xFF057D58),
                    end = Color(0xFF10A87A),
                    deep = Color(0xFF045E42),
                    softBg = Color(0x2634D399),
                    softBorder = Color(0x4D34D399),
                )
            } else {
                PortalBrandColors(
                    start = Color(0xFF07A876),
                    end = Color(0xFF14BD8B),
                    deep = Color(0xFF05855D),
                    softBg = Color(0x1A07A876),
                    softBorder = Color(0x3807A876),
                )
            }
            scheme to brand
        }
        else -> {
            val angle = hue.toFloat()
            val lightL = if (hue in 45..175) 0.40f else 0.48f
            val scheme = if (dark) {
                base.copy(
                    primary = Color.hsl(angle, 0.84f, 0.66f),
                    onPrimary = Color(0xFF0A1018),
                    primaryContainer = Color.hsl(angle, 0.42f, 0.20f),
                    onPrimaryContainer = Color.hsl(angle, 0.82f, 0.88f),
                )
            } else {
                base.copy(
                    primary = Color.hsl(angle, 0.86f, lightL),
                    onPrimary = Color.White,
                    primaryContainer = Color.hsl(angle, 0.78f, 0.94f),
                    onPrimaryContainer = Color.hsl(angle, 0.78f, 0.26f),
                    background = Color.hsl(angle, 0.14f, 0.968f),
                    surface = Color.White,
                    surfaceVariant = Color.hsl(angle, 0.14f, 0.945f),
                    outlineVariant = Color.hsl(angle, 0.12f, 0.905f),
                )
            }
            val brandStart = if (dark) Color.hsl(angle, 0.74f, 0.38f) else Color.hsl(angle, 0.86f, lightL)
            val brandEnd = if (dark) Color.hsl((angle + 16f) % 360f, 0.78f, 0.48f) else Color.hsl((angle + 16f) % 360f, 0.88f, (lightL + 0.08f).coerceAtMost(0.62f))
            val brandDeep = if (dark) Color.hsl(angle, 0.76f, 0.28f) else Color.hsl(angle, 0.88f, (lightL - 0.08f).coerceAtLeast(0.28f))
            val brand = PortalBrandColors(
                start = brandStart,
                end = brandEnd,
                deep = brandDeep,
                softBg = scheme.primary.copy(alpha = if (dark) 0.16f else 0.10f),
                softBorder = scheme.primary.copy(alpha = if (dark) 0.32f else 0.22f),
            )
            scheme to brand
        }
    }
    CompositionLocalProvider(
        LocalPortalDark provides dark,
        LocalHasBackground provides hasBackground,
        LocalElderMode provides elderMode,
        LocalPortalBrandColors provides brandColors,
    ) {
        MaterialTheme(
            colorScheme = colors,
            typography = portalTypography(fontStyle.family, if (elderMode) 1.24f else 1f),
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
    Primary(Color(0xFFF1F1EF), Color(0xFF27272A), Color(0xFF27272A), Color(0xFFE4E4E7)),
    Success(Color(0xFFECFDF5), Color(0xFF166534), Color(0xFF132D21), Color(0xFF6EE7B7)),
    Warning(Color(0xFFFFFBEB), Color(0xFF9A5B13), Color(0xFF2D2212), Color(0xFFFCD34D)),
    Danger(Color(0xFFFEF2F2), Color(0xFFB91C1C), Color(0xFF36191A), Color(0xFFFCA5A5)),
    Neutral(Color(0xFFF4F4F5), Color(0xFF52525B), Color(0xFF232327), Color(0xFFA1A1AA));

    @Composable
    fun backgroundColor(): Color = if (LocalPortalDark.current) darkBackground else background

    @Composable
    fun contentColor(): Color = if (LocalPortalDark.current) darkContent else content
}

@Composable
internal fun StatusPill(text: String, tone: PortalTone, modifier: Modifier = Modifier) {
    val bg = tone.backgroundColor()
    val fg = tone.contentColor()
    val dark = LocalPortalDark.current
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(999.dp),
        color = bg,
        border = if (dark) BorderStroke(0.5.dp, fg.copy(alpha = 0.22f)) else null,
    ) {
        Text(
            text = text,
            color = fg,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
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
    val ink = MaterialTheme.colorScheme.onSurface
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
        targetValue = if (backPressed) 0.96f else 1f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMedium),
        label = "back-press",
    )
    Surface(
        color = MaterialTheme.colorScheme.surface.copy(alpha = if (hasBg) 0.94f else 1f),
        tonalElevation = 0.dp,
    ) {
        Column(Modifier.fillMaxWidth().statusBarsPadding()) {
            Row(
                modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp).padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(modifier = Modifier.widthIn(min = 68.dp), contentAlignment = Alignment.CenterStart) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable(
                                interactionSource = backInteraction,
                                indication = null,
                                onClick = onBack,
                            )
                            .graphicsLayer {
                                scaleX = backScale
                                scaleY = backScale
                                alpha = if (backPressed) 0.55f else 1f
                            }
                            .padding(horizontal = 4.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Canvas(Modifier.size(14.dp)) {
                            val stroke = Stroke(width = 1.9.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                            val midY = size.height / 2f
                            drawLine(ink, Offset(size.width * 0.65f, size.height * 0.22f), Offset(size.width * 0.25f, midY), strokeWidth = stroke.width, cap = StrokeCap.Round)
                            drawLine(ink, Offset(size.width * 0.65f, size.height * 0.78f), Offset(size.width * 0.25f, midY), strokeWidth = stroke.width, cap = StrokeCap.Round)
                        }
                        Text(
                            text = backLabel.ifBlank { "返回" },
                            color = ink,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Medium,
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
                Box(modifier = Modifier.widthIn(min = 68.dp), contentAlignment = Alignment.CenterEnd) {
                    if (actionLabel != null && onAction != null) {
                        Surface(
                            onClick = onAction,
                            enabled = !busy,
                            shape = RoundedCornerShape(999.dp),
                            color = MaterialTheme.colorScheme.primaryContainer,
                        ) {
                            Text(
                                text = actionLabel,
                                color = MaterialTheme.colorScheme.primary,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                modifier = Modifier.padding(horizontal = 11.dp, vertical = 5.dp),
                            )
                        }
                    }
                }
            }
            if (showProgress) {
                Box(Modifier.fillMaxWidth().height(2.dp)) {
                    LinearProgressIndicator(Modifier.fillMaxSize())
                }
            } else {
                HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant)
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
        shape = RoundedCornerShape(10.dp),
        color = bg,
        border = BorderStroke(0.75.dp, fg.copy(alpha = 0.16f)),
    ) {
        Text(
            text = text,
            color = fg,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 13.dp, vertical = 10.dp),
        )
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
    val dark = LocalPortalDark.current
    val trackBg = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = if (LocalHasBackground.current) 0.88f else 0.92f)
    val pillBg = MaterialTheme.colorScheme.surface
    val trackBorder = if (dark) BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant) else null
    val pillShape = RoundedCornerShape(11.dp)

    if (!scrollable) {
        Surface(
            modifier = modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            color = trackBg,
            border = trackBorder,
        ) {
            BoxWithConstraints(Modifier.fillMaxWidth().padding(3.dp)) {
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
                        .height(34.dp)
                        .shadow(if (dark) 0.dp else 1.5.dp, pillShape)
                        .clip(pillShape)
                        .background(pillBg),
                )
                Row(Modifier.fillMaxWidth()) {
                    options.forEachIndexed { idx, (value, label) ->
                        val active = idx == selectedIdx
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(34.dp)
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
                                color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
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
            shape = RoundedCornerShape(14.dp),
            color = trackBg,
            border = trackBorder,
        ) {
            Box(
                Modifier
                    .horizontalScroll(scroll)
                    .padding(3.dp),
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
                            .height(34.dp)
                            .shadow(if (dark) 0.dp else 1.5.dp, pillShape)
                            .clip(pillShape)
                            .background(pillBg),
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    options.forEachIndexed { idx, (value, label) ->
                        val active = idx == selectedIdx
                        Box(
                            modifier = Modifier
                                .height(34.dp)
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
                                color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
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
        shape = RoundedCornerShape(14.dp),
        color = if (accent) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = if (LocalHasBackground.current) 0.86f else 0.72f)
        } else {
            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = if (LocalHasBackground.current) 0.78f else 0.60f)
        },
        border = if (LocalPortalDark.current) {
            BorderStroke(
                0.5.dp,
                if (accent) MaterialTheme.colorScheme.primary.copy(alpha = 0.28f) else MaterialTheme.colorScheme.outlineVariant,
            )
        } else null,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp),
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
                style = MaterialTheme.typography.titleLarge.copy(fontFeatureSettings = "tnum"),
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
    val shape = RoundedCornerShape(18.dp)
    val dark = LocalPortalDark.current
    val hasBg = LocalHasBackground.current
    val surfaceColor = MaterialTheme.colorScheme.surface.copy(alpha = if (hasBg) 0.92f else 1f)
    val border = BorderStroke(
        0.6.dp,
        MaterialTheme.colorScheme.outlineVariant.copy(alpha = if (dark || hasBg) 0.95f else 0.75f),
    )
    val colors = CardDefaults.cardColors(containerColor = surfaceColor)
    val elevation = CardDefaults.cardElevation(defaultElevation = if (dark || hasBg) 0.dp else 1.5.dp)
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
internal fun PortalSectionAccentHeader(
    title: String,
    modifier: Modifier = Modifier,
    accentColor: Color = MaterialTheme.colorScheme.primary,
    badge: String? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    val brand = LocalPortalBrandColors.current
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                modifier = Modifier
                    .width(3.5.dp)
                    .height(15.dp)
                    .clip(CircleShape)
                    .background(accentColor),
            )
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!badge.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = brand.softBg,
                    border = BorderStroke(0.75.dp, brand.softBorder),
                ) {
                    Text(
                        text = badge,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                    )
                }
            }
        }
        if (trailing != null) {
            Spacer(Modifier.width(8.dp))
            trailing()
        }
    }
}

@Composable
internal fun PortalHeroBannerCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = RoundedCornerShape(20.dp)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .shadow(if (LocalPortalDark.current) 0.dp else 4.dp, shape)
            .clip(shape)
            .background(portalBrandBrush())
            .padding(16.dp),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            content = content,
        )
    }
}

@Composable
internal fun PortalHeroMetricTile(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        color = Color.White.copy(alpha = 0.16f),
        border = BorderStroke(0.6.dp, Color.White.copy(alpha = 0.20f)),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 9.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = Color.White.copy(alpha = 0.84f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = value,
                style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
                fontWeight = FontWeight.Bold,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
internal fun PortalEmptyCard(text: String) {
    PortalCard {
        Box(
            modifier = Modifier.fillMaxWidth().padding(vertical = 22.dp, horizontal = 12.dp),
            contentAlignment = Alignment.Center,
        ) {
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
