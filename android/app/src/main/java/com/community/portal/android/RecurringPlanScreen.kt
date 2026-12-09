package com.community.portal.android

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.time.LocalDate
import java.time.LocalTime

private enum class PlanPage { List, Detail, Create, Edit, Preview }

private enum class PlanDetailTab(val label: String) {
    Days("近期安排"),
    Rules("计划规则"),
    History("变更记录"),
}

internal enum class LinkedKind { MEAL, PET }

private data class LinkedRecord(val kind: LinkedKind, val id: Long)

private enum class DayPanel { PauseCancel, Reschedule }

private data class OpenDayAction(val date: String, val panel: DayPanel)

private fun JSONObject.planRows(key: String): List<JSONObject> = optJSONArray(key)?.entries().orEmpty()

private fun JSONObject.stringList(key: String): List<String> =
    optJSONArray(key)?.let { arr -> List(arr.length()) { arr.optString(it) } }.orEmpty()

private fun shortTime(value: String): String = if (value.length >= 5) value.take(5) else value

private fun occurrenceTone(state: String): PortalTone = when (state) {
    "GENERATED" -> PortalTone.Success
    "FAILED" -> PortalTone.Danger
    "PAUSED", "CANCELLED" -> PortalTone.Neutral
    else -> PortalTone.Primary
}

private fun decisionTone(decision: String): PortalTone = when (decision) {
    "APPLIED" -> PortalTone.Success
    "PENDING" -> PortalTone.Warning
    "REJECTED" -> PortalTone.Danger
    else -> PortalTone.Neutral
}

@Composable
internal fun RecurringPlanScreen(
    api: AccountApi,
    onBack: () -> Unit,
    onExpired: () -> Unit,
    initialPlanId: Long? = null,
) {
    val scope = rememberCoroutineScope()
    val scroll = rememberScrollState()
    var page by remember { mutableStateOf(if (initialPlanId == null) PlanPage.List else PlanPage.Detail) }
    var plans by remember { mutableStateOf<List<JSONObject>?>(null) }
    var selectedPlanId by remember { mutableLongStateOf(initialPlanId ?: 0L) }
    var detail by remember { mutableStateOf<JSONObject?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var notice by remember { mutableStateOf("") }
    var showHistoryVersions by remember { mutableStateOf(false) }
    var openAction by remember { mutableStateOf<OpenDayAction?>(null) }
    var pauseCancelReason by remember { mutableStateOf("") }
    var moveDate by remember { mutableStateOf("") }
    var moveStart by remember { mutableStateOf("") }
    var moveEnd by remember { mutableStateOf("") }
    var moveReason by remember { mutableStateOf("") }
    var linked by remember { mutableStateOf<LinkedRecord?>(null) }
    var createBusiness by remember { mutableStateOf("MEAL") }
    var formOptions by remember { mutableStateOf<JSONObject?>(null) }
    var formState by remember { mutableStateOf<PlanFormState?>(null) }
    var previewData by remember { mutableStateOf<JSONObject?>(null) }
    var detailTab by remember(selectedPlanId) { mutableStateOf(PlanDetailTab.Days) }

    fun problem(failure: Exception, fallback: String = "暂时无法连接服务器，请重试。"): String {
        if (failure is CancellationException) throw failure
        if (failure is ApiError && failure.code == "SESSION_EXPIRED") onExpired()
        return if (failure is ApiError) failure.message.orEmpty() else fallback
    }

    fun openDetail(id: Long, banner: String = "") {
        selectedPlanId = id
        detail = null
        openAction = null
        showHistoryVersions = false
        previewData = null
        error = ""
        notice = banner
        page = PlanPage.Detail
        reload++
    }

    fun openCreate(business: String) {
        createBusiness = business
        formOptions = null
        formState = null
        previewData = null
        error = ""
        notice = ""
        page = PlanPage.Create
        reload++
    }

    fun openEdit() {
        formOptions = null
        formState = null
        previewData = null
        error = ""
        notice = ""
        page = PlanPage.Edit
        reload++
    }

    fun back() {
        if (saving) return
        when (page) {
            PlanPage.List -> onBack()
            PlanPage.Detail -> {
                if (initialPlanId != null) onBack() else {
                    page = PlanPage.List
                    openAction = null
                    error = ""
                    notice = ""
                    reload++
                }
            }
            PlanPage.Create -> {
                page = PlanPage.List
                openAction = null
                error = ""
                notice = ""
                reload++
            }
            PlanPage.Edit -> {
                page = PlanPage.Detail
                error = ""
                notice = ""
                reload++
            }
            PlanPage.Preview -> {
                page = PlanPage.Edit
                error = ""
                notice = ""
            }
        }
    }

    val activeLink = linked
    if (activeLink != null) {
        val returnToPlan: () -> Unit = { linked = null; reload++ }
        key(activeLink) {
            when (activeLink.kind) {
                LinkedKind.MEAL -> MealScreen(api, returnToPlan, onExpired, initialOrderId = activeLink.id)
                LinkedKind.PET -> PetScreen(api, returnToPlan, onExpired, initialTaskId = activeLink.id)
            }
        }
        return
    }

    BackHandler { back() }

    LaunchedEffect(page, selectedPlanId, createBusiness, reload) {
        if (page == PlanPage.Preview) return@LaunchedEffect
        loading = true
        error = ""
        try {
            when (page) {
                PlanPage.List -> {
                    plans = api.get("/plans").planRows("plans")
                }
                PlanPage.Detail -> if (selectedPlanId > 0) {
                    detail = api.get("/plans/$selectedPlanId")
                }
                PlanPage.Create -> {
                    val data = api.get("/plans/options?business=$createBusiness")
                    formOptions = data
                    if (formState == null || formState?.editing == true || formState?.business != createBusiness) {
                        formState = initialCreateState(createBusiness, data)
                    }
                }
                PlanPage.Edit -> if (selectedPlanId > 0) {
                    val data = api.get("/plans/$selectedPlanId/edit")
                    formOptions = data
                    if (formState == null || formState?.editing == false) {
                        formState = initialEditState(data)
                    }
                }
                PlanPage.Preview -> Unit
            }
        } catch (failure: Exception) {
            error = problem(failure, "暂时无法加载周期计划，请刷新重试。")
        } finally {
            loading = false
        }
    }

    fun submitGenerate(date: String? = null) {
        if (saving || selectedPlanId <= 0) return
        saving = true
        error = ""
        notice = ""
        scope.launch {
            try {
                val body = if (date == null) JSONObject() else JSONObject().put("date", date)
                detail = api.send("/plans/$selectedPlanId/generate", "POST", body)
                notice = if (date == null) "已执行近期安排生成，请核对下方每次状态。" else "已重试 $date 的安排。"
            } catch (failure: Exception) {
                error = problem(failure, "生成安排失败，请刷新核对。")
            } finally {
                saving = false
            }
        }
    }

    fun submitPauseOrCancel(date: String, kind: String) {
        if (saving || selectedPlanId <= 0) return
        if (pauseCancelReason.trim().isEmpty()) {
            error = "请填写变更原因。"
            return
        }
        saving = true
        error = ""
        notice = ""
        scope.launch {
            try {
                val body = JSONObject().put("kind", kind).put("reason", pauseCancelReason.trim())
                detail = api.send("/plans/$selectedPlanId/days/$date/change", "POST", body)
                openAction = null
                pauseCancelReason = ""
                notice = if (kind == "PAUSE") "已提交暂停本次申请。" else "已提交取消本次申请。"
            } catch (failure: Exception) {
                error = problem(failure, "提交单次变更失败，请刷新核对。")
            } finally {
                saving = false
            }
        }
    }

    fun submitReschedule(date: String) {
        if (saving || selectedPlanId <= 0) return
        val parsedDate = runCatching { LocalDate.parse(moveDate.trim()) }.getOrNull()
        val parsedStart = runCatching { LocalTime.parse(moveStart.trim()) }.getOrNull()
        val parsedEnd = runCatching { LocalTime.parse(moveEnd.trim()) }.getOrNull()
        if (parsedDate == null || parsedStart == null || parsedEnd == null || !parsedEnd.isAfter(parsedStart)) {
            error = "请选择新的服务日期和开始、结束时间。"
            return
        }
        if (moveReason.trim().isEmpty()) {
            error = "请填写改约原因。"
            return
        }
        saving = true
        error = ""
        notice = ""
        scope.launch {
            try {
                val body = JSONObject()
                    .put("kind", "RESCHEDULE")
                    .put("serviceDate", parsedDate.toString())
                    .put("startTime", parsedStart.toString())
                    .put("endTime", parsedEnd.toString())
                    .put("reason", moveReason.trim())
                detail = api.send("/plans/$selectedPlanId/days/$date/change", "POST", body)
                openAction = null
                moveReason = ""
                notice = "已提交这一次的改约申请。"
            } catch (failure: Exception) {
                error = problem(failure, "提交改约失败，请刷新核对。")
            } finally {
                saving = false
            }
        }
    }

    fun submitCreateOrPreview() {
        val currentForm = formState ?: return
        val currentOptions = formOptions ?: return
        if (saving) return
        val (payload, validationError) = buildPlanPayload(currentForm, currentOptions)
        if (payload == null) {
            error = validationError ?: "请检查填写内容。"
            return
        }
        saving = true
        error = ""
        notice = ""
        scope.launch {
            try {
                if (currentForm.editing) {
                    previewData = api.send("/plans/$selectedPlanId/preview", "POST", payload)
                    page = PlanPage.Preview
                } else {
                    val saved = api.send("/plans", "POST", payload)
                    openDetail(saved.getLong("id"), "周期计划已保存。")
                }
            } catch (failure: Exception) {
                error = problem(failure, if (currentForm.editing) "预览后续变更失败，请重试。" else "保存计划失败，请重试。")
            } finally {
                saving = false
            }
        }
    }

    fun confirmRevise() {
        val token = previewData?.field("token").orEmpty()
        if (saving || selectedPlanId <= 0 || token.isBlank()) return
        saving = true
        error = ""
        notice = ""
        scope.launch {
            try {
                detail = api.send("/plans/$selectedPlanId/revise", "POST", JSONObject().put("token", token))
                previewData = null
                formState = null
                page = PlanPage.Detail
                notice = "后续计划规则已更新。"
            } catch (failure: Exception) {
                error = problem(failure, "确认修改失败，请重新预览后重试。")
            } finally {
                saving = false
            }
        }
    }

    val busy = loading || saving
    val topTitle = when (page) {
        PlanPage.List -> "周期计划"
        PlanPage.Detail -> "计划详情"
        PlanPage.Create -> if (createBusiness == "MEAL") "新建助餐计划" else "新建宠物计划"
        PlanPage.Edit -> "修改后续计划"
        PlanPage.Preview -> "核对后续变更"
    }
    val backLabel = when (page) {
        PlanPage.List -> "工作台"
        PlanPage.Detail, PlanPage.Create -> "计划列表"
        PlanPage.Edit -> "详情"
        PlanPage.Preview -> "编辑"
    }
    Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().imePadding()) {
            PortalTopBar(
                title = topTitle,
                backLabel = backLabel,
                onBack = { back() },
                busy = busy,
                actionLabel = if (page != PlanPage.Preview) "刷新" else null,
                onAction = if (page != PlanPage.Preview) {
                    { error = ""; notice = ""; reload++ }
                } else null,
            )
            Column(Modifier.weight(1f)) {
                Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (error.isNotBlank()) PortalBanner(error, isError = true, modifier = Modifier.padding(top = 10.dp))
                    if (notice.isNotBlank()) PortalBanner(notice, isError = false, modifier = Modifier.padding(top = 10.dp))
                }
                Column(
                    Modifier.weight(1f)
                        .verticalScroll(scroll)
                        .padding(horizontal = 16.dp, vertical = 14.dp)
                        .navigationBarsPadding(),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {

                PortalPageTransition(page) { activePage ->
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                when (activePage) {
                    PlanPage.List -> {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Button(
                                onClick = { openCreate("MEAL") },
                                enabled = !busy,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.weight(1f),
                            ) { Text("＋ 新建助餐计划") }
                            OutlinedButton(
                                onClick = { openCreate("PET") },
                                enabled = !busy,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.weight(1f),
                            ) { Text("＋ 新建宠物计划") }
                        }
                        val list = plans
                        if (list == null && !loading) {
                            OutlinedButton(onClick = { reload++ }, enabled = !busy) { Text("重新加载") }
                        } else if (list != null && list.isEmpty()) {
                            PortalEmptyCard("暂无可查看的周期计划。")
                        } else {
                            list.orEmpty().forEach { plan ->
                                val id = plan.optLong("id")
                                val isMeal = plan.field("business") == "MEAL"
                                PortalCard(onClick = { if (!busy) openDetail(id) }) {
                                    Row(
                                        Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    ) {
                                        PortalIconBadge(
                                            icon = if (isMeal) PortalIconKind.Meal else PortalIconKind.Pet,
                                            background = if (isMeal) Color(0xFFFFEFE6) else Color(0xFFE5F4EB),
                                            foreground = if (isMeal) Color(0xFFB54D1E) else Color(0xFF1F6E43),
                                            sizeDp = 42,
                                        )
                                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                            Row(
                                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                            ) {
                                                Text(
                                                    plan.field("name"),
                                                    style = MaterialTheme.typography.titleMedium,
                                                    fontWeight = FontWeight.SemiBold,
                                                )
                                                StatusPill(
                                                    plan.field("businessLabel"),
                                                    if (isMeal) PortalTone.Warning else PortalTone.Success,
                                                )
                                            }
                                            Text(
                                                "计划 #$id · 查看规则、近期安排与变更",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                        PortalVectorIcon(
                                            icon = PortalIconKind.ChevronRight,
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            size = 18.dp,
                                        )
                                    }
                                }
                            }
                        }
                    }

                    PlanPage.Detail -> {
                        val current = detail
                        if (current == null) {
                            if (!loading) {
                                OutlinedButton(onClick = { reload++ }, enabled = !busy) { Text("重新加载详情") }
                            }
                        } else {
                            val plan = current.getJSONObject("plan")
                            val versions = current.planRows("versions")
                            val latest = versions.firstOrNull()
                            val days = current.planRows("days")
                            val history = current.planRows("history")
                            val canCreate = current.optBoolean("canCreate", false)
                            val canReschedulePlan = current.optBoolean("canReschedule", false)

                            PortalCard {
                                Row(
                                    Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        "计划 #${plan.optLong("id")} · ${plan.field("name")}",
                                        style = MaterialTheme.typography.titleLarge,
                                        modifier = Modifier.weight(1f).padding(end = 8.dp),
                                    )
                                    StatusPill(
                                        plan.field("businessLabel"),
                                        if (plan.field("business") == "MEAL") PortalTone.Warning else PortalTone.Success,
                                    )
                                }
                                Text(
                                    "当前窗口：${current.field("today")} 至 ${current.field("until")}（${current.optInt("windowDays", 14)} 天）",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }

                            PortalSegmentedTabs(
                                options = PlanDetailTab.entries.map { it to it.label },
                                selected = detailTab,
                                onSelect = { detailTab = it },
                                enabled = !busy,
                            )

                            PortalTabContent(detailTab) { activeTab ->
                                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                    when (activeTab) {
                                        PlanDetailTab.Rules -> {
                                            PortalCard {
                                                Row(
                                                    Modifier.fillMaxWidth(),
                                                    horizontalArrangement = Arrangement.SpaceBetween,
                                                    verticalAlignment = Alignment.CenterVertically,
                                                ) {
                                                    Text("计划规则", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                                                    StatusPill("窗口 ${current.optInt("windowDays", 14)} 天", PortalTone.Primary)
                                                }
                                                if (latest != null) {
                                                    val weekdays = latest.stringList("weekdayLabels").joinToString("、")
                                                    PortalInfoRow("生效区间", "${latest.field("effectiveOn")} 至 ${latest.field("endsOn")}")
                                                    PortalInfoRow("每周安排", weekdays)
                                                    PortalInfoRow("服务时段", "${shortTime(latest.field("startTime"))}–${shortTime(latest.field("endTime"))}")
                                                }
                                                PortalInfoRow("生成窗口", "${current.field("today")} 至 ${current.field("until")}")
                                                if (versions.size > 1) {
                                                    TextButton(
                                                        onClick = { showHistoryVersions = !showHistoryVersions },
                                                        contentPadding = PaddingValues(0.dp),
                                                    ) {
                                                        Text(if (showHistoryVersions) "收起历史计划规则" else "查看历史计划规则（${versions.size - 1}）")
                                                    }
                                                    PortalExpandable(showHistoryVersions) {
                                                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                                            versions.drop(1).forEach { v ->
                                                                val vDays = v.stringList("weekdayLabels").joinToString("、")
                                                                Text(
                                                                    "自 ${v.field("effectiveOn")} 生效 · ${v.field("startsOn")} 至 ${v.field("endsOn")} · " +
                                                                        "$vDays · ${shortTime(v.field("startTime"))}–${shortTime(v.field("endTime"))}",
                                                                    style = MaterialTheme.typography.bodySmall,
                                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                                )
                                                            }
                                                        }
                                                    }
                                                }
                                                if (canCreate || canReschedulePlan) {
                                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                        if (canCreate) {
                                                            Button(
                                                                onClick = { submitGenerate(null) },
                                                                enabled = !busy,
                                                                shape = RoundedCornerShape(10.dp),
                                                                modifier = Modifier.weight(1f),
                                                            ) { Text("生成近期安排") }
                                                        }
                                                        if (canReschedulePlan) {
                                                            OutlinedButton(
                                                                onClick = { openEdit() },
                                                                enabled = !busy,
                                                                shape = RoundedCornerShape(10.dp),
                                                                modifier = Modifier.weight(1f),
                                                            ) { Text("修改后续计划") }
                                                        }
                                                    }
                                                }
                                            }
                                        }

                                        PlanDetailTab.Days -> {
                                            if (days.isEmpty()) {
                                                PortalEmptyCard("当前窗口内没有需要生成的日期。")
                                            } else {
                                                days.forEach { day ->
                                                    val origDate = day.field("date")
                                                    val schedule = day.getJSONObject("schedule")
                                                    val schedDay = schedule.field("day")
                                                    val schedStart = shortTime(schedule.field("start"))
                                                    val schedEnd = shortTime(schedule.field("end"))
                                                    val state = day.field("state")
                                                    val stateLabel = day.field("stateLabel")
                                                    val occurrenceId = day.optLong("occurrenceId", 0L)
                                                    val mealOrderId = day.optLong("mealOrderId", 0L)
                                                    val petTaskId = day.optLong("petTaskId", 0L)
                                                    val businessState = day.field("businessState")
                                                    val agreedLabel = day.field("agreedLabel")
                                                    val failure = day.field("failure")
                                                    val eligible = day.optBoolean("eligible", true)
                                                    val pending = day.optJSONObject("pending")
                                                    val canRetry = day.optBoolean("canRetry", false)
                                                    val canPauseOrCancel = day.optBoolean("canPauseOrCancel", false)
                                                    val canReschedule = day.optBoolean("canReschedule", false)
                                                    val isClosed = state == "PAUSED" || state == "CANCELLED"

                                                    PortalCard {
                                                        Row(
                                                            Modifier.fillMaxWidth(),
                                                            horizontalArrangement = Arrangement.SpaceBetween,
                                                            verticalAlignment = Alignment.CenterVertically,
                                                        ) {
                                                            Text(
                                                                "原定 $origDate",
                                                                style = MaterialTheme.typography.titleMedium,
                                                                fontWeight = FontWeight.SemiBold,
                                                                modifier = Modifier.weight(1f).padding(end = 8.dp),
                                                            )
                                                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                                                StatusPill(stateLabel, occurrenceTone(state))
                                                                if (pending != null) StatusPill("待确认", PortalTone.Warning)
                                                            }
                                                        }
                                                        PortalInfoRow("服务时段", "$schedDay · $schedStart–$schedEnd")
                                                        if (mealOrderId > 0) {
                                                            OutlinedButton(
                                                                onClick = { linked = LinkedRecord(LinkedKind.MEAL, mealOrderId) },
                                                                enabled = !busy,
                                                                modifier = Modifier.fillMaxWidth(),
                                                            ) {
                                                                Text(
                                                                    if (businessState.isBlank()) "查看助餐订单 #$mealOrderId"
                                                                    else "查看助餐订单 #$mealOrderId · $businessState",
                                                                )
                                                            }
                                                        } else if (petTaskId > 0) {
                                                            OutlinedButton(
                                                                onClick = { linked = LinkedRecord(LinkedKind.PET, petTaskId) },
                                                                enabled = !busy,
                                                                modifier = Modifier.fillMaxWidth(),
                                                            ) {
                                                                Text(
                                                                    if (businessState.isBlank()) "查看宠物任务 #$petTaskId"
                                                                    else "查看宠物任务 #$petTaskId · $businessState",
                                                                )
                                                            }
                                                        }
                                                        if (agreedLabel.isNotBlank()) {
                                                            PortalInfoRow("约定到访", agreedLabel)
                                                        }
                                                        if (failure.isNotBlank()) {
                                                            Text(failure, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                                                            if (occurrenceId > 0) {
                                                                Text(
                                                                    "发生记录 #$occurrenceId",
                                                                    style = MaterialTheme.typography.bodySmall,
                                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                                )
                                                            }
                                                        }
                                                        if (!eligible && occurrenceId > 0 && mealOrderId == 0L && petTaskId == 0L && !isClosed) {
                                                            Text(
                                                                "这个日期已从后续规则移除。",
                                                                style = MaterialTheme.typography.bodySmall,
                                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                            )
                                                        }
                                                        if (pending != null) {
                                                            Text(
                                                                "${pending.field("kindLabel")}待对方确认，当前安排按原时段保留。",
                                                                style = MaterialTheme.typography.bodySmall,
                                                                color = MaterialTheme.colorScheme.primary,
                                                            )
                                                        }

                                                        @OptIn(ExperimentalLayoutApi::class)
                                                        FlowRow(
                                                            Modifier.fillMaxWidth(),
                                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                            verticalArrangement = Arrangement.spacedBy(4.dp),
                                                        ) {
                                                            if (canRetry) {
                                                                OutlinedButton(
                                                                    onClick = { submitGenerate(origDate) },
                                                                    enabled = !busy,
                                                                ) { Text("重试这一天") }
                                                            }
                                                            if (canPauseOrCancel) {
                                                                val active = openAction == OpenDayAction(origDate, DayPanel.PauseCancel)
                                                                TextButton(
                                                                    onClick = {
                                                                        openAction = if (active) null else OpenDayAction(origDate, DayPanel.PauseCancel)
                                                                        pauseCancelReason = ""
                                                                        error = ""
                                                                    },
                                                                    enabled = !busy,
                                                                ) { Text(if (active) "收起暂停/取消" else "暂停或取消本次") }
                                                            }
                                                            if (canReschedule) {
                                                                val active = openAction == OpenDayAction(origDate, DayPanel.Reschedule)
                                                                TextButton(
                                                                    onClick = {
                                                                        if (active) {
                                                                            openAction = null
                                                                        } else {
                                                                            openAction = OpenDayAction(origDate, DayPanel.Reschedule)
                                                                            moveDate = schedDay
                                                                            moveStart = schedStart
                                                                            moveEnd = schedEnd
                                                                            moveReason = ""
                                                                            error = ""
                                                                        }
                                                                    },
                                                                    enabled = !busy,
                                                                ) { Text(if (active) "收起改约" else "改约本次") }
                                                            }
                                                        }

                                                        PortalExpandable(openAction == OpenDayAction(origDate, DayPanel.PauseCancel)) {
                                                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                                                HorizontalDivider()
                                                                Text(
                                                                    "只调整原定 $origDate 的安排。已接单或双方已确认时，须对方确认。",
                                                                    style = MaterialTheme.typography.bodySmall,
                                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                                )
                                                                OutlinedTextField(
                                                                    value = pauseCancelReason,
                                                                    onValueChange = { if (it.length <= 250) pauseCancelReason = it },
                                                                    label = { Text("变更原因") },
                                                                    modifier = Modifier.fillMaxWidth(),
                                                                    enabled = !busy,
                                                                )
                                                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                                    OutlinedButton(
                                                                        onClick = { submitPauseOrCancel(origDate, "PAUSE") },
                                                                        enabled = !busy,
                                                                        modifier = Modifier.weight(1f),
                                                                    ) { Text("暂停本次") }
                                                                    OutlinedButton(
                                                                        onClick = { submitPauseOrCancel(origDate, "CANCEL") },
                                                                        enabled = !busy,
                                                                        modifier = Modifier.weight(1f),
                                                                    ) { Text("取消本次") }
                                                                }
                                                            }
                                                        }

                                                        PortalExpandable(openAction == OpenDayAction(origDate, DayPanel.Reschedule)) {
                                                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                                                HorizontalDivider()
                                                                Text(
                                                                    "只改原定 $origDate 的安排，保留此原定日期及关联记录。",
                                                                    style = MaterialTheme.typography.bodySmall,
                                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                                )
                                                                PortalDateChoice("新服务日期", moveDate, !busy) { moveDate = it }
                                                                PortalTimeChoice("新开始", moveStart, !busy) { moveStart = it }
                                                                PortalTimeChoice("新结束", moveEnd, !busy) { moveEnd = it }
                                                                OutlinedTextField(
                                                                    value = moveReason,
                                                                    onValueChange = { if (it.length <= 250) moveReason = it },
                                                                    label = { Text("改约原因") },
                                                                    modifier = Modifier.fillMaxWidth(),
                                                                    enabled = !busy,
                                                                )
                                                                Button(
                                                                    onClick = { submitReschedule(origDate) },
                                                                    enabled = !busy,
                                                                    modifier = Modifier.fillMaxWidth(),
                                                                ) { Text("提交这一次的改约") }
                                                            }
                                                        }
                                                    }
                                                }
                                            }
                                        }

                                        PlanDetailTab.History -> {
                                            if (history.isEmpty()) {
                                                PortalEmptyCard("暂无单次变更记录。")
                                            } else {
                                                history.forEach { entry ->
                                                    PortalCard {
                                                        Row(
                                                            Modifier.fillMaxWidth(),
                                                            horizontalArrangement = Arrangement.SpaceBetween,
                                                            verticalAlignment = Alignment.CenterVertically,
                                                        ) {
                                                            Text(
                                                                "${entry.field("originalDate")} · ${entry.field("kindLabel")}",
                                                                style = MaterialTheme.typography.titleSmall,
                                                                fontWeight = FontWeight.SemiBold,
                                                            )
                                                            StatusPill(entry.field("decisionLabel"), decisionTone(entry.field("decision")))
                                                        }
                                                        PortalInfoRow("原时段", "${entry.field("oldDate")} ${shortTime(entry.field("oldStart"))}–${shortTime(entry.field("oldEnd"))}")
                                                        val newDate = entry.field("newDate")
                                                        if (newDate.isNotBlank()) {
                                                            PortalInfoRow("申请时段", "$newDate ${shortTime(entry.field("newStart"))}–${shortTime(entry.field("newEnd"))}")
                                                        }
                                                        if (entry.field("reason").isNotBlank()) {
                                                            Text(entry.field("reason"), style = MaterialTheme.typography.bodyMedium)
                                                        }
                                                        PortalInfoRow("发起人", "${entry.field("requesterName")}（${entry.field("requestedAt")}）")
                                                        val decidedAt = entry.field("decidedAt")
                                                        if (decidedAt.isNotBlank()) {
                                                            PortalInfoRow("处理记录", "${entry.field("deciderName")}（$decidedAt）")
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

                    PlanPage.Create, PlanPage.Edit -> {
                        val currentForm = formState
                        val currentOptions = formOptions
                        if (currentForm == null || currentOptions == null) {
                            if (!loading) {
                                OutlinedButton(onClick = { reload++ }, enabled = !busy) { Text("重新加载表单") }
                            }
                        } else {
                            PlanFormView(
                                state = currentForm,
                                options = currentOptions,
                                busy = busy,
                                onChange = { formState = it },
                                onSubmit = { submitCreateOrPreview() },
                            )
                        }
                    }

                    PlanPage.Preview -> {
                        val currentPreview = previewData
                        if (currentPreview != null) {
                            PlanPreviewView(
                                preview = currentPreview,
                                busy = busy,
                                onOpenLinked = { kind, id -> linked = LinkedRecord(kind, id) },
                                onConfirm = { confirmRevise() },
                            )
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
