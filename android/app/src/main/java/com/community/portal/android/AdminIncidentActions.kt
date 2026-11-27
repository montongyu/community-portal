package com.community.portal.android

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.dp
import org.json.JSONObject

private data class IncidentActionDraft(
    val handler: String = "",
    val publicNote: String = "",
    val internalNote: String = "",
)

@Composable
internal fun AdminIncidentActions(
    detail: JSONObject,
    enabled: Boolean,
    submit: (JSONObject, String, () -> Unit) -> Unit,
) {
    val actions = detail.optJSONArray("actions")?.entries().orEmpty()
    if (actions.isEmpty()) return
    val incidentId = detail.getJSONObject("incident").getLong("id")
    var actionId by remember(incidentId) { mutableStateOf("") }
    val drafts = remember(incidentId) { mutableStateMapOf<String, IncidentActionDraft>() }
    val selected = actions.firstOrNull { it.field("id") == actionId }
    PortalCard {
        Text("处理异常", style = MaterialTheme.typography.titleMedium)
        ChoiceMenu("处理操作", actionId, actions.map { it.field("id") to it.field("label") }, enabled) {
            actionId = it
        }
        if (selected != null) {
            val draft = drafts[actionId] ?: IncidentActionDraft()
            val handlers = detail.optJSONArray("handlers")?.entries().orEmpty().map { handler ->
                handler.field("id") to (handler.field("displayName") + "（" + handler.field("username") + "）")
            }
            val selectsHandler = selected.optBoolean("selectsHandler")
            val handlerId = if (selectsHandler && handlers.any { it.first == draft.handler }) {
                draft.handler.toLong()
            } else null
            val requiresPublic = selected.optBoolean("requiresPublic")
            val requiresInternal = selected.optBoolean("requiresInternal")
            val label = selected.field("label")
            val currentAction = selected.field("id")
            if (selectsHandler) {
                if (handlers.isEmpty()) {
                    Text("本社区暂无其他可选负责人。", style = MaterialTheme.typography.bodySmall)
                } else {
                    ChoiceMenu("选择负责人", draft.handler, handlers, enabled) {
                        drafts[currentAction] = draft.copy(handler = it)
                    }
                }
            }
            BillField(selected.field("publicLabel"), draft.publicNote, {
                drafts[currentAction] = draft.copy(publicNote = it.take(800))
            }, enabled, multiline = true)
            BillField(selected.field("internalLabel"), draft.internalNote, {
                drafts[currentAction] = draft.copy(internalNote = it.take(1000))
            }, enabled, multiline = true)
            Button(
                enabled = enabled && (!selectsHandler || handlerId != null) &&
                    (!requiresPublic || draft.publicNote.isNotBlank()) &&
                    (!requiresInternal || draft.internalNote.isNotBlank()),
                onClick = {
                    val body = JSONObject()
                        .put("revision", detail.getInt("revision"))
                        .put("action", currentAction)
                        .put("handlerId", handlerId)
                        .put("publicNote", draft.publicNote.trim())
                        .put("internalNote", draft.internalNote.trim())
                    submit(body, label) {
                        drafts.remove(currentAction)
                        actionId = ""
                    }
                },
            ) { Text("保存" + label) }
        }
    }
}

@Composable
internal fun AdminIncidentTimeline(events: List<JSONObject>) {
    if (events.isEmpty()) return
    PortalCard {
        Text("处理时间线", style = MaterialTheme.typography.titleMedium)
        events.forEachIndexed { index, event ->
            if (index > 0) HorizontalDivider()
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(event.field("actionLabel"), style = MaterialTheme.typography.titleSmall)
                PortalInfoRow("经办人", event.field("actorName") + " · " + event.field("happenedAt"))
                val oldHandler = event.field("oldHandler")
                val newHandler = event.field("newHandler")
                if (oldHandler != newHandler) {
                    PortalInfoRow("负责人", oldHandler.ifBlank { "待分派" } + " → " + newHandler.ifBlank { "待分派" })
                }
                val oldStatus = event.field("oldStatusLabel")
                val newStatus = event.field("newStatusLabel")
                if (newStatus.isNotBlank() && oldStatus != newStatus) {
                    PortalInfoRow("状态", if (oldStatus.isBlank()) newStatus else "$oldStatus → $newStatus")
                }
                if (event.field("feedbackOutcomeLabel").isNotBlank()) {
                    PortalInfoRow("居民反馈", event.field("feedbackOutcomeLabel"))
                }
                if (event.field("publicNote").isNotBlank()) PortalInfoRow("公开说明", event.field("publicNote"))
                if (event.field("internalNote").isNotBlank()) PortalInfoRow("内部记录", event.field("internalNote"))
            }
        }
    }
}
