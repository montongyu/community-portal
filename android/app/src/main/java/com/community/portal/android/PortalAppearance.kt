package com.community.portal.android

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

internal enum class PortalDisplayMode(val label: String, val icon: PortalIconKind) {
    Light("亮色", PortalIconKind.Sun),
    Dark("暗色", PortalIconKind.Moon),
    System("跟随系统", PortalIconKind.Monitor),
}

internal data class PortalAppearance(
    val mode: PortalDisplayMode = PortalDisplayMode.System,
    val hue: Int? = null,
    val fontStyle: PortalFontStyle = PortalFontStyle.Sans,
    val backgroundPath: String = "",
    val backgroundOpacity: Int = 32,
    val elderMode: Boolean = false,
)

private val huePresets: List<Pair<Int?, String>> = listOf(
    null to "旭日橙",
    215 to "极光蓝",
    161 to "清翡绿",
    258 to "星云紫",
    348 to "珊瑚红",
    195 to "青空蓝",
    PORTAL_HUE_INK to "曜石黑",
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PortalAppearanceButtons(
    appearance: PortalAppearance,
    apply: (PortalAppearance) -> Unit,
    onPickBackground: (() -> Unit)? = null,
    onClearBackground: (() -> Unit)? = null,
    tint: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    buttonBackground: Color = Color.Transparent,
) {
    var sheetOpen by remember { mutableStateOf(false) }
    val ink = MaterialTheme.colorScheme.onSurfaceVariant

    if (buttonBackground != Color.Transparent) {
        Surface(
            onClick = { sheetOpen = true },
            shape = CircleShape,
            color = buttonBackground,
            modifier = Modifier.size(34.dp).semantics { contentDescription = "外观与调色盘" },
        ) {
            Box(contentAlignment = Alignment.Center) {
                PortalVectorIcon(PortalIconKind.Palette, tint, size = 18.dp)
            }
        }
    } else {
        IconButton(
            onClick = { sheetOpen = true },
            modifier = Modifier.semantics { contentDescription = "外观与调色盘" },
        ) {
            PortalVectorIcon(PortalIconKind.Palette, tint)
        }
    }

    if (sheetOpen) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { sheetOpen = false },
            sheetState = sheetState,
            shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
            containerColor = MaterialTheme.colorScheme.surface,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column {
                        Text("外观与主题设置", style = MaterialTheme.typography.titleLarge)
                        Text(
                            "即时切换显示模式、主题色、字体风格与背景图",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    TextButton(onClick = { sheetOpen = false }) { Text("完成") }
                }

                // 1. 显示模式
                AppearanceSectionTitle("显示模式")
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    PortalDisplayMode.entries.forEach { mode ->
                        val active = appearance.mode == mode
                        val tint = if (active) MaterialTheme.colorScheme.primary else ink
                        Surface(
                            onClick = { apply(appearance.copy(mode = mode)) },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(12.dp),
                            color = if (active) MaterialTheme.colorScheme.primaryContainer
                            else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                            border = BorderStroke(
                                if (active) 1.5.dp else 1.dp,
                                if (active) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.outlineVariant,
                            ),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                PortalVectorIcon(mode.icon, tint, size = 16.dp)
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    mode.label,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                                    color = if (active) MaterialTheme.colorScheme.onPrimaryContainer
                                    else MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }

                // 2. 主题色
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    AppearanceSectionTitle("主题色")
                    Text(
                        huePresets.firstOrNull { it.first == appearance.hue }?.second
                            ?: appearance.hue?.let { "$it°" }
                            ?: "旭日橙",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    huePresets.forEach { (presetHue, title) ->
                        val active = appearance.hue == presetHue
                        val swatchColor = when (presetHue) {
                            null -> Color(0xFFFF8A45)
                            215 -> Color(0xFF4D95FF)
                            161 -> Color(0xFF34BC8F)
                            PORTAL_HUE_INK -> Color(0xFF2F333A)
                            else -> Color.hsl(presetHue.toFloat(), 0.74f, 0.60f)
                        }
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { apply(appearance.copy(hue = presetHue)) }
                                .padding(vertical = 4.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(28.dp)
                                    .clip(CircleShape)
                                    .background(swatchColor)
                                    .border(
                                        width = if (active) 2.5.dp else 1.dp,
                                        color = if (active) MaterialTheme.colorScheme.onSurface
                                        else MaterialTheme.colorScheme.outlineVariant,
                                        shape = CircleShape,
                                    ),
                            )
                            Text(
                                title,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (active) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                            )
                        }
                    }
                }
                Slider(
                    value = (appearance.hue?.takeIf { it in 0..360 } ?: 25).toFloat(),
                    onValueChange = { apply(appearance.copy(hue = it.roundToInt())) },
                    valueRange = 0f..360f,
                    modifier = Modifier.semantics { contentDescription = "主题色" },
                    track = {
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .height(10.dp)
                                .clip(CircleShape)
                                .background(
                                    Brush.horizontalGradient(
                                        (0..360 step 60).map { Color.hsl(it.toFloat(), 0.61f, 0.56f) },
                                    ),
                                ),
                        )
                    },
                    thumb = {
                        Surface(
                            color = MaterialTheme.colorScheme.primary,
                            shape = CircleShape,
                            border = BorderStroke(2.dp, MaterialTheme.colorScheme.surface),
                            modifier = Modifier.size(20.dp),
                        ) {}
                    },
                )

                // 3. 字体风格
                AppearanceSectionTitle("字体风格")
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    PortalFontStyle.entries.forEach { font ->
                        val active = appearance.fontStyle == font
                        Surface(
                            onClick = { apply(appearance.copy(fontStyle = font)) },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(12.dp),
                            color = if (active) MaterialTheme.colorScheme.primaryContainer
                            else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                            border = BorderStroke(
                                if (active) 1.5.dp else 1.dp,
                                if (active) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.outlineVariant,
                            ),
                        ) {
                            Box(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 10.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    font.label,
                                    fontFamily = font.family,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                                    color = if (active) MaterialTheme.colorScheme.onPrimaryContainer
                                    else MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }

                // 3.5 长辈大字关怀模式
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        AppearanceSectionTitle("长辈大字模式")
                        Text(
                            "整体放大文字与按钮热区，更方便长辈阅读与点击",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Switch(
                        checked = appearance.elderMode,
                        onCheckedChange = { apply(appearance.copy(elderMode = it)) },
                    )
                }

                // 4. 自定义背景
                if (onPickBackground != null) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    AppearanceSectionTitle("自定义背景")
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedButton(
                            onClick = { onPickBackground() },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1f),
                        ) {
                            PortalVectorIcon(PortalIconKind.Image, MaterialTheme.colorScheme.primary, size = 16.dp)
                            Spacer(Modifier.width(6.dp))
                            Text(if (appearance.backgroundPath.isBlank()) "选择背景图" else "更换背景图")
                        }
                        if (appearance.backgroundPath.isNotBlank() && onClearBackground != null) {
                            OutlinedButton(
                                onClick = { onClearBackground() },
                                shape = RoundedCornerShape(12.dp),
                            ) {
                                Text("清除背景")
                            }
                        }
                    }
                    if (appearance.backgroundPath.isNotBlank()) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text("背景清晰度", style = MaterialTheme.typography.bodySmall)
                            Text("${appearance.backgroundOpacity}%", style = MaterialTheme.typography.labelMedium)
                        }
                        Slider(
                            value = appearance.backgroundOpacity.toFloat().coerceIn(15f, 75f),
                            onValueChange = {
                                apply(appearance.copy(backgroundOpacity = it.roundToInt().coerceIn(15, 75)))
                            },
                            valueRange = 15f..75f,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AppearanceSectionTitle(title: String) {
    Text(
        title,
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurface,
    )
}
