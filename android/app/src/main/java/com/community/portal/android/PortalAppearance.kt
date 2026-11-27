package com.community.portal.android

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

internal enum class PortalDisplayMode(val label: String, val icon: PortalIconKind) {
    Light("亮色", PortalIconKind.Sun),
    Dark("暗色", PortalIconKind.Moon),
    System("跟随系统", PortalIconKind.Monitor),
}

internal data class PortalAppearance(val mode: PortalDisplayMode = PortalDisplayMode.System, val hue: Int? = null)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PortalAppearanceButtons(appearance: PortalAppearance, apply: (PortalAppearance) -> Unit) {
    var paletteOpen by remember { mutableStateOf(false) }
    var modeOpen by remember { mutableStateOf(false) }
    val ink = MaterialTheme.colorScheme.onSurfaceVariant

    Box {
        IconButton(onClick = { paletteOpen = true },
            modifier = Modifier.semantics { contentDescription = "调色盘" }) {
            PortalVectorIcon(PortalIconKind.Palette, ink)
        }
        DropdownMenu(expanded = paletteOpen, onDismissRequest = { paletteOpen = false },
            modifier = Modifier.widthIn(max = 280.dp)) {
            Column(Modifier.width(270.dp).padding(horizontal = 14.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("调色盘", style = MaterialTheme.typography.titleMedium)
                Row(verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("主题色", Modifier.weight(1f))
                    Box(Modifier.size(18.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary))
                    Text(appearance.hue?.let { "$it°" } ?: "默认")
                }
                Slider(
                    value = (appearance.hue ?: 220).toFloat(),
                    onValueChange = { apply(appearance.copy(hue = it.roundToInt())) },
                    valueRange = 0f..360f,
                    modifier = Modifier.semantics { contentDescription = "主题色" },
                    track = {
                        Box(Modifier.fillMaxWidth().height(10.dp).clip(CircleShape).background(
                            Brush.horizontalGradient((0..360 step 60).map { Color.hsl(it.toFloat(), 0.61f, 0.61f) }),
                        ))
                    },
                    thumb = {
                        Surface(color = MaterialTheme.colorScheme.primary, shape = CircleShape,
                            border = BorderStroke(2.dp, MaterialTheme.colorScheme.surface),
                            modifier = Modifier.size(20.dp)) {}
                    },
                )
                TextButton(onClick = { apply(appearance.copy(hue = null)) }) { Text("恢复默认色") }
            }
        }
    }
    Box {
        IconButton(onClick = { modeOpen = true },
            modifier = Modifier.semantics { contentDescription = "显示模式" }) {
            PortalVectorIcon(appearance.mode.icon, ink)
        }
        DropdownMenu(expanded = modeOpen, onDismissRequest = { modeOpen = false }) {
            PortalDisplayMode.entries.forEach { mode ->
                DropdownMenuItem(
                    text = { Text(mode.label) },
                    onClick = { apply(appearance.copy(mode = mode)); modeOpen = false },
                    leadingIcon = { PortalVectorIcon(mode.icon, ink) },
                    trailingIcon = if (appearance.mode == mode) {{ Text("✓") }} else null,
                )
            }
        }
    }
}
