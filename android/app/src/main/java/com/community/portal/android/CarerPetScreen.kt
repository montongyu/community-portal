package com.community.portal.android

import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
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

private enum class CarerListSection(val label: String) {
    Tasks("照护需求"),
    Visits("到场核验"),
}

private enum class CarerTab(val label: String) {
    Care("基础信息"),
    Applications("申请与沟通"),
    Reschedule("改约申请"),
    Refusal("拒绝派单"),
    Visit("回执与清单"),
}

private enum class CarerListFilter(val label: String, val query: String) {
    All("全部", ""),
    Open("可申请", "&state=OPEN"),
    Applied("我已申请", "&work=applications"),
    Visits("待履约", "&work=visits"),
    Reschedule("待改约", "&work=reschedule"),
    Verified("已验收", "&state=VERIFIED"),
}

@Composable
internal fun CarerPetScreen(
    api: AccountApi,
    onBack: () -> Unit,
    onExpired: () -> Unit,
    initialId: Long? = null,
) {
    val scope = rememberCoroutineScope()
    val listScroll = rememberScrollState()
    var selectedId by remember(initialId) { mutableLongStateOf(initialId ?: 0L) }
    var listSection by remember { mutableStateOf(CarerListSection.Tasks) }
    var visitTaskId by remember { mutableStateOf<Long?>(null) }
    var activeTab by remember(selectedId) { mutableStateOf(CarerTab.Care) }
    var filter by remember { mutableStateOf(CarerListFilter.All) }
    var page by remember { mutableIntStateOf(1) }
    var listData by remember { mutableStateOf<JSONObject?>(null) }
    var qualBoard by remember { mutableStateOf<JSONObject?>(null) }
    var showQualPanel by remember { mutableStateOf(false) }
    val qualNotes = remember { mutableStateMapOf<String, String>() }
    var detailData by remember { mutableStateOf<JSONObject?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var notice by remember { mutableStateOf("") }

    // Detail inputs
    var applyStart by remember(selectedId) { mutableStateOf("09:30") }
    var applyNote by remember(selectedId) { mutableStateOf("") }
    val messageNotes = remember(selectedId) { mutableStateMapOf<Long, String>() }
    var newStart by remember(selectedId) { mutableStateOf(PortalDateTimeInput()) }
    var newEnd by remember(selectedId) { mutableStateOf(PortalDateTimeInput()) }
    var rescheduleReason by remember(selectedId) { mutableStateOf("") }
    val rescheduleDecisionNotes = remember(selectedId) { mutableStateMapOf<Long, String>() }
    var refuseReason by remember(selectedId) { mutableStateOf("") }
    var doorsOk by remember(selectedId) { mutableStateOf(true) }
    var petOk by remember(selectedId) { mutableStateOf(true) }
    var leaveNote by remember(selectedId) { mutableStateOf("") }
    var pickedPhotoUri by remember(selectedId) { mutableStateOf<Uri?>(null) }
    var photoPreview by remember { mutableStateOf<Pair<String, Bitmap>?>(null) }
    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) pickedPhotoUri = uri
    }

    fun problem(failure: Exception, fallback: String = "暂时无法连接服务器，请重试。"): String {
        if (failure is CancellationException) throw failure
        if (failure is ApiError && failure.code == "SESSION_EXPIRED") onExpired()
        return if (failure is ApiError) failure.message.orEmpty() else fallback
    }

    fun back() {
        if (saving) return
        if (initialId != null) {
            onBack()
            return
        }
        if (selectedId > 0L) {
            selectedId = 0L
            detailData = null
            error = ""
            notice = ""
            reload++
        } else {
            onBack()
        }
    }

    BackHandler { back() }

    LaunchedEffect(selectedId, reload, filter, page) {
        loading = true
        error = ""
        try {
            if (selectedId > 0L) {
                detailData = api.get("/staff/pets/$selectedId")
            } else {
                listData = api.get("/staff/pets?page=$page${filter.query}")
                qualBoard = runCatching { api.get("/staff/pets/qualifications") }.getOrNull()
            }
        } catch (failure: Exception) {
            error = problem(failure, "暂时无法加载照护任务，请刷新重试。")
        } finally {
            loading = false
        }
    }

    fun postDetailAction(path: String, body: JSONObject = JSONObject(), successText: String, onDone: () -> Unit = {}) {
        if (saving) return
        saving = true
        error = ""
        notice = ""
        scope.launch {
            try {
                detailData = api.send(path, "POST", body)
                notice = successText
                onDone()
            } catch (failure: Exception) {
                error = problem(failure)
            } finally {
                saving = false
            }
        }
    }

    fun submitQualification(kind: String, experience: String) {
        if (saving) return
        saving = true
        error = ""
        notice = ""
        scope.launch {
            try {
                qualBoard = api.send(
                    "/staff/pets/qualifications",
                    "POST",
                    JSONObject().put("kind", kind).put("experience", experience.trim()),
                )
                qualNotes.remove(kind)
                notice = "照护资格申请已提交管理员审核。"
            } catch (failure: Exception) {
                error = problem(failure)
            } finally {
                saving = false
            }
        }
    }

    val busy = loading || saving
    visitTaskId?.let { targetTaskId ->
        CareVisitTrailScreen(
            api = api,
            taskId = targetTaskId,
            carer = true,
            onBack = { visitTaskId = null; reload++ },
            onExpired = onExpired,
        )
        return
    }
    Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().imePadding()) {
            PortalTopBar(
                title = if (selectedId > 0L) "照护任务 #$selectedId" else "照护需求与任务",
                backLabel = if (initialId != null) "返回" else if (selectedId > 0L) "任务列表" else "工作台",
                onBack = ::back,
                busy = busy,
                actionLabel = "刷新",
                onAction = { error = ""; notice = ""; reload++ },
            )
            PortalPageTransition(selectedId > 0L, modifier = Modifier.weight(1f), forward = selectedId > 0L) { inDetail ->
                val pageScroll = if (!inDetail) listScroll else rememberScrollState()
                Column(
                    Modifier.fillMaxSize()
                        .verticalScroll(pageScroll)
                        .padding(horizontal = 16.dp, vertical = 14.dp)
                        .navigationBarsPadding(),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (error.isNotBlank()) PortalBanner(error, isError = true)
                    if (notice.isNotBlank()) PortalBanner(notice, isError = false)

                    if (!inDetail) {
                        PortalSegmentedTabs(
                            options = CarerListSection.entries.map { it to it.label },
                            selected = listSection,
                            onSelect = { listSection = it },
                            enabled = !busy,
                        )
                        PortalTabContent(listSection) { section ->
                            if (section == CarerListSection.Visits) {
                                CareVisitListContent(
                                    api = api,
                                    carer = true,
                                    refreshTick = reload,
                                    onOpenTask = { visitTaskId = it },
                                    onExpired = onExpired,
                                )
                            } else {
                                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        val qualItems = qualBoard?.optJSONArray("items")?.entries().orEmpty()
                        PortalCard {
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text("我的接单资格", style = MaterialTheme.typography.titleMedium)
                                TextButton(onClick = { showQualPanel = !showQualPanel }, enabled = !busy) {
                                    Text(if (showQualPanel) "收起" else "查看 / 申请资格")
                                }
                            }
                            if (qualItems.isNotEmpty()) {
                                Row(
                                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    qualItems.forEach { q ->
                                        val label = "${q.field("kindLabel")}：${q.field("statusLabel")}"
                                        val tone = when (q.field("status")) {
                                            "APPROVED" -> PortalTone.Success
                                            "PENDING" -> PortalTone.Warning
                                            "REJECTED" -> PortalTone.Danger
                                            else -> PortalTone.Neutral
                                        }
                                        StatusPill(label, tone)
                                    }
                                }
                            }
                            PortalExpandable(showQualPanel) {
                                Column(Modifier.padding(top = 6.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                qualItems.forEach { q ->
                                    val kind = q.field("kind")
                                    val status = q.field("status")
                                    val tone = when (status) {
                                        "APPROVED" -> PortalTone.Success
                                        "PENDING" -> PortalTone.Warning
                                        "REJECTED" -> PortalTone.Danger
                                        else -> PortalTone.Neutral
                                    }
                                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                    Row(
                                        Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text("${q.field("kindLabel")}类照护资格", style = MaterialTheme.typography.titleSmall)
                                        StatusPill(q.field("statusLabel"), tone)
                                    }
                                    if (q.field("experience").isNotBlank()) {
                                        PortalInfoRow("申请理由", q.field("experience"))
                                    }
                                    if (q.field("submittedAt").isNotBlank()) {
                                        PortalInfoRow("提交时间", q.field("submittedAt"))
                                    }
                                    val reviews = q.optJSONArray("reviews")?.entries().orEmpty()
                                    reviews.forEach { r ->
                                        PortalInfoRow("审核记录", "${r.field("label")} · ${r.field("reviewer")}（${r.field("reviewedAt")}）")
                                        if (r.field("note").isNotBlank()) {
                                            PortalInfoRow("审核意见", r.field("note"))
                                        }
                                    }
                                    if (q.optBoolean("canSubmit", false)) {
                                        val draft = qualNotes[kind] ?: q.field("experience")
                                        OutlinedTextField(
                                            value = draft,
                                            onValueChange = { qualNotes[kind] = it },
                                            modifier = Modifier.fillMaxWidth(),
                                            enabled = !busy,
                                            label = { Text("${q.field("kindLabel")}照护经验与申请理由 *") },
                                        )
                                        Button(
                                            onClick = { submitQualification(kind, draft) },
                                            enabled = !busy && draft.isNotBlank(),
                                            modifier = Modifier.fillMaxWidth(),
                                        ) { Text(if (status == "REJECTED") "修改后重新申请" else "提交资格申请") }
                                    }
                                }
                                }
                            }
                        }

                        PortalSegmentedTabs(
                            options = CarerListFilter.entries.map { it to it.label },
                            selected = filter,
                            onSelect = { item ->
                                if (filter != item) {
                                    filter = item
                                    page = 1
                                }
                            },
                            enabled = !busy,
                            scrollable = true,
                        )

                        val rows = listData?.optJSONArray("entries")?.entries().orEmpty()
                        if (listData != null && rows.isEmpty()) PortalEmptyCard("当前筛选下暂无宠物照护任务。")
                        rows.forEach { row ->
                            val id = row.optLong("id")
                            val otherSelected = row.optBoolean("otherSelected", false)
                            val applied = row.optBoolean("applied", false)
                            val statusText = row.field("status")
                            val pillTone = if (otherSelected) PortalTone.Neutral
                            else if (row.field("state") == "OPEN" && applied) PortalTone.Primary
                            else statusTone(statusText)
                            PortalCard(onClick = { if (!busy) selectedId = id }) {
                                Row(
                                    Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        "照护 #$id · ${row.field("kind")}",
                                        style = MaterialTheme.typography.titleMedium,
                                        modifier = Modifier.weight(1f),
                                    )
                                    StatusPill(statusText, pillTone)
                                }
                                if (row.field("communityName").isNotBlank()) {
                                    Text(
                                        "${row.field("communityName")} · 预计 ${row.optInt("duration")} 分钟",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                Text(
                                    "${row.field("start")} 至 ${row.field("end")}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text(row.field("services"), style = MaterialTheme.typography.bodySmall)
                                    Text(
                                        "¥${row.field("fee")} / ${row.field("feeBasis")}",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                }
                            }
                        }
                        val lastPage = listData?.optInt("lastPage", 1) ?: 1
                        if (lastPage > 1) {
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                TextButton(onClick = { page-- }, enabled = !busy && page > 1) { Text("上一页") }
                                Text("$page / $lastPage")
                                TextButton(onClick = { page++ }, enabled = !busy && page < lastPage) { Text("下一页") }
                            }
                        }
                                }
                            }
                        }
                    } else {
                        val d = detailData
                        if (d != null) {
                            val task = d.getJSONObject("task")
                            val state = task.field("state")
                            val selectedCarer = d.optBoolean("selectedCarer", false)
                            val otherSelected = d.optBoolean("otherCarerSelected", false)
                            val progressState = d.field("progressState").ifBlank { task.field("status") }
                            val progressTone = if (otherSelected) PortalTone.Neutral else statusTone(progressState)

                            PortalCard {
                                Row(
                                    Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        "照护 #${task.optLong("id")} · ${task.field("kind")}",
                                        style = MaterialTheme.typography.titleLarge,
                                        modifier = Modifier.weight(1f).padding(end = 8.dp),
                                    )
                                    StatusPill(progressState, progressTone)
                                }
                            }
                            if (otherSelected) {
                                PortalBanner(
                                    d.field("progressDetail").ifBlank { "雇主已同意其他照护者的申请，您本次申请未中选。" },
                                    isError = false,
                                )
                            }

                            PortalSegmentedTabs(
                                options = CarerTab.entries.map { it to it.label },
                                selected = activeTab,
                                onSelect = { activeTab = it },
                                enabled = !busy,
                                scrollable = true,
                            )

                            PortalTabContent(activeTab) { currentTab ->
                            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            when (currentTab) {
                                CarerTab.Care -> {
                                    if (!otherSelected && d.field("progressDetail").isNotBlank()) {
                                        PortalCard {
                                            Text(progressState, style = MaterialTheme.typography.titleMedium)
                                            Text(d.field("progressDetail"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                    }
                                    PortalCard {
                                        Text("照护需求", style = MaterialTheme.typography.titleMedium)
                                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                        if (task.field("communityName").isNotBlank()) PortalInfoRow("所属社区", task.field("communityName"))
                                        PortalInfoRow("可到访时段", "${task.field("start")} 至 ${task.field("end")}")
                                        PortalInfoRow("预计时长", "${task.optInt("duration")} 分钟")
                                        PortalInfoRow("基础清单", task.field("services"))
                                        PortalInfoRow("服务报酬", "¥${task.field("fee")} / ${task.field("feeBasis")}")
                                        PortalInfoRow("结算状态", d.field("settlementLabel"))
                                        if (d.field("petName").isNotBlank()) PortalInfoRow("家庭宠物", d.field("petName"))
                                        if (d.field("petNotes").isNotBlank()) PortalInfoRow("档案备注", d.field("petNotes"))
                                    }
                                    d.optJSONObject("agreement")?.let { ag ->
                                        PortalCard {
                                            Text("照护约定第 ${ag.optInt("version")} 版", style = MaterialTheme.typography.titleMedium)
                                            PortalInfoRow("约定时间", "${ag.field("start")} 至 ${ag.field("end")}")
                                            PortalInfoRow("清单内容", ag.field("checklistSnapshot"))
                                            PortalInfoRow("照护卡", ag.field("careSnapshot"))
                                            PortalInfoRow("服务报酬", "¥${ag.field("fee")} / ${ag.field("feeBasis")}")
                                            if (ag.optBoolean("carerConfirmed", false)) {
                                                Text("历史记录：照护者曾确认此约定。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                            }
                                        }
                                    }
                                    if (d.optBoolean("accessClosed", false)) {
                                        PortalBanner("照护已结束，本次临时入户信息访问已关闭。", isError = false)
                                    } else if (d.field("accessTitle").isNotBlank() || d.field("contact").isNotBlank()) {
                                        PortalCard {
                                            Text(d.field("accessTitle").ifBlank { "入户与交接" }, style = MaterialTheme.typography.titleMedium)
                                            if (state == "OPEN") {
                                                Text("请双方自行联系沟通，确认后由雇主同意照护申请。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                            }
                                            if (d.field("address").isNotBlank()) PortalInfoRow("入户地址", d.field("address"))
                                            if (d.field("contact").isNotBlank()) PortalInfoRow("联系方式", d.field("contact"))
                                            if (d.field("handover").isNotBlank()) PortalInfoRow("交接说明", d.field("handover"))
                                        }
                                    }
                                    val keys = d.optJSONArray("keys")?.entries().orEmpty()
                                    if (keys.isNotEmpty() || d.optBoolean("canReceiveKey", false) || d.optBoolean("canReturnKey", false)) {
                                        PortalCard {
                                            Text("实体钥匙交接", style = MaterialTheme.typography.titleMedium)
                                            keys.forEach { k ->
                                                PortalInfoRow(
                                                    "第 ${k.optInt("handoverRound")} 次 · ${k.field("name")}",
                                                    "确认${k.field("label")} · ${k.field("at")}",
                                                )
                                            }
                                            if (d.optBoolean("keysPending", false)) {
                                                Text("钥匙交接待核对，双方确认归还后可由雇主验收。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                                            }
                                            if (d.optBoolean("canReceiveKey", false)) {
                                                OutlinedButton(
                                                    onClick = { postDetailAction("/staff/pets/$selectedId/keys/RECEIVE", JSONObject(), "已确认领取实体钥匙。") },
                                                    enabled = !busy,
                                                    modifier = Modifier.fillMaxWidth(),
                                                ) { Text("确认领取实体钥匙") }
                                            }
                                            if (d.optBoolean("canReturnKey", false)) {
                                                OutlinedButton(
                                                    onClick = { postDetailAction("/staff/pets/$selectedId/keys/RETURN", JSONObject(), "已确认归还实体钥匙。") },
                                                    enabled = !busy,
                                                    modifier = Modifier.fillMaxWidth(),
                                                ) { Text("确认归还实体钥匙") }
                                            }
                                        }
                                    }
                                    PetExtraSection(api, selectedId, isResident = false, onExpired = onExpired)
                                }

                                CarerTab.Applications -> {
                                    PortalCard {
                                        Text("本类别申请资格", style = MaterialTheme.typography.titleMedium)
                                        StatusPill(d.field("qualificationLabel"), statusTone(d.field("qualificationLabel")))
                                        if (d.field("applyHint").isNotBlank()) {
                                            Text(d.field("applyHint"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                    }
                                    if (d.optBoolean("canApply", false)) {
                                        PortalCard {
                                            Text("申请接单", style = MaterialTheme.typography.titleMedium)
                                            PortalTimeChoice("可上门时间", applyStart, !busy) { applyStart = it }
                                            OutlinedTextField(applyNote, { applyNote = it }, Modifier.fillMaxWidth(), enabled = !busy, label = { Text("接单说明 *") })
                                            Button(
                                                onClick = {
                                                    postDetailAction(
                                                        "/staff/pets/$selectedId/apply",
                                                        JSONObject().put("startTime", applyStart.trim()).put("note", applyNote.trim()),
                                                        "已提交接单申请。",
                                                    ) { applyNote = "" }
                                                },
                                                enabled = !busy && applyStart.isNotBlank() && applyNote.isNotBlank(),
                                                modifier = Modifier.fillMaxWidth(),
                                            ) { Text("提交接单申请") }
                                        }
                                    }
                                    val apps = d.optJSONArray("applications")?.entries().orEmpty()
                                    if (apps.isEmpty() && !d.optBoolean("canApply", false)) {
                                        PortalEmptyCard("暂无您的申请记录。")
                                    }
                                    apps.forEach { app ->
                                        val appId = app.optLong("id")
                                        val statusLabel = app.field("statusLabel")
                                        PortalCard {
                                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                                Text("${app.field("displayName")}的申请", style = MaterialTheme.typography.titleMedium)
                                                StatusPill(
                                                    statusLabel,
                                                    if (app.optBoolean("chosen", false)) PortalTone.Success
                                                    else if (statusLabel == "雇主已同意他人申请") PortalTone.Neutral
                                                    else PortalTone.Primary,
                                                )
                                            }
                                            PortalInfoRow("申请时段", "${app.field("start")} 至 ${app.field("end")}")
                                            if (app.field("appliedAt").isNotBlank()) PortalInfoRow("提交时间", app.field("appliedAt"))
                                            PortalInfoRow("申请说明", app.field("note"))
                                            if (app.field("experience").isNotBlank()) PortalInfoRow("照护经验", app.field("experience"))
                                            if (app.field("meetingLabel").isNotBlank()) {
                                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                                Text("历史会面记录 · ${app.field("meetingLabel")} · ${app.field("meetingTime")}", style = MaterialTheme.typography.labelLarge)
                                                if (app.field("meetingNote").isNotBlank()) Text(app.field("meetingNote"), style = MaterialTheme.typography.bodySmall)
                                                Text(
                                                    "雇主登记 ${if (app.optBoolean("ownerMet")) "有" else "无"} · 照护者登记 ${if (app.optBoolean("carerMet")) "有" else "无"}",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                )
                                            }
                                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                            Text("任务内沟通", style = MaterialTheme.typography.titleSmall)
                                            val msgs = app.optJSONArray("messages")?.entries().orEmpty()
                                            if (msgs.isEmpty()) Text("暂无沟通消息。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                            msgs.forEach { m ->
                                                Text("${m.field("name")} · ${m.field("at")}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                                Text(m.field("note"), style = MaterialTheme.typography.bodySmall)
                                            }
                                            if (app.optBoolean("canMessage", false)) {
                                                val msgDraft = messageNotes[appId].orEmpty()
                                                OutlinedTextField(
                                                    value = msgDraft,
                                                    onValueChange = { messageNotes[appId] = it },
                                                    modifier = Modifier.fillMaxWidth(),
                                                    enabled = !busy,
                                                    label = { Text("发送沟通消息") },
                                                )
                                                OutlinedButton(
                                                    onClick = {
                                                        postDetailAction(
                                                            "/staff/pets/$selectedId/applications/$appId/message",
                                                            JSONObject().put("note", msgDraft.trim()),
                                                            "沟通消息已发送。",
                                                        ) { messageNotes.remove(appId) }
                                                    },
                                                    enabled = !busy && msgDraft.isNotBlank(),
                                                    modifier = Modifier.fillMaxWidth(),
                                                ) { Text("发送沟通消息") }
                                            }
                                        }
                                    }
                                }

                                CarerTab.Reschedule -> {
                                    d.optJSONObject("agreement")?.let { ag ->
                                        PortalCard {
                                            Text("当前预约", style = MaterialTheme.typography.titleMedium)
                                            Text("${ag.field("start")} 至 ${ag.field("end")}")
                                            Text("新时间生效前，按当前预约办理。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                    }
                                    val resc = d.optJSONObject("rescheduling")
                                    val canPropose = resc?.optBoolean("canPropose", false) == true
                                    val rescHistory = resc?.optJSONArray("history")?.entries().orEmpty()
                                    if (canPropose) {
                                        val startsAt = newStart.timestamp()
                                        val endsAt = newEnd.timestamp()
                                        val validInterval = startsAt != null && endsAt != null && endsAt.isAfter(startsAt)
                                        PortalCard {
                                            Text("提出单次改约", style = MaterialTheme.typography.titleMedium)
                                            PortalDateTimeChoice("新到访开始", newStart, !busy) { newStart = it }
                                            PortalDateTimeChoice("新窗口结束", newEnd, !busy) { newEnd = it }
                                            if (startsAt != null && endsAt != null && !validInterval) {
                                                Text("结束时间须晚于开始时间。", color = MaterialTheme.colorScheme.error)
                                            }
                                            OutlinedTextField(rescheduleReason, { rescheduleReason = it }, Modifier.fillMaxWidth(), enabled = !busy, label = { Text("改约原因 *") })
                                            Button(
                                                onClick = {
                                                    postDetailAction(
                                                        "/staff/pets/$selectedId/reschedule",
                                                        JSONObject()
                                                            .put("start", startsAt.toString())
                                                            .put("end", endsAt.toString())
                                                            .put("reason", rescheduleReason.trim()),
                                                        "改约申请已提交，新时间生效前仍按原预约办理。",
                                                    ) {
                                                        newStart = PortalDateTimeInput()
                                                        newEnd = PortalDateTimeInput()
                                                        rescheduleReason = ""
                                                    }
                                                },
                                                enabled = !busy && validInterval && rescheduleReason.isNotBlank(),
                                                modifier = Modifier.fillMaxWidth(),
                                            ) { Text("提出单次改约") }
                                        }
                                    }
                                    if (!canPropose && rescHistory.isEmpty()) {
                                        PortalEmptyCard(
                                            if (otherSelected) "本次申请未中选，无法发起或办理改约。" else "暂无可办理的改约申请。",
                                        )
                                    }
                                    rescHistory.forEach { ch ->
                                        val changeId = ch.optLong("id")
                                        PortalCard {
                                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                                Text("改约 #$changeId", style = MaterialTheme.typography.titleMedium)
                                                StatusPill(ch.field("status"), statusTone(ch.field("status")))
                                            }
                                            PortalInfoRow("原约定", "${ch.field("oldStart")} 至 ${ch.field("oldEnd")}")
                                            PortalInfoRow("拟议时段", "${ch.field("start")} 至 ${ch.field("end")}")
                                            PortalInfoRow("提出人", "${ch.field("proposer")} · ${ch.field("reason")}")
                                            if (ch.field("responder").isNotBlank()) {
                                                PortalInfoRow("处理记录", "${ch.field("responder")}（${ch.field("decidedAt")}）· ${ch.field("note")}")
                                            }
                                            val canDecide = ch.optBoolean("canDecide", false)
                                            val canWithdraw = ch.optBoolean("canWithdraw", false)
                                            if (canDecide || canWithdraw) {
                                                val decNote = rescheduleDecisionNotes[changeId].orEmpty()
                                                OutlinedTextField(decNote, { rescheduleDecisionNotes[changeId] = it }, Modifier.fillMaxWidth(), enabled = !busy, label = { Text("处理说明 *") })
                                                if (canDecide) {
                                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                        Button(
                                                            onClick = {
                                                                postDetailAction(
                                                                    "/staff/pets/$selectedId/reschedule/$changeId",
                                                                    JSONObject().put("decision", "ACCEPTED").put("note", decNote.trim()),
                                                                    "已确认新时段。",
                                                                ) { rescheduleDecisionNotes.remove(changeId) }
                                                            },
                                                            enabled = !busy && decNote.isNotBlank(),
                                                            modifier = Modifier.weight(1f),
                                                        ) { Text("确认新时段") }
                                                        OutlinedButton(
                                                            onClick = {
                                                                postDetailAction(
                                                                    "/staff/pets/$selectedId/reschedule/$changeId",
                                                                    JSONObject().put("decision", "REJECTED").put("note", decNote.trim()),
                                                                    "已拒绝改约。",
                                                                ) { rescheduleDecisionNotes.remove(changeId) }
                                                            },
                                                            enabled = !busy && decNote.isNotBlank(),
                                                            modifier = Modifier.weight(1f),
                                                        ) { Text("拒绝改约") }
                                                    }
                                                }
                                                if (canWithdraw) {
                                                    OutlinedButton(
                                                        onClick = {
                                                            postDetailAction(
                                                                "/staff/pets/$selectedId/reschedule/$changeId",
                                                                JSONObject().put("decision", "WITHDRAWN").put("note", decNote.trim()),
                                                                "已撤回改约申请。",
                                                            ) { rescheduleDecisionNotes.remove(changeId) }
                                                        },
                                                        enabled = !busy && decNote.isNotBlank(),
                                                        modifier = Modifier.fillMaxWidth(),
                                                    ) { Text("撤回改约") }
                                                }
                                            }
                                        }
                                    }
                                }

                                CarerTab.Refusal -> {
                                    val refusalRows = d.optJSONArray("refusals")?.entries().orEmpty()
                                    val canRefuse = d.optBoolean("canRefuse", false)
                                    if (!canRefuse && refusalRows.isEmpty()) {
                                        PortalEmptyCard(
                                            if (otherSelected) "本次申请未中选，无法提交拒绝派单申请。" else "暂无拒绝派单申请记录。",
                                        )
                                    }
                                    if (canRefuse) {
                                        PortalCard {
                                            Text("申请拒绝派单", style = MaterialTheme.typography.titleMedium)
                                            Text("提交后由社区管理员审核，原预约在审核前继续按当前状态办理。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                            OutlinedTextField(refuseReason, { refuseReason = it }, Modifier.fillMaxWidth(), enabled = !busy, label = { Text("无法履约原因 *") })
                                            OutlinedButton(
                                                onClick = {
                                                    postDetailAction(
                                                        "/staff/pets/$selectedId/refusals",
                                                        JSONObject().put("reason", refuseReason.trim()),
                                                        "拒绝派单申请已提交管理员审核。",
                                                    ) { refuseReason = "" }
                                                },
                                                enabled = !busy && refuseReason.isNotBlank(),
                                                modifier = Modifier.fillMaxWidth(),
                                            ) { Text("提交拒绝派单申请") }
                                        }
                                    }
                                    refusalRows.forEach { ref ->
                                        PortalCard {
                                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                                Text("拒绝派单 #${ref.optLong("id")}", style = MaterialTheme.typography.titleMedium)
                                                StatusPill(ref.field("status"), statusTone(ref.field("status")))
                                            }
                                            PortalInfoRow("申请理由", ref.field("reason"))
                                            PortalInfoRow("提交时间", ref.field("submittedAt"))
                                            if (ref.field("reviewedAt").isNotBlank()) {
                                                PortalInfoRow("审核人员", "${ref.field("reviewer")} · ${ref.field("reviewedAt")}")
                                                if (ref.field("reviewNote").isNotBlank()) PortalInfoRow("处理意见", ref.field("reviewNote"))
                                            }
                                        }
                                    }
                                }

                                CarerTab.Visit -> {
                                    if (d.optBoolean("canArrive", false)) {
                                        PortalCard {
                                            Text("上门履约", style = MaterialTheme.typography.titleMedium)
                                            Button(
                                                onClick = { postDetailAction("/staff/pets/$selectedId/arrive", JSONObject(), "已登记到达。") },
                                                enabled = !busy,
                                                modifier = Modifier.fillMaxWidth(),
                                            ) { Text("登记到达") }
                                        }
                                    }
                                    val checklist = d.optJSONArray("checklist")?.entries().orEmpty()
                                    if (checklist.isNotEmpty()) {
                                        PortalCard {
                                            Text("照护清单", style = MaterialTheme.typography.titleMedium)
                                            checklist.forEach { item ->
                                                val doneAt = item.field("doneAt")
                                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                                    Column(Modifier.weight(1f)) {
                                                        Text(item.field("label"), style = MaterialTheme.typography.bodyMedium)
                                                        if (doneAt.isNotBlank()) Text("完成于 $doneAt", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                                    }
                                                    if (doneAt.isNotBlank()) {
                                                        StatusPill("已完成", PortalTone.Success)
                                                    } else if (d.optBoolean("canCheck", false)) {
                                                        OutlinedButton(
                                                            onClick = { postDetailAction("/staff/pets/$selectedId/checklist/${item.field("id")}", JSONObject(), "已完成「${item.field("label")}」。") },
                                                            enabled = !busy,
                                                        ) { Text("标记完成") }
                                                    } else {
                                                        StatusPill("待完成", PortalTone.Neutral)
                                                    }
                                                }
                                            }
                                        }
                                    }
                                    if (selectedCarer && state == "ARRIVED") {
                                        if (!d.optBoolean("allChecklistDone", false)) {
                                            PortalBanner("请先完成上方全部照护清单事项，完成后可提交离开检查与回执。", isError = false)
                                        } else if (d.optBoolean("canLeave", false)) {
                                            PortalCard {
                                                Text("提交离开检查与回执", style = MaterialTheme.typography.titleMedium)
                                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                                    Text("已确认门窗锁好", style = MaterialTheme.typography.bodyMedium)
                                                    Switch(checked = doorsOk, onCheckedChange = { doorsOk = it }, enabled = !busy)
                                                }
                                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                                    Text("已确认宠物安全无异常", style = MaterialTheme.typography.bodyMedium)
                                                    Switch(checked = petOk, onCheckedChange = { petOk = it }, enabled = !busy)
                                                }
                                                OutlinedTextField(leaveNote, { leaveNote = it }, Modifier.fillMaxWidth(), enabled = !busy, label = { Text("离场照护回执说明 *") })
                                                OutlinedButton(
                                                    onClick = { photoPicker.launch("image/*") },
                                                    enabled = !busy,
                                                    modifier = Modifier.fillMaxWidth(),
                                                ) { Text(if (pickedPhotoUri == null) "选择回执现场照片（可选）" else "已选回执照片 · 点击重选") }
                                                Button(
                                                    onClick = {
                                                        saving = true
                                                        error = ""
                                                        notice = ""
                                                        scope.launch {
                                                            try {
                                                                detailData = api.submitStaffDish(
                                                                    "/staff/pets/$selectedId/leave",
                                                                    mapOf(
                                                                        "doors" to doorsOk.toString(),
                                                                        "petSafe" to petOk.toString(),
                                                                        "note" to leaveNote.trim(),
                                                                    ),
                                                                    pickedPhotoUri,
                                                                )
                                                                leaveNote = ""
                                                                pickedPhotoUri = null
                                                                notice = "已提交离场回执。"
                                                            } catch (failure: Exception) {
                                                                error = problem(failure)
                                                            } finally {
                                                                saving = false
                                                            }
                                                        }
                                                    },
                                                    enabled = !busy && leaveNote.isNotBlank() && doorsOk && petOk,
                                                    modifier = Modifier.fillMaxWidth(),
                                                ) { Text("提交离开检查与回执") }
                                            }
                                        }
                                    }
                                    if (d.field("receipt").isNotBlank() || d.optBoolean("hasPhoto", false)) {
                                        PortalCard {
                                            Text("照护回执记录", style = MaterialTheme.typography.titleMedium)
                                            if (d.field("receipt").isNotBlank()) PortalInfoRow("回执说明", d.field("receipt"))
                                            if (d.optBoolean("hasPhoto", false)) {
                                                CarerPetPhoto(api, selectedId, reload, onExpired) { bmp ->
                                                    photoPreview = "照护回执照片" to bmp
                                                }
                                            }
                                        }
                                    }
                                    val history = d.optJSONArray("history")?.entries().orEmpty()
                                    if (history.isNotEmpty()) {
                                        PortalCard {
                                            Text("完整履约历史", style = MaterialTheme.typography.titleMedium)
                                            history.forEachIndexed { idx, ev ->
                                                if (idx > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                                Text(ev.field("note"), style = MaterialTheme.typography.titleSmall)
                                                Text(
                                                    "${ev.field("actorName")} · ${ev.field("occurredAt")}",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                )
                                            }
                                        }
                                    }
                                    if (checklist.isEmpty() && history.isEmpty() && !d.optBoolean("canArrive", false)) {
                                        PortalEmptyCard(
                                            if (otherSelected) "本次申请未中选，无法查看或办理履约清单。" else "暂无可查看的照护回执与清单。",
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
    }

    photoPreview?.let { (label, bmp) ->
        AlertDialog(
            onDismissRequest = { photoPreview = null },
            title = { Text(label) },
            text = {
                Image(
                    bmp.asImageBitmap(),
                    contentDescription = label,
                    modifier = Modifier.fillMaxWidth().heightIn(max = 420.dp),
                    contentScale = ContentScale.Fit,
                )
            },
            confirmButton = { TextButton(onClick = { photoPreview = null }) { Text("关闭") } },
        )
    }
}

@Composable
private fun CarerPetPhoto(
    api: AccountApi,
    taskId: Long,
    refreshKey: Int,
    onExpired: () -> Unit,
    onClick: (Bitmap) -> Unit,
) {
    var bitmap by remember(taskId) { mutableStateOf<Bitmap?>(null) }
    var loading by remember(taskId) { mutableStateOf(true) }
    var failed by remember(taskId) { mutableStateOf(false) }
    var attempt by remember(taskId) { mutableIntStateOf(0) }
    LaunchedEffect(api, taskId, refreshKey, attempt) {
        bitmap = null
        loading = true
        failed = false
        try {
            bitmap = api.staffPetPhoto(taskId)
            failed = bitmap == null
        } catch (failure: CancellationException) {
            throw failure
        } catch (failure: Exception) {
            if (failure is ApiError && failure.code == "SESSION_EXPIRED") onExpired()
            failed = true
        } finally {
            loading = false
        }
    }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("回执现场照片（点击放大）", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
        bitmap?.let { bmp ->
            Image(
                bmp.asImageBitmap(),
                contentDescription = "回执现场照片",
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 140.dp, max = 230.dp)
                    .clip(MaterialTheme.shapes.medium)
                    .clickable { onClick(bmp) },
            )
        }
        if (failed) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("照片加载失败", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                TextButton(onClick = { attempt++ }) { Text("重试") }
            }
        }
    }
}
