package com.community.portal.android

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.json.JSONObject

private enum class IncidentPage { List, Detail }

private data class IncidentOriginTarget(val kind: String, val id: Long, val billIssueId: Long?)

@Composable
internal fun IncidentScreen(
    api: AccountApi,
    onBack: () -> Unit,
    onExpired: () -> Unit,
    initialIncidentId: Long? = null,
    onOpenSourceBill: (() -> Unit)? = null,
) {
    val scope = rememberCoroutineScope()
    val scroll = rememberScrollState()
    var page by remember { mutableStateOf(if (initialIncidentId == null) IncidentPage.List else IncidentPage.Detail) }
    var incidents by remember { mutableStateOf<List<JSONObject>?>(null) }
    var selectedId by remember { mutableLongStateOf(initialIncidentId ?: 0L) }
    var detail by remember { mutableStateOf<JSONObject?>(null) }
    var attachment by remember { mutableStateOf<Bitmap?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var notice by remember { mutableStateOf("") }
    var outcome by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    var listFilter by remember { mutableStateOf("ALL") }
    var originTarget by remember { mutableStateOf<IncidentOriginTarget?>(null) }

    fun problem(failure: Exception, fallback: String = "暂时无法连接服务器，请重试。"): String {
        if (failure is CancellationException) throw failure
        if (failure is ApiError && failure.code == "SESSION_EXPIRED") onExpired()
        return if (failure is ApiError) failure.message.orEmpty() else fallback
    }

    val activeOrigin = originTarget
    if (activeOrigin != null) {
        val backToIncident: () -> Unit = { originTarget = null; reload++ }
        key(activeOrigin) {
            when (activeOrigin.kind) {
                "MEAL" -> MealScreen(api, backToIncident, onExpired, initialOrderId = activeOrigin.id)
                "PET" -> PetScreen(api, backToIncident, onExpired, initialTaskId = activeOrigin.id)
                "REPAIR" -> RepairScreen(api, false, backToIncident, onExpired, initialOrderId = activeOrigin.id)
                "BILL" -> BillScreen(api, backToIncident, onExpired, initialBillId = activeOrigin.id,
                    initialIssueId = activeOrigin.billIssueId, returnToIncidentId = selectedId)
                "PLAN" -> RecurringPlanScreen(api, backToIncident, onExpired, initialPlanId = activeOrigin.id)
                else -> backToIncident()
            }
        }
        return
    }

    fun back() {
        if (saving) return
        if (page == IncidentPage.Detail && initialIncidentId == null) {
            page = IncidentPage.List
            error = ""
            notice = ""
            reload++
        } else {
            onBack()
        }
    }

    BackHandler { back() }

    LaunchedEffect(page, selectedId, reload) {
        loading = true
        error = ""
        try {
            when (page) {
                IncidentPage.List -> {
                    incidents = api.get("/incidents").optJSONArray("incidents")?.entries().orEmpty()
                }
                IncidentPage.Detail -> if (selectedId > 0) {
                    val data = api.get("/incidents/$selectedId")
                    detail = data
                    val outcomes = data.optJSONArray("outcomes")?.entries().orEmpty()
                    if (outcome.isBlank() && outcomes.isNotEmpty()) {
                        outcome = outcomes.first().field("id")
                    }
                    attachment = if (data.getJSONObject("incident").optBoolean("hasAttachment", false)) {
                        runCatching { api.incidentAttachment(selectedId) }.getOrNull()
                    } else null
                }
            }
        } catch (failure: Exception) {
            error = problem(failure, "暂时无法加载异常中心，请刷新重试。")
        } finally {
            loading = false
        }
    }

    fun submitFeedback(id: Long, revision: Int) {
        if (saving) return
        if (outcome.isBlank() || note.trim().isEmpty()) {
            error = "请选择反馈结果并填写说明。"
            return
        }
        saving = true
        error = ""
        notice = ""
        scope.launch {
            try {
                detail = api.send(
                    "/incidents/$id/feedback",
                    "POST",
                    JSONObject().put("revision", revision).put("outcome", outcome).put("note", note.trim()),
                )
                note = ""
                notice = "已提交异常反馈。"
            } catch (failure: Exception) {
                error = problem(failure)
            } finally {
                saving = false
            }
        }
    }

    val busy = loading || saving
    Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().imePadding()) {
            PortalTopBar(
                title = if (page == IncidentPage.List) "异常中心" else "异常详情",
                backLabel = if (page == IncidentPage.Detail && initialIncidentId == null) "异常列表" else "返回",
                onBack = ::back,
                busy = busy,
                actionLabel = "刷新",
                onAction = { error = ""; notice = ""; reload++ },
            )
            PortalPageTransition(page, modifier = Modifier.weight(1f), forward = page == IncidentPage.Detail) { activePage ->
                val pageScroll = if (activePage == IncidentPage.List) scroll else rememberScrollState()
                Column(
                    Modifier.fillMaxSize()
                        .verticalScroll(pageScroll)
                        .padding(horizontal = 16.dp, vertical = 14.dp)
                        .navigationBarsPadding(),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (error.isNotBlank()) PortalBanner(error, isError = true)
                    if (notice.isNotBlank()) PortalBanner(notice, isError = false)

                    when (activePage) {
                        IncidentPage.List -> {
                            val list = incidents
                            PortalSegmentedTabs(
                                options = listOf("ALL" to "全部", "ACTIVE" to "处理中", "DONE" to "已完成"),
                                selected = listFilter,
                                onSelect = { listFilter = it },
                                enabled = !busy,
                            )
                            PortalTabContent(listFilter) { filterKey ->
                                val filtered = list.orEmpty().filter { inc ->
                                    val st = inc.field("statusLabel")
                                    val done = st.contains("完成") || st.contains("关闭") || st.contains("结案")
                                    when (filterKey) {
                                        "ACTIVE" -> !done
                                        "DONE" -> done
                                        else -> true
                                    }
                                }
                                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                    if (list != null && filtered.isEmpty()) {
                                        PortalEmptyCard(
                                            if (list.isEmpty()) "暂无与您相关的异常记录。" else "当前筛选条件下暂无异常记录。",
                                        )
                                    }
                                    filtered.forEach { inc ->
                                        val id = inc.optLong("id")
                                        PortalCard(onClick = {
                                            if (!busy) {
                                                selectedId = id
                                                detail = null
                                                attachment = null
                                                outcome = ""
                                                note = ""
                                                page = IncidentPage.Detail
                                            }
                                        }) {
                                            Row(
                                                Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically,
                                            ) {
                                                Text(
                                                    "异常 #$id · ${inc.field("categoryLabel")}",
                                                    style = MaterialTheme.typography.titleMedium,
                                                    modifier = Modifier.weight(1f).padding(end = 8.dp),
                                                )
                                                StatusPill(inc.field("statusLabel"), statusTone(inc.field("statusLabel")))
                                            }
                                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                                StatusPill(inc.field("sourceLabel"), PortalTone.Neutral)
                                                val sevTone = when (inc.field("severity")) {
                                                    "URGENT", "HIGH" -> PortalTone.Danger
                                                    "NORMAL" -> PortalTone.Warning
                                                    else -> PortalTone.Neutral
                                                }
                                                StatusPill("级别：" + inc.field("severityLabel"), sevTone)
                                            }
                                            if (inc.field("description").isNotBlank()) {
                                                Text(inc.field("description"), style = MaterialTheme.typography.bodyMedium)
                                            }
                                            PortalInfoRow("发现时间", inc.field("detectedAt"))
                                            if (inc.field("handler").isNotBlank()) {
                                                PortalInfoRow("当前负责人", inc.field("handler"))
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        IncidentPage.Detail -> {
                            val current = detail
                            if (current != null) {
                                val inc = current.getJSONObject("incident")
                                val id = inc.optLong("id")
                                val revision = current.optInt("revision", 0)
                                PortalCard {
                                    Row(
                                        Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            "异常 #$id · ${inc.field("categoryLabel")}",
                                            style = MaterialTheme.typography.titleLarge,
                                            modifier = Modifier.weight(1f).padding(end = 8.dp),
                                        )
                                        StatusPill(inc.field("statusLabel"), statusTone(inc.field("statusLabel")))
                                    }
                                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                    PortalInfoRow("来源业务", inc.field("sourceLabel"))
                                    PortalInfoRow("严重程度", inc.field("severityLabel"))
                                    PortalInfoRow("发现时间", inc.field("detectedAt"))
                                    PortalInfoRow("当前负责人", inc.field("handler").ifBlank { "待分派" })
                                    PortalInfoRow("关联户号", current.field("accountNumber"))
                                    if (inc.field("description").isNotBlank()) {
                                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                        Text(inc.field("description"), style = MaterialTheme.typography.bodyMedium)
                                    }
                                    if (inc.field("todo").isNotBlank()) {
                                        PortalBanner("待配合事项：${inc.field("todo")}", isError = false)
                                    }
                                    if (inc.field("result").isNotBlank()) {
                                        PortalInfoRow("处理结果", inc.field("result"))
                                    }
                                }

                                attachment?.let { bmp ->
                                    PortalCard {
                                        Text("附件照片", style = MaterialTheme.typography.titleSmall)
                                        Image(
                                            bmp.asImageBitmap(),
                                            contentDescription = "异常附件",
                                            contentScale = ContentScale.Fit,
                                            modifier = Modifier.fillMaxWidth().heightIn(max = 260.dp).clip(RoundedCornerShape(12.dp)),
                                        )
                                    }
                                }

                                current.optJSONObject("origin")?.let { orig ->
                                    val targetKind = orig.field("targetKind")
                                    val targetId = orig.optLong("targetId", 0L)
                                    if (targetKind.isNotBlank() && targetId > 0) {
                                        Button(
                                            onClick = {
                                                if (targetKind == "BILL" && onOpenSourceBill != null) {
                                                    onOpenSourceBill()
                                                } else {
                                                    val issueId = if (targetKind == "BILL") orig.getLong("sourceId") else null
                                                    originTarget = IncidentOriginTarget(targetKind, targetId, issueId)
                                                }
                                            },
                                            enabled = !busy,
                                            modifier = Modifier.fillMaxWidth(),
                                        ) { Text(orig.field("targetLabel").ifBlank { "查看来源业务" }) }
                                    }
                                }

                                if (current.optBoolean("feedbackAllowed", false)) {
                                    val outcomes = current.optJSONArray("outcomes")?.entries().orEmpty()
                                        .map { it.field("id") to it.field("label") }
                                    PortalCard {
                                        Text("提交异常反馈", style = MaterialTheme.typography.titleMedium)
                                        ChoiceMenu("确认结果", outcome, outcomes, !busy) { outcome = it }
                                        OutlinedTextField(
                                            value = note,
                                            onValueChange = { if (it.length <= 500) note = it },
                                            label = { Text("反馈说明") },
                                            minLines = 2,
                                            modifier = Modifier.fillMaxWidth(),
                                            enabled = !busy,
                                        )
                                        Button(
                                            onClick = { submitFeedback(id, revision) },
                                            enabled = !busy,
                                            modifier = Modifier.fillMaxWidth(),
                                        ) { Text("提交反馈") }
                                    }
                                }

                                val events = current.optJSONArray("events")?.entries().orEmpty()
                                if (events.isNotEmpty()) {
                                    PortalCard {
                                        Text("处理时间线", style = MaterialTheme.typography.titleMedium)
                                        events.forEachIndexed { idx, ev ->
                                            if (idx > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                                    Text(ev.field("actionLabel"), style = MaterialTheme.typography.titleSmall)
                                                    Text(ev.field("happenedAt"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                                }
                                                val transition = listOf(ev.field("oldStatusLabel"), ev.field("newStatusLabel"))
                                                    .filter { it.isNotBlank() }.joinToString(" → ")
                                                if (transition.isNotBlank()) {
                                                    Text(transition, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                                                }
                                                if (ev.field("feedbackOutcomeLabel").isNotBlank()) {
                                                    StatusPill(ev.field("feedbackOutcomeLabel"), statusTone(ev.field("feedbackOutcomeLabel")))
                                                }
                                                if (ev.field("publicNote").isNotBlank()) {
                                                    Text(ev.field("publicNote"), style = MaterialTheme.typography.bodyMedium)
                                                }
                                                if (ev.field("actorName").isNotBlank()) {
                                                    Text(ev.field("actorName"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
