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

internal const val PORTAL_HUE_INK = 400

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
            val scheme = if (dark) {
                base.copy(
                    primary = Color(0xFFFFA266),
                    onPrimary = Color(0xFF2A1405),
                    primaryContainer = Color(0xFF3A2414),
                    onPrimaryContainer = Color(0xFFFFDCC4),
                )
            } else {
                base.copy(
                    primary = Color(0xFFF57A2E),
                    onPrimary = Color.White,
                    primaryContainer = Color(0xFFFFF3EA),
                    onPrimaryContainer = Color(0xFFB4561C),
                    background = Color(0xFFF8F6F3),
                    surfaceVariant = Color(0xFFF3EFEA),
                    outlineVariant = Color(0xFFECE6DF),
                )
            }
            val brand = if (dark) {
                PortalBrandColors(
                    start = Color(0xFFB85A22),
                    end = Color(0xFFD97A3A),
                    deep = Color(0xFF8F4416),
                    softBg = Color(0x24FFA266),
                    softBorder = Color(0x47FFA266),
                )
            } else {
                PortalBrandColors(
                    start = Color(0xFFFF8A45),
                    end = Color(0xFFFFAD70),
                    deep = Color(0xFFEC7330),
                    softBg = Color(0x14F57A2E),
                    softBorder = Color(0x2EF57A2E),
                )
            }
            scheme to brand
        }
        215 -> {
            val scheme = if (dark) {
                base.copy(
                    primary = Color(0xFF86B9FF),
                    onPrimary = Color(0xFF0A1A33),
                    primaryContainer = Color(0xFF1A2C4A),
                    onPrimaryContainer = Color(0xFFDCEAFE),
                )
            } else {
                base.copy(
                    primary = Color(0xFF3B87F5),
                    onPrimary = Color.White,
                    primaryContainer = Color(0xFFEEF5FF),
                    onPrimaryContainer = Color(0xFF1F62C9),
                    background = Color(0xFFF5F7FB),
                    surfaceVariant = Color(0xFFEEF2F8),
                    outlineVariant = Color(0xFFE3E9F2),
                )
            }
            val brand = if (dark) {
                PortalBrandColors(
                    start = Color(0xFF2160B5),
                    end = Color(0xFF3D80D6),
                    deep = Color(0xFF184A8C),
                    softBg = Color(0x2486B9FF),
                    softBorder = Color(0x4786B9FF),
                )
            } else {
                PortalBrandColors(
                    start = Color(0xFF4D95FF),
                    end = Color(0xFF7DB5FF),
                    deep = Color(0xFF2F79EA),
                    softBg = Color(0x143B87F5),
                    softBorder = Color(0x2E3B87F5),
                )
            }
            scheme to brand
        }
        161 -> {
            val scheme = if (dark) {
                base.copy(
                    primary = Color(0xFF66DDB2),
                    onPrimary = Color(0xFF06291D),
                    primaryContainer = Color(0xFF143A2D),
                    onPrimaryContainer = Color(0xFFD1FAE5),
                )
            } else {
                base.copy(
                    primary = Color(0xFF1EA67A),
                    onPrimary = Color.White,
                    primaryContainer = Color(0xFFEAF8F2),
                    onPrimaryContainer = Color(0xFF11795A),
                    background = Color(0xFFF4F8F6),
                    surfaceVariant = Color(0xFFEDF3F0),
                    outlineVariant = Color(0xFFE1EAE6),
                )
            }
            val brand = if (dark) {
                PortalBrandColors(
                    start = Color(0xFF158262),
                    end = Color(0xFF26A47E),
                    deep = Color(0xFF0E644B),
                    softBg = Color(0x2466DDB2),
                    softBorder = Color(0x4766DDB2),
                )
            } else {
                PortalBrandColors(
                    start = Color(0xFF34BC8F),
                    end = Color(0xFF63D1AC),
                    deep = Color(0xFF1C9C72),
                    softBg = Color(0x141EA67A),
                    softBorder = Color(0x2E1EA67A),
                )
            }
            scheme to brand
        }
        PORTAL_HUE_INK -> {
            val scheme = if (dark) {
                base.copy(
                    primary = Color(0xFFE4E6EA),
                    onPrimary = Color(0xFF15171B),
                    primaryContainer = Color(0xFF2B2E34),
                    onPrimaryContainer = Color(0xFFF3F4F6),
                    background = Color(0xFF0E0F12),
                    surface = Color(0xFF17191D),
                    surfaceVariant = Color(0xFF202329),
                    outlineVariant = Color(0xFF2A2D33),
                )
            } else {
                base.copy(
                    primary = Color(0xFF2F333A),
                    onPrimary = Color.White,
                    primaryContainer = Color(0xFFEEEFF1),
                    onPrimaryContainer = Color(0xFF1F2227),
                    background = Color(0xFFF6F6F7),
                    surfaceVariant = Color(0xFFF0F0F2),
                    outlineVariant = Color(0xFFE5E6E9),
                )
            }
            val brand = if (dark) {
                PortalBrandColors(
                    start = Color(0xFF2A2D33),
                    end = Color(0xFF3E434C),
                    deep = Color(0xFF1A1C20),
                    softBg = Color(0x24E4E6EA),
                    softBorder = Color(0x47E4E6EA),
                )
            } else {
                PortalBrandColors(
                    start = Color(0xFF3A3F47),
                    end = Color(0xFF5B616C),
                    deep = Color(0xFF23262B),
                    softBg = Color(0x142F333A),
                    softBorder = Color(0x2E2F333A),
                )
            }
            scheme to brand
        }
        else -> {
            val angle = hue.toFloat()
            val lightL = if (hue in 45..175) 0.44f else 0.54f
            val scheme = if (dark) {
                base.copy(
                    primary = Color.hsl(angle, 0.78f, 0.72f),
                    onPrimary = Color(0xFF0A1018),
                    primaryContainer = Color.hsl(angle, 0.36f, 0.21f),
                    onPrimaryContainer = Color.hsl(angle, 0.78f, 0.89f),
                )
            } else {
                base.copy(
                    primary = Color.hsl(angle, 0.70f, lightL),
                    onPrimary = Color.White,
                    primaryContainer = Color.hsl(angle, 0.70f, 0.955f),
                    onPrimaryContainer = Color.hsl(angle, 0.62f, 0.30f),
                    background = Color.hsl(angle, 0.16f, 0.970f),
                    surface = Color.White,
                    surfaceVariant = Color.hsl(angle, 0.14f, 0.948f),
                    outlineVariant = Color.hsl(angle, 0.12f, 0.910f),
                )
            }
            val brandStart = if (dark) {
                Color.hsl(angle, 0.52f, 0.40f)
            } else {
                Color.hsl(angle, 0.74f, (lightL + 0.08f).coerceAtMost(0.66f))
            }
            val brandEnd = if (dark) {
                Color.hsl((angle + 16f) % 360f, 0.56f, 0.50f)
            } else {
                Color.hsl((angle + 16f) % 360f, 0.78f, (lightL + 0.18f).coerceAtMost(0.74f))
            }
            val brandDeep = if (dark) {
                Color.hsl(angle, 0.54f, 0.30f)
            } else {
                Color.hsl(angle, 0.72f, (lightL - 0.04f).coerceAtLeast(0.30f))
            }
            val brand = PortalBrandColors(
                start = brandStart,
                end = brandEnd,
                deep = brandDeep,
                softBg = scheme.primary.copy(alpha = if (dark) 0.14f else 0.08f),
                softBorder = scheme.primary.copy(alpha = if (dark) 0.28f else 0.18f),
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
