package com.community.portal.android

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

@Composable
internal fun ChoiceMenu(label: String, selected: String, choices: List<Pair<String, String>>,
    enabled: Boolean, modifier: Modifier = Modifier, change: (String) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    var triggerWidth by remember { mutableIntStateOf(0) }
    val density = LocalDensity.current
    val active = enabled && choices.isNotEmpty()
    val showMenu = expanded && active
    val current = choices.indexOfFirst { it.first == selected }
    val scroll = rememberScrollState()
    val rowHeight = with(density) { 48.dp.roundToPx() }
    LaunchedEffect(showMenu, current, rowHeight) {
        if (showMenu) scroll.scrollTo(((current - 2).coerceAtLeast(0)) * rowHeight)
        if (!active) expanded = false
    }

    Box(modifier.fillMaxWidth()) {
        val rotation by animateFloatAsState(if (showMenu) 180f else 0f, tween(180), label = "选择箭头")
        PortalSelectTrigger(label, choices.getOrNull(current)?.second, active, showMenu,
            onClick = { expanded = true },
            modifier = Modifier.onSizeChanged { triggerWidth = it.width }.semantics {
                role = Role.DropdownList
                stateDescription = if (showMenu) "已展开" else "已收起"
            },
        ) { ink -> PortalChevron(ink, Modifier.rotate(rotation)) }
        PortalSelectMenu(
            expanded = showMenu,
            onDismissRequest = { expanded = false },
            modifier = Modifier.width(with(density) { triggerWidth.toDp() }).heightIn(max = 272.dp),
            scrollState = scroll,
        ) {
            choices.forEach { (value, title) ->
                PortalSelectOption(title, selected = value == selected, onClick = {
                    expanded = false
                    change(value)
                })
            }
        }
    }
}

@Composable
internal fun PortalSelectTrigger(label: String, value: String?, enabled: Boolean, expanded: Boolean,
    onClick: () -> Unit, modifier: Modifier = Modifier, placeholder: String = "请选择",
    icon: @Composable (Color) -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val colors = MaterialTheme.colorScheme
    val active = enabled && (expanded || focused)
    val border by animateColorAsState(if (active) colors.primary else colors.outlineVariant, tween(160), label = "选择边框")
    val fill by animateColorAsState(
        when {
            !enabled -> colors.surfaceVariant.copy(alpha = 0.45f)
            expanded -> colors.primaryContainer.copy(alpha = 0.4f)
            else -> colors.surface
        },
        tween(160),
        label = "选择背景",
    )
    val labelColor = if (active) colors.primary else colors.onSurfaceVariant
    Surface(onClick = onClick, enabled = enabled, modifier = modifier.fillMaxWidth(),
        interactionSource = interaction, color = fill, shape = MaterialTheme.shapes.medium,
        border = BorderStroke(if (active) 1.5.dp else 1.dp, border)) {
        Row(Modifier.heightIn(min = 60.dp).padding(horizontal = 14.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(label, style = MaterialTheme.typography.labelSmall, color = labelColor,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(value ?: placeholder,
                    style = MaterialTheme.typography.bodyLarge,
                    color = when {
                        !enabled -> colors.onSurfaceVariant.copy(alpha = 0.7f)
                        value != null -> colors.onSurface
                        else -> colors.onSurfaceVariant
                    },
                    fontWeight = if (value != null) FontWeight.Medium else FontWeight.Normal,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            icon(labelColor)
        }
    }
}

@Composable
internal fun PortalSelectMenu(expanded: Boolean, onDismissRequest: () -> Unit, modifier: Modifier = Modifier,
    scrollState: ScrollState = rememberScrollState(),
    content: @Composable ColumnScope.() -> Unit) {
    val colors = MaterialTheme.colorScheme
    DropdownMenu(expanded = expanded, onDismissRequest = onDismissRequest, modifier = modifier,
        scrollState = scrollState, shape = MaterialTheme.shapes.medium, containerColor = colors.surface,
        tonalElevation = 0.dp, shadowElevation = 6.dp, border = BorderStroke(1.dp, colors.outlineVariant),
        content = content)
}

@Composable
internal fun PortalSelectOption(title: String, selected: Boolean, onClick: () -> Unit,
    icon: (@Composable () -> Unit)? = null) {
    val colors = MaterialTheme.colorScheme
    val ink = if (selected) colors.onPrimaryContainer else colors.onSurface
    val shape = RoundedCornerShape(10.dp)
    DropdownMenuItem(
        text = { Text(title, color = ink, style = MaterialTheme.typography.bodyMedium,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1, overflow = TextOverflow.Ellipsis) },
        onClick = onClick,
        modifier = Modifier.padding(horizontal = 6.dp).clip(shape)
            .background(if (selected) colors.primaryContainer else Color.Transparent)
            .semantics { this.selected = selected },
        contentPadding = PaddingValues(horizontal = 10.dp),
        leadingIcon = icon,
        trailingIcon = { if (selected) Text("✓", color = ink, style = MaterialTheme.typography.labelLarge) },
    )
}

@Composable
private fun PortalChevron(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier.size(18.dp)) {
        val y = size.height * 0.42f
        val center = Offset(size.width * 0.5f, size.height * 0.62f)
        val width = 1.7.dp.toPx()
        drawLine(color, Offset(size.width * 0.27f, y), center, width, StrokeCap.Round)
        drawLine(color, center, Offset(size.width * 0.73f, y), width, StrokeCap.Round)
    }
}
