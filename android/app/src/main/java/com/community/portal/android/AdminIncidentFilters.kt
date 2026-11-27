package com.community.portal.android

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import org.json.JSONObject

internal data class AdminIncidentFilter(
    val source: String = "",
    val severity: String = "",
    val from: String = "",
    val through: String = "",
    val handler: String = "",
    val status: String = "",
) {
    private fun parameters() = listOf(
        "source" to source, "severity" to severity, "from" to from, "through" to through,
        "handlerId" to handler, "status" to status,
    ).filter { it.second.isNotBlank() }

    val count: Int get() = parameters().size
    val datesInOrder: Boolean get() = from.isEmpty() || through.isEmpty() || from <= through

    fun path(): String {
        val query = parameters().joinToString("&") { (key, value) -> "$key=$value" }
        return if (query.isBlank()) "/admin/incidents" else "/admin/incidents?$query"
    }
}

@Composable
internal fun AdminIncidentFilters(
    options: JSONObject,
    draft: AdminIncidentFilter,
    applied: AdminIncidentFilter,
    expanded: Boolean,
    enabled: Boolean,
    onToggle: () -> Unit,
    onChange: (AdminIncidentFilter) -> Unit,
    onApply: () -> Unit,
    onClear: () -> Unit,
) {
    fun choices(key: String, all: String) = listOf("" to all) +
        options.getJSONArray(key).entries().map { it.field("id") to it.field("label") }
    val handlers = listOf("" to "全部负责人") +
        options.getJSONArray("handlers").entries().map {
            it.field("id") to (it.field("displayName") + "（" + it.field("username") + "）")
        }
    PortalCard {
        OutlinedButton(onClick = onToggle, enabled = enabled) {
            val label = if (expanded) "收起筛选" else "筛选异常"
            Text(if (applied.count == 0) label else "$label（已应用 " + applied.count + " 项）")
        }
        PortalExpandable(expanded) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                ChoiceMenu("来源", draft.source, choices("sources", "全部来源"), enabled) {
                    onChange(draft.copy(source = it))
                }
                ChoiceMenu("严重程度", draft.severity, choices("severities", "全部程度"), enabled) {
                    onChange(draft.copy(severity = it))
                }
                PortalDateChoice("发现日期从", draft.from, enabled) { onChange(draft.copy(from = it)) }
                if (draft.from.isNotBlank()) TextButton(
                    onClick = { onChange(draft.copy(from = "")) }, enabled = enabled,
                ) { Text("清除起始日") }
                PortalDateChoice("发现日期至", draft.through, enabled) { onChange(draft.copy(through = it)) }
                if (draft.through.isNotBlank()) TextButton(
                    onClick = { onChange(draft.copy(through = "")) }, enabled = enabled,
                ) { Text("清除截止日") }
                if (!draft.datesInOrder) {
                    Text("发现日期的起始日须早于或等于截止日。", color = MaterialTheme.colorScheme.error)
                }
                ChoiceMenu("负责人", draft.handler, handlers, enabled) { onChange(draft.copy(handler = it)) }
                ChoiceMenu("状态", draft.status, choices("statuses", "全部状态"), enabled) {
                    onChange(draft.copy(status = it))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = onApply, enabled = enabled && draft.datesInOrder) { Text("应用筛选") }
                    OutlinedButton(onClick = onClear, enabled = enabled && (draft.count > 0 || applied.count > 0)) {
                        Text("清除筛选")
                    }
                }
            }
        }
    }
}
