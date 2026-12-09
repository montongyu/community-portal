package com.community.portal.android

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.json.JSONObject

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AdminExtraWorkScreen(
    api: AccountApi,
    module: StaffModule,
    onBack: () -> Unit,
    onExpired: () -> Unit,
    initialId: Long? = null,
    queueState: String? = null,
    reviewId: Long? = null,
    onOpenReminder: (() -> Unit)? = null,
    onOpenBillIssue: (() -> Unit)? = null,
    onOpenBusinessOrigin: (() -> Unit)? = null,
) {
    val scope = rememberCoroutineScope()
    val scroll = rememberScrollState()
    var selectedId by remember(module, initialId) { mutableLongStateOf(initialId ?: 0L) }
    var listData by remember { mutableStateOf<JSONObject?>(null) }
    var incidentFilter by remember { mutableStateOf(AdminIncidentFilter()) }
    var appliedIncidentFilter by remember { mutableStateOf(AdminIncidentFilter()) }
    var loadedIncidentFilter by remember { mutableStateOf<AdminIncidentFilter?>(null) }
    var incidentFiltersExpanded by remember { mutableStateOf(false) }
    var detailData by remember { mutableStateOf<JSONObject?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var notice by remember { mutableStateOf("") }
    var noteInput by remember { mutableStateOf("") }
    var extraInput by remember { mutableStateOf("") }
    var sourceReminderId by remember { mutableLongStateOf(0L) }
    var sourceBillIssue by remember { mutableStateOf<JSONObject?>(null) }
    var showOriginLookup by remember { mutableStateOf(false) }
    var businessOrigin by remember { mutableStateOf<BusinessIncidentOrigin?>(null) }
    var incidentPhoto by remember(selectedId) { mutableStateOf<Bitmap?>(null) }
    val incidentScroll = key(selectedId) { rememberScrollState() }

    businessOrigin?.let { origin ->
        val returnToIncident: () -> Unit = { businessOrigin = null; reload++ }
        if (origin.source == "REPAIR") {
            StaffWorkScreen(api, StaffModule.AdminRepairs, returnToIncident, onExpired, initialId = origin.id)
        } else {
            AdminIncidentOriginScreen(api, emptyList(), returnToIncident, onExpired, initialOrigin = origin,
                returnToIncidentId = selectedId)
        }
        return
    }

    val sources = if (module == StaffModule.AdminIncidents) {
        listData?.optJSONObject("filters")?.optJSONArray("sources")?.entries().orEmpty()
            .filter { it.field("id") != "UTILITY_MANUAL" }
            .map { it.field("id") to it.field("label") }
    } else emptyList()
    if (showOriginLookup) {
        AdminIncidentOriginScreen(api, sources, onBack = {
            showOriginLookup = false
        }, onExpired = onExpired)
        return
    }

    sourceBillIssue?.let { origin ->
        val returnToIncident: () -> Unit = { sourceBillIssue = null; reload++ }
        AdminBillsScreen(api, returnToIncident, onExpired, initialId = origin.getLong("billId"),
            initialIssueId = origin.getLong("issueId"), returnToIncidentId = selectedId)
        return
    }

    if (sourceReminderId > 0L) {
        val returnToIncident: () -> Unit = {
            sourceReminderId = 0L
            reload++
        }
        AdminRemindersScreen(api, returnToIncident, onExpired, initialId = sourceReminderId,
            onOpenIncident = returnToIncident)
        return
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
            noteInput = ""
            extraInput = ""
            error = ""
            notice = ""
            reload++
        } else {
            onBack()
        }
    }

    BackHandler { back() }

    LaunchedEffect(module, selectedId, reload, appliedIncidentFilter) {
        loading = true
        error = ""
        try {
            if (selectedId > 0L) {
                detailData = when (module) {
                    StaffModule.AdminIncidents -> api.get("/admin/incidents/$selectedId")
                    StaffModule.AdminPartners -> api.get("/admin/partners/$selectedId")
                    else -> null
                }
            } else {
                listData = when (module) {
                    StaffModule.AdminIncidents -> {
                        val requested = appliedIncidentFilter
                        val data = api.get(requested.path())
                        loadedIncidentFilter = requested
                        data
                    }
                    StaffModule.AdminPetQualifications -> api.get("/admin/pets/qualifications")
                    StaffModule.AdminPetRefusals -> api.get("/admin/pets/refusals")
                    StaffModule.AdminCatalog -> api.get("/admin/catalog")
                    StaffModule.AdminPartners -> api.get("/admin/partners?page=1")
                    StaffModule.AdminHandoffs -> api.get("/admin/households/handoffs")
                    StaffModule.AdminHouseholdAudit, StaffModule.AdminUtilityLinks -> api.get("/admin/households/audit")
                    StaffModule.AdminReports -> api.get("/admin/square/reports")
                    else -> null
                }
            }
        } catch (failure: Exception) {
            error = problem(failure)
        } finally {
            loading = false
        }
    }

    fun submit(path: String, body: JSONObject, okMsg: String, updateList: Boolean = false,
        onSaved: () -> Unit = {}) {
        if (loading || saving) return
        saving = true
        error = ""
        notice = ""
        scope.launch {
            try {
                val res = api.send(path, "POST", body)
                if (updateList) listData = res else detailData = res
                noteInput = ""
                extraInput = ""
                notice = okMsg
                onSaved()
            } catch (failure: Exception) {
                error = problem(failure, "提交失败，请检查输入。")
            } finally {
                saving = false
            }
        }
    }

    fun loadIncidentPhoto(id: Long) {
        if (loading || saving) return
        saving = true
        error = ""
        scope.launch {
            try {
                incidentPhoto = api.incidentAttachment(id, administrator = true)
                if (incidentPhoto == null) error = "无法读取异常附件。"
            } catch (failure: Exception) {
                error = problem(failure)
            } finally {
                saving = false
            }
        }
    }

    Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
    Column(Modifier.fillMaxSize().navigationBarsPadding().imePadding()) {
        PortalTopBar(
            title = if (selectedId > 0L) "${module.title} #$selectedId" else module.title,
            backLabel = if (initialId != null) "返回" else if (selectedId > 0L) "列表" else "工作台",
            onBack = ::back,
            busy = loading || saving,
            actionLabel = "刷新",
            onAction = { reload++ },
        )
        PortalPageTransition(selectedId > 0L, modifier = Modifier.weight(1f), forward = selectedId > 0L) { inDetail ->
        val pageScroll = if (!inDetail) scroll else incidentScroll
        Column(
            modifier = Modifier.fillMaxSize().verticalScroll(pageScroll).padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (notice.isNotEmpty()) PortalBanner(notice, isError = false)
            if (error.isNotEmpty()) PortalBanner(error, isError = true)

            if (inDetail && detailData != null) {
                val d = detailData!!
                when (module) {
                    StaffModule.AdminIncidents -> {
                        val inc = d.getJSONObject("incident")
                        PortalCard {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Text("${inc.field("sourceLabel")} · ${inc.field("categoryLabel")}", style = MaterialTheme.typography.titleMedium)
                                StatusPill(inc.field("statusLabel"), statusTone(inc.field("statusLabel")))
                            }
                            PortalInfoRow("严重程度", inc.field("severityLabel"))
                            PortalInfoRow("发现时间", inc.field("detectedAt"))
                            PortalInfoRow("处理人", inc.field("handler").ifBlank { "未分派" })
                            Text(inc.field("description"), style = MaterialTheme.typography.bodyMedium)
                            if (d.field("todo").isNotBlank()) PortalInfoRow("居民待办", d.field("todo"))
                            if (inc.field("result").isNotBlank()) PortalInfoRow("处理结果", inc.field("result"))
                            val reminderId = d.optLong("manualReminderId", 0L)
                            if (reminderId > 0L) {
                                OutlinedButton(enabled = !saving, onClick = {
                                    if (onOpenReminder != null) onOpenReminder() else sourceReminderId = reminderId
                                }) { Text("查看原提醒 #$reminderId") }
                            }
                            d.optJSONObject("billIssueOrigin")?.let { origin ->
                                OutlinedButton(enabled = !loading && !saving, onClick = {
                                    if (onOpenBillIssue != null) onOpenBillIssue() else sourceBillIssue = origin
                                }) { Text("查看原账单 · 第 " + origin.getInt("versionNo") + " 版") }
                            }
                            d.optJSONObject("businessOrigin")?.let { data ->
                                val source = data.field("source")
                                val originId = data.getLong("sourceId")
                                val label = when (source) {
                                    "REPAIR" -> "查看原工单"
                                    "MEAL" -> "查看原助餐订单"
                                    "PET" -> "查看原照护任务"
                                    "RECURRING" -> "查看原周期发生记录"
                                    else -> "查看原业务"
                                }
                                OutlinedButton(enabled = !loading && !saving, onClick = {
                                    if (source != "REPAIR" && onOpenBusinessOrigin != null) onOpenBusinessOrigin()
                                    else businessOrigin = BusinessIncidentOrigin(source, originId)
                                }) { Text("$label #$originId") }
                            }
                            if (d.optBoolean("hasAttachment")) {
                                OutlinedButton(enabled = !loading && !saving, onClick = {
                                    loadIncidentPhoto(inc.getLong("id"))
                                }) { Text("查看异常附件") }
                            }
                        }
                        AdminIncidentActions(d, !loading && !saving) { body, label, onSaved ->
                            submit("/admin/incidents/$selectedId/actions", body, "已登记 $label", onSaved = onSaved)
                        }
                        AdminIncidentTimeline(d.optJSONArray("events")?.entries().orEmpty())
                        if (inc.field("sourceLabel") == "宠物照护") {
                            AdminPetAppealSection(api, selectedId, onExpired)
                        }
                    }

                    StaffModule.AdminPartners -> {
                        val p = d.getJSONObject("partner")
                        val curStatus = p.field("status")
                        val cats = d.optJSONArray("categories")
                        val catText = if (cats != null && cats.length() > 0) (0 until cats.length()).joinToString("、") { cats.getString(it) } else "暂无"
                        PortalCard {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Text(p.field("displayName"), style = MaterialTheme.typography.titleMedium)
                                StatusPill(p.field("statusLabel"), if (curStatus == "ACTIVE") PortalTone.Success else PortalTone.Neutral)
                            }
                            PortalInfoRow("所属机构", p.field("organization").ifBlank { "未填写" })
                            PortalInfoRow("联系方式", p.field("contact").ifBlank { "未填写" })
                            PortalInfoRow("服务范围", p.field("coverage").ifBlank { "未填写" })
                            PortalInfoRow("收费说明", p.field("feeNotes").ifBlank { "未填写" })
                            PortalInfoRow("服务类目", catText)
                            PortalInfoRow("在办工单", "${d.optInt("inProgressCount", 0)} 单")
                        }
                        PortalCard {
                            Text("调整合作状态", style = MaterialTheme.typography.titleMedium)
                            OutlinedTextField(
                                value = noteInput,
                                onValueChange = { noteInput = it },
                                label = { Text("变更说明（可选）") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                                enabled = !saving,
                            )
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                listOf("ACTIVE" to "合作中", "SUSPENDED" to "暂停派单", "TERMINATED" to "终止合作").forEach { (st, lbl) ->
                                    if (curStatus == st) {
                                        Button(onClick = {}, enabled = false, modifier = Modifier.weight(1f)) { Text(lbl) }
                                    } else {
                                        OutlinedButton(
                                            onClick = {
                                                submit(
                                                    "/admin/partners/$selectedId/status",
                                                    JSONObject().put("status", st).put("note", noteInput),
                                                    "已更新状态为：$lbl",
                                                )
                                            },
                                            enabled = !saving,
                                            modifier = Modifier.weight(1f),
                                        ) { Text(lbl) }
                                    }
                                }
                            }
                        }
                    }

                    else -> Unit
                }
            } else if (listData != null) {
                val data = listData!!
                when (module) {
                    StaffModule.AdminIncidents -> {
                        if (sources.isNotEmpty()) {
                            OutlinedButton(enabled = !loading && !saving, onClick = { showOriginLookup = true }) {
                                Text("按编号查找原业务")
                            }
                        }
                        data.optJSONObject("filters")?.let { options ->
                            AdminIncidentFilters(options, incidentFilter, appliedIncidentFilter,
                                expanded = incidentFiltersExpanded, enabled = !loading && !saving,
                                onToggle = { incidentFiltersExpanded = !incidentFiltersExpanded },
                                onChange = { incidentFilter = it },
                                onApply = {
                                    appliedIncidentFilter = incidentFilter
                                    incidentFiltersExpanded = false
                                    reload++
                                },
                                onClear = {
                                    incidentFilter = AdminIncidentFilter()
                                    appliedIncidentFilter = incidentFilter
                                    incidentFiltersExpanded = false
                                    reload++
                                })
                        }
                        if (loadedIncidentFilter != appliedIncidentFilter) {
                            PortalEmptyCard("正在加载筛选结果…")
                        } else {
                        val incidents = data.optJSONArray("incidents")?.entries().orEmpty()
                        if (incidents.isEmpty()) PortalEmptyCard("暂无符合条件的异常。")
                        incidents.forEach { inc ->
                            PortalCard(onClick = { if (!loading) selectedId = inc.getLong("id") }) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    Text("#${inc.getLong("id")} · ${inc.field("categoryLabel")}", style = MaterialTheme.typography.titleMedium)
                                    StatusPill(inc.field("statusLabel"), statusTone(inc.field("statusLabel")))
                                }
                                val source = inc.field("sourceLabel") + inc.field("sourceId")
                                    .takeIf { it.isNotBlank() }?.let { " #$it" }.orEmpty()
                                PortalInfoRow("来源 / 等级", source + " · " + inc.field("severityLabel"))
                                PortalInfoRow("发现时间", inc.field("detectedAt"))
                                PortalInfoRow("负责人", inc.field("handler").ifBlank { "待分派" })
                                Text(inc.field("description"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        }
                    }

                    StaffModule.AdminPetQualifications -> {
                        val residentReqs = data.optJSONArray("residentRequests")?.entries().orEmpty()
                            .filter { queueState != "PENDING" || it.field("status") == "PENDING" }
                        val entries = data.optJSONArray("entries")?.entries().orEmpty()
                            .filter { queueState != "PENDING" || it.field("status") == "PENDING" }
                        var resUser by remember { mutableStateOf("") }
                        var resEvidence by remember { mutableStateOf("") }
                        var reqVerifyNote by remember { mutableStateOf("") }

                        var qualTab by remember { mutableStateOf("RESIDENT") }
                        PortalSegmentedTabs(
                            options = listOf(
                                "RESIDENT" to "居民核验(${residentReqs.size})",
                                "CARER" to "照护资格(${entries.size})",
                                "MANUAL" to "手动登记",
                            ),
                            selected = qualTab,
                            onSelect = { qualTab = it },
                            enabled = !saving,
                        )
                        PortalTabContent(qualTab) { tabKey ->
                            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                when (tabKey) {
                                    "RESIDENT" -> {
                                        if (residentReqs.isEmpty()) {
                                            PortalEmptyCard("暂无居民自主发起的住户核验申请。")
                                        } else {
                                            PortalCard {
                                                OutlinedTextField(
                                                    value = reqVerifyNote,
                                                    onValueChange = { reqVerifyNote = it },
                                                    label = { Text("核验依据 / 驳回理由（驳回时必填）") },
                                                    modifier = Modifier.fillMaxWidth(),
                                                    enabled = !saving,
                                                )
                                            }
                                            residentReqs.forEach { req ->
                                                val rId = req.getLong("id")
                                                val rStatus = req.field("status")
                                                PortalCard {
                                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                                        Text("${req.field("displayName")} · ${req.field("username")}", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                                                        StatusPill(
                                                            when (rStatus) {
                                                                "APPROVED" -> "已通过"
                                                                "REJECTED" -> "已驳回"
                                                                else -> "待审核"
                                                            },
                                                            when (rStatus) {
                                                                "APPROVED" -> PortalTone.Success
                                                                "REJECTED" -> PortalTone.Danger
                                                                else -> PortalTone.Warning
                                                            },
                                                        )
                                                    }
                                                    PortalInfoRow("关联家庭", req.field("households").ifBlank { "暂未关联家庭档案" })
                                                    if (req.field("phone").isNotBlank()) PortalInfoRow("联系电话", req.field("phone"))
                                                    if (req.field("note").isNotBlank()) PortalInfoRow("居民说明", req.field("note"))
                                                    PortalInfoRow("提交时间", req.field("submittedAt"))
                                                    if (rStatus == "PENDING") {
                                                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                            Button(
                                                                onClick = {
                                                                    submit(
                                                                        "/admin/pets/resident-verifications/$rId",
                                                                        JSONObject().put("decision", "APPROVED").put("note", reqVerifyNote.trim()),
                                                                        "已通过居民 ${req.field("displayName")} 的核验申请。",
                                                                        updateList = true,
                                                                    ) { reqVerifyNote = "" }
                                                                },
                                                                enabled = !saving,
                                                                modifier = Modifier.weight(1f),
                                                            ) { Text("通过核验") }
                                                            OutlinedButton(
                                                                onClick = {
                                                                    if (reqVerifyNote.isBlank()) {
                                                                        error = "驳回核验申请时请填写驳回理由。"
                                                                    } else {
                                                                        submit(
                                                                            "/admin/pets/resident-verifications/$rId",
                                                                            JSONObject().put("decision", "REJECTED").put("note", reqVerifyNote.trim()),
                                                                            "已驳回核验申请。",
                                                                            updateList = true,
                                                                        ) { reqVerifyNote = "" }
                                                                    }
                                                                },
                                                                enabled = !saving,
                                                                modifier = Modifier.weight(1f),
                                                            ) { Text("驳回") }
                                                        }
                                                    } else if (req.field("reviewNote").isNotBlank()) {
                                                        PortalInfoRow("审核结果", "${req.field("reviewer")} · ${req.field("reviewNote")}")
                                                    }
                                                }
                                            }
                                        }
                                    }
                                    "CARER" -> {
                                        if (entries.isEmpty()) {
                                            PortalEmptyCard("暂无照护者资格申请。")
                                        } else {
                                            PortalCard {
                                                OutlinedTextField(
                                                    value = noteInput,
                                                    onValueChange = { noteInput = it },
                                                    label = { Text("审核意见（驳回时必填）") },
                                                    modifier = Modifier.fillMaxWidth(),
                                                    enabled = !saving,
                                                )
                                            }
                                            entries.forEach { q ->
                                                val status = q.field("status")
                                                PortalCard {
                                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                                        Text("${q.field("displayName")} · ${q.field("petTypeLabel")}", style = MaterialTheme.typography.titleMedium)
                                                        StatusPill(
                                                            when (status) {
                                                                "APPROVED" -> "已通过"
                                                                "REJECTED" -> "已驳回"
                                                                else -> "待审核"
                                                            },
                                                            if (status == "PENDING") PortalTone.Warning else PortalTone.Success,
                                                        )
                                                    }
                                                    PortalInfoRow("账号 / 提交", "${q.field("username")} · ${q.field("submittedAt")}")
                                                    Text(q.field("experience"), style = MaterialTheme.typography.bodySmall)
                                                    if (status == "PENDING") {
                                                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                            Button(
                                                                onClick = {
                                                                    submit(
                                                                        "/admin/pets/qualifications/${q.getLong("accountId")}/${q.field("petType")}",
                                                                        JSONObject().put("decision", "APPROVED").put("note", noteInput),
                                                                        "已通过照护资格审核。",
                                                                        updateList = true,
                                                                    )
                                                                },
                                                                enabled = !saving,
                                                                modifier = Modifier.weight(1f),
                                                            ) { Text("通过") }
                                                            OutlinedButton(
                                                                onClick = {
                                                                    submit(
                                                                        "/admin/pets/qualifications/${q.getLong("accountId")}/${q.field("petType")}",
                                                                        JSONObject().put("decision", "REJECTED").put("note", noteInput.ifBlank { "暂不符合条件" }),
                                                                        "已驳回照护资格申请。",
                                                                        updateList = true,
                                                                    )
                                                                },
                                                                enabled = !saving,
                                                                modifier = Modifier.weight(1f),
                                                            ) { Text("驳回") }
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                    "MANUAL" -> {
                                        PortalCard {
                                            Text("手动登记居民宠物发布核验", style = MaterialTheme.typography.titleMedium)
                                            OutlinedTextField(resUser, { resUser = it }, Modifier.fillMaxWidth(), enabled = !saving, singleLine = true, label = { Text("居民账号（如 campus_resident）") })
                                            OutlinedTextField(resEvidence, { resEvidence = it }, Modifier.fillMaxWidth(), enabled = !saving, label = { Text("核验依据") })
                                            Button(
                                                onClick = {
                                                    submit(
                                                        "/admin/pets/verify-resident",
                                                        JSONObject().put("username", resUser.trim()).put("evidence", resEvidence.trim()),
                                                        "已登记居民宠物核验。",
                                                        updateList = true,
                                                    )
                                                    resUser = ""
                                                    resEvidence = ""
                                                },
                                                enabled = !saving && resUser.isNotBlank() && resEvidence.isNotBlank(),
                                                modifier = Modifier.fillMaxWidth(),
                                            ) { Text("登记核验") }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    StaffModule.AdminPetRefusals -> {
                        val entries = data.optJSONArray("entries")?.entries().orEmpty()
                            .filter { (queueState != "PENDING" || it.optBoolean("pending")) &&
                                (reviewId == null || it.optLong("id") == reviewId) }
                        if (entries.isEmpty()) PortalEmptyCard("暂无拒绝派单申请。")
                        else {
                            PortalCard {
                                OutlinedTextField(
                                    value = noteInput,
                                    onValueChange = { noteInput = it },
                                    label = { Text("处理意见") },
                                    modifier = Modifier.fillMaxWidth(),
                                    enabled = !saving,
                                )
                            }
                        }
                        entries.forEach { r ->
                            PortalCard {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    Text("任务 #${r.getLong("taskId")} · ${r.field("carer")}", style = MaterialTheme.typography.titleMedium)
                                    StatusPill(r.field("status"), if (r.optBoolean("pending")) PortalTone.Warning else PortalTone.Neutral)
                                }
                                PortalInfoRow("提交时间", r.field("submittedAt"))
                                Text("理由：${r.field("reason")}", style = MaterialTheme.typography.bodySmall)
                                if (r.optBoolean("pending")) {
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Button(
                                            onClick = {
                                                submit(
                                                    "/admin/pets/refusals/${r.getLong("id")}",
                                                    JSONObject().put("decision", "APPROVED").put("note", noteInput.ifBlank { "已同意调整派单" }),
                                                    "已同意拒绝派单申请。",
                                                    updateList = true,
                                                )
                                            },
                                            enabled = !saving,
                                            modifier = Modifier.weight(1f),
                                        ) { Text("同意") }
                                        OutlinedButton(
                                            onClick = {
                                                submit(
                                                    "/admin/pets/refusals/${r.getLong("id")}",
                                                    JSONObject().put("decision", "REJECTED").put("note", noteInput.ifBlank { "请按原预约履约" }),
                                                    "已驳回拒绝派单申请。",
                                                    updateList = true,
                                                )
                                            },
                                            enabled = !saving,
                                            modifier = Modifier.weight(1f),
                                        ) { Text("驳回") }
                                    }
                                } else if (r.field("reviewNote").isNotBlank()) {
                                    PortalInfoRow("处理意见", "${r.field("reviewer")} · ${r.field("reviewNote")}")
                                }
                            }
                        }
                    }

                    StaffModule.AdminCatalog -> {
                        val rests = data.optJSONArray("restaurants")?.entries().orEmpty()
                        val facs = data.optJSONArray("facilities")?.entries().orEmpty()
                        val staffOpts = data.optJSONArray("restaurantStaff")?.entries().orEmpty()
                            .map { it.getLong("id").toString() to "${it.field("name")}（${it.field("username")}）" }
                        var catalogTab by remember { mutableStateOf("RESTAURANTS") }
                        var showAddRestaurant by remember { mutableStateOf(false) }
                        var showAddFacility by remember { mutableStateOf(false) }
                        var feeInput by remember(data.opt("checkFee")) { mutableStateOf(data.opt("checkFee")?.toString().orEmpty()) }
                        var facCode by remember { mutableStateOf("") }
                        var facName by remember { mutableStateOf("") }
                        var facLoc by remember { mutableStateOf("") }
                        var facCat by remember { mutableStateOf("LIGHTING") }
                        var pendingCatalogAction by remember { mutableStateOf<JSONObject?>(null) }
                        var enableStaffId by remember { mutableStateOf("") }

                        PortalSegmentedTabs(
                            options = listOf(
                                "RESTAURANTS" to "社区餐厅(${rests.size})",
                                "FACILITIES" to "公共设施(${facs.size})",
                                "SETTINGS" to "便民配置",
                            ),
                            selected = catalogTab,
                            onSelect = { catalogTab = it },
                            enabled = !saving,
                        )

                        PortalTabContent(catalogTab) { activeCatalogTab ->
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        when (activeCatalogTab) {
                            "RESTAURANTS" -> {
                                PortalCard {
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                        Text("登记新餐厅", style = MaterialTheme.typography.titleMedium)
                                        TextButton(onClick = { showAddRestaurant = !showAddRestaurant }, enabled = !saving) {
                                            Text(if (showAddRestaurant) "收起" else "＋ 新增")
                                        }
                                    }
                                    PortalExpandable(showAddRestaurant) {
                                        Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                            OutlinedTextField(value = noteInput, onValueChange = { noteInput = it }, label = { Text("餐厅名称") }, modifier = Modifier.fillMaxWidth(), enabled = !saving)
                                            OutlinedTextField(value = extraInput, onValueChange = { extraInput = it }, label = { Text("餐厅地址") }, modifier = Modifier.fillMaxWidth(), enabled = !saving)
                                            Button(
                                                onClick = {
                                                    submit(
                                                        "/admin/catalog/restaurants",
                                                        JSONObject().put("name", noteInput).put("address", extraInput),
                                                        "新餐厅已登记。",
                                                        updateList = true,
                                                    ) { showAddRestaurant = false }
                                                },
                                                enabled = !saving && noteInput.isNotBlank(),
                                                modifier = Modifier.fillMaxWidth(),
                                            ) { Text("登记餐厅") }
                                        }
                                    }
                                }
                                if (rests.isEmpty()) PortalEmptyCard("本社区暂无登记餐厅。")
                                rests.forEach { restaurant ->
                                    val rId = restaurant.getLong("id")
                                    val enabled = restaurant.optBoolean("enabled")
                                    val rev = restaurant.optInt("revision")
                                    val staffList = restaurant.optJSONArray("staffNames")
                                    val staffText = if (staffList == null || staffList.length() == 0) ""
                                    else (0 until staffList.length()).joinToString("、") { staffList.getString(it) }
                                    PortalCard {
                                        CatalogEntry(
                                            restaurant.field("name"),
                                            restaurant.field("address"),
                                            enabled,
                                            metadata = if (staffText.isBlank()) "未分配餐厅人员" else "餐厅人员：$staffText",
                                        )
                                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            OutlinedButton(
                                                onClick = {
                                                    enableStaffId = staffOpts.firstOrNull()?.first.orEmpty()
                                                    pendingCatalogAction = JSONObject()
                                                        .put("kind", "RESTAURANT_STATE")
                                                        .put("id", rId)
                                                        .put("name", restaurant.field("name"))
                                                        .put("revision", rev)
                                                        .put("targetEnabled", !enabled)
                                                        .put("needsStaff", !enabled && staffText.isBlank())
                                                },
                                                enabled = !saving,
                                                modifier = Modifier.weight(1f),
                                            ) { Text(if (enabled) "停用餐厅" else "恢复启用") }
                                            OutlinedButton(
                                                onClick = {
                                                    pendingCatalogAction = JSONObject()
                                                        .put("kind", "RESTAURANT_DELETE")
                                                        .put("id", rId)
                                                        .put("name", restaurant.field("name"))
                                                        .put("revision", rev)
                                                },
                                                enabled = !saving,
                                                modifier = Modifier.weight(1f),
                                                colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                                            ) { Text("删除餐厅") }
                                        }
                                    }
                                }
                            }

                            "FACILITIES" -> {
                                PortalCard {
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                        Text("登记新公共设施", style = MaterialTheme.typography.titleMedium)
                                        TextButton(onClick = { showAddFacility = !showAddFacility }, enabled = !saving) {
                                            Text(if (showAddFacility) "收起" else "＋ 新增")
                                        }
                                    }
                                    PortalExpandable(showAddFacility) {
                                        Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                            ChoiceMenu("设施类别", facCat, listOf("LIGHTING" to "公共照明", "DRAINAGE" to "公共排水"), !saving) { facCat = it }
                                            OutlinedTextField(value = facCode, onValueChange = { facCode = it }, label = { Text("设施编号（如 LAMP-09）") }, singleLine = true, modifier = Modifier.fillMaxWidth(), enabled = !saving)
                                            OutlinedTextField(value = facName, onValueChange = { facName = it }, label = { Text("设施名称") }, singleLine = true, modifier = Modifier.fillMaxWidth(), enabled = !saving)
                                            OutlinedTextField(value = facLoc, onValueChange = { facLoc = it }, label = { Text("所在位置") }, singleLine = true, modifier = Modifier.fillMaxWidth(), enabled = !saving)
                                            Button(
                                                onClick = {
                                                    submit(
                                                        "/admin/catalog/facilities",
                                                        JSONObject().put("code", facCode).put("name", facName).put("location", facLoc).put("category", facCat),
                                                        "公共设施已登记。",
                                                        updateList = true,
                                                    ) {
                                                        facCode = ""
                                                        facName = ""
                                                        facLoc = ""
                                                        showAddFacility = false
                                                    }
                                                },
                                                enabled = !saving && facCode.isNotBlank() && facLoc.isNotBlank(),
                                                modifier = Modifier.fillMaxWidth(),
                                            ) { Text("登记设施") }
                                        }
                                    }
                                }
                                if (facs.isEmpty()) PortalEmptyCard("本社区暂无登记公共设施。")
                                facs.forEach { facility ->
                                    val fId = facility.getLong("id")
                                    val enabled = facility.optBoolean("enabled")
                                    val rev = facility.optInt("revision")
                                    val title = facility.field("name").ifBlank { facility.field("code") }
                                    PortalCard {
                                        CatalogEntry(
                                            title,
                                            facility.field("location"),
                                            enabled,
                                            metadata = listOfNotNull(
                                                facility.field("code").takeIf { facility.field("name").isNotBlank() && it.isNotBlank() },
                                                facility.field("category").takeIf(String::isNotBlank),
                                            ).joinToString(" · "),
                                        )
                                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            OutlinedButton(
                                                onClick = {
                                                    pendingCatalogAction = JSONObject()
                                                        .put("kind", "FACILITY_STATE")
                                                        .put("id", fId)
                                                        .put("name", title)
                                                        .put("revision", rev)
                                                        .put("targetEnabled", !enabled)
                                                },
                                                enabled = !saving,
                                                modifier = Modifier.weight(1f),
                                            ) { Text(if (enabled) "停用设施" else "恢复启用") }
                                            OutlinedButton(
                                                onClick = {
                                                    pendingCatalogAction = JSONObject()
                                                        .put("kind", "FACILITY_DELETE")
                                                        .put("id", fId)
                                                        .put("name", title)
                                                        .put("revision", rev)
                                                },
                                                enabled = !saving,
                                                modifier = Modifier.weight(1f),
                                                colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                                            ) { Text("删除设施") }
                                        }
                                    }
                                }
                            }

                            else -> {
                                PortalCard {
                                    Text("便民服务基础配置", style = MaterialTheme.typography.titleMedium)
                                    PortalInfoRow("当前住户疏通上门检查费", "¥${data.opt("checkFee")}")
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                        OutlinedTextField(
                                            value = feeInput,
                                            onValueChange = { feeInput = it },
                                            label = { Text("新检查费（元）") },
                                            singleLine = true,
                                            modifier = Modifier.weight(1f),
                                            enabled = !saving,
                                        )
                                        Button(
                                            onClick = {
                                                val num = feeInput.trim().toDoubleOrNull()
                                                if (num == null) error = "请输入有效金额。"
                                                else submit("/admin/catalog/check-fee", JSONObject().put("amount", num), "上门检查费已保存。", updateList = true)
                                            },
                                            enabled = !saving && feeInput.isNotBlank(),
                                        ) { Text("保存") }
                                    }
                                }
                            }
                        }
                        }
                        }

                        pendingCatalogAction?.let { act ->
                            val kind = act.field("kind")
                            val id = act.getLong("id")
                            val name = act.field("name")
                            val rev = act.getInt("revision")
                            val targetEnabled = act.optBoolean("targetEnabled", false)
                            val needsStaff = act.optBoolean("needsStaff", false)
                            val title = when (kind) {
                                "RESTAURANT_DELETE" -> "删除餐厅「$name」"
                                "RESTAURANT_STATE" -> if (targetEnabled) "恢复启用餐厅「$name」" else "停用餐厅「$name」"
                                "FACILITY_DELETE" -> "删除设施「$name」"
                                else -> if (targetEnabled) "恢复启用设施「$name」" else "停用设施「$name」"
                            }
                            AlertDialog(
                                onDismissRequest = { if (!saving) pendingCatalogAction = null },
                                title = { Text(title) },
                                text = {
                                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Text(
                                            when (kind) {
                                                "RESTAURANT_DELETE" -> "仅无人员、菜品、时段、订单、周期计划或交接引用的餐厅可永久删除；如已有历史记录请改为停用。"
                                                "RESTAURANT_STATE" -> if (targetEnabled) "恢复后居民可重新在该餐厅下单。" else "停用后居民无法新增预约，既有未完成订单仍可继续办理。"
                                                "FACILITY_DELETE" -> "仅无工单引用的公共设施可删除；如已有报修历史请改为停用。"
                                                else -> if (targetEnabled) "恢复后居民报修时可重新选择该公共设施。" else "停用后报修下拉列表中不再显示该设施，历史工单保留。"
                                            },
                                        )
                                        if (needsStaff) {
                                            if (staffOpts.isEmpty()) {
                                                Text("当前社区暂无已启用的餐厅人员账号，请先审核启用餐厅人员后再恢复。", color = MaterialTheme.colorScheme.error)
                                            } else {
                                                ChoiceMenu("恢复并分配餐厅人员", enableStaffId, staffOpts, !saving) { enableStaffId = it }
                                            }
                                        }
                                    }
                                },
                                confirmButton = {
                                    Button(
                                        enabled = !saving && (!needsStaff || enableStaffId.isNotBlank()),
                                        onClick = {
                                            val (path, body, msg) = when (kind) {
                                                "RESTAURANT_DELETE" -> Triple(
                                                    "/admin/catalog/restaurants/$id/delete",
                                                    JSONObject().put("revision", rev),
                                                    "餐厅已删除。",
                                                )
                                                "RESTAURANT_STATE" -> Triple(
                                                    "/admin/catalog/restaurants/$id/state",
                                                    JSONObject()
                                                        .put("revision", rev)
                                                        .put("enabled", targetEnabled)
                                                        .put("staffId", if (needsStaff) enableStaffId.toLongOrNull() ?: JSONObject.NULL else JSONObject.NULL),
                                                    if (targetEnabled) "餐厅已恢复启用。" else "餐厅已停用。",
                                                )
                                                "FACILITY_DELETE" -> Triple(
                                                    "/admin/catalog/facilities/$id/delete",
                                                    JSONObject().put("revision", rev),
                                                    "公共设施已删除。",
                                                )
                                                else -> Triple(
                                                    "/admin/catalog/facilities/$id/state",
                                                    JSONObject().put("revision", rev).put("enabled", targetEnabled),
                                                    if (targetEnabled) "设施已恢复启用。" else "设施已停用。",
                                                )
                                            }
                                            submit(path, body, msg, updateList = true) { pendingCatalogAction = null }
                                        },
                                    ) { Text("确认") }
                                },
                                dismissButton = {
                                    TextButton(enabled = !saving, onClick = { pendingCatalogAction = null }) { Text("取消") }
                                },
                            )
                        }
                    }

                    StaffModule.AdminPartners -> {
                        val entries = data.optJSONArray("entries")?.entries().orEmpty()
                        if (entries.isEmpty()) PortalCard { Text("暂无合作人员档案。", style = MaterialTheme.typography.bodyMedium) }
                        entries.forEach { p ->
                            PortalCard(onClick = { selectedId = p.getLong("id") }) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    Text(p.field("displayName"), style = MaterialTheme.typography.titleMedium)
                                    StatusPill(p.field("statusLabel"), if (p.field("status") == "ACTIVE") PortalTone.Success else PortalTone.Neutral)
                                }
                                PortalInfoRow("所属机构", p.field("organization").ifBlank { "未填写" })
                                PortalInfoRow("联系方式", p.field("contact").ifBlank { "未填写" })
                            }
                        }
                    }

                    StaffModule.AdminHandoffs -> {
                        val entries = data.optJSONArray("entries")?.entries().orEmpty()
                        if (entries.isEmpty()) PortalEmptyCard("暂无家庭业务交接事项。")
                        else {
                            PortalCard {
                                OutlinedTextField(
                                    value = noteInput,
                                    onValueChange = { noteInput = it },
                                    label = { Text("处理结果（完成交接时填写）") },
                                    modifier = Modifier.fillMaxWidth(),
                                    enabled = !saving,
                                )
                            }
                        }
                        entries.forEach { h ->
                            val done = h.optBoolean("completed")
                            PortalCard {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    Text("${h.field("household")} · ${h.field("kindLabel")} #${h.getLong("originalId")}", style = MaterialTheme.typography.titleMedium)
                                    StatusPill(if (done) "已完成" else if (h.optBoolean("claimed")) "已认领" else "待交接", if (done) PortalTone.Success else PortalTone.Warning)
                                }
                                Text(h.field("todo"), style = MaterialTheme.typography.bodySmall)
                                PortalInfoRow("交接双方", "${h.field("previous")} → ${h.field("receiver")}")
                                if (!done) {
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        if (!h.optBoolean("claimed")) {
                                            OutlinedButton(
                                                onClick = {
                                                    submit(
                                                        "/admin/households/handoffs/${h.getLong("id")}",
                                                        JSONObject().put("complete", false).put("result", ""),
                                                        "已认领该交接事项。",
                                                        updateList = true,
                                                    )
                                                },
                                                enabled = !saving,
                                                modifier = Modifier.weight(1f),
                                            ) { Text("认领") }
                                        }
                                        Button(
                                            onClick = {
                                                submit(
                                                    "/admin/households/handoffs/${h.getLong("id")}",
                                                    JSONObject().put("complete", true).put("result", noteInput.ifBlank { "管理员已完成交接核对" }),
                                                    "交接事项已标记完成。",
                                                    updateList = true,
                                                )
                                            },
                                            enabled = !saving,
                                            modifier = Modifier.weight(1f),
                                        ) { Text("标记完成") }
                                    }
                                } else if (h.field("result").isNotBlank()) {
                                    PortalInfoRow("处理结果", h.field("result"))
                                }
                            }
                        }
                    }

                    StaffModule.AdminHouseholdAudit, StaffModule.AdminUtilityLinks -> {
                        val conflicts = data.optJSONArray("conflicts")?.entries().orEmpty()
                        val homes = data.optJSONArray("households")?.entries().orEmpty()
                        val links = data.optJSONArray("utilityLinks")?.entries().orEmpty()
                            .filter { (queueState != "PENDING" || it.field("status") == "PENDING") &&
                                (reviewId == null || it.optLong("id") == reviewId) }
                        if (module == StaffModule.AdminHouseholdAudit) {
                            var auditTab by remember { mutableStateOf("OVERVIEW") }
                            PortalSegmentedTabs(
                                options = listOf(
                                    "OVERVIEW" to "核对概览",
                                    "CONFLICTS" to "冲突(${conflicts.size})",
                                    "HOMES" to "在册(${homes.size})",
                                ),
                                selected = auditTab,
                                onSelect = { auditTab = it },
                                enabled = !saving,
                            )
                            PortalTabContent(auditTab) { tabKey ->
                                when (tabKey) {
                                    "OVERVIEW" -> PortalCard {
                                        Text("家庭归属与户号核对概览", style = MaterialTheme.typography.titleMedium)
                                        PortalInfoRow("多家庭归属冲突", "${conflicts.size} 条")
                                        PortalInfoRow("待审户号关联申请", "${data.optLong("pendingUtilityLinks", 0)} 条")
                                        PortalInfoRow("本社区在册家庭", "${homes.size} 户")
                                    }
                                    "CONFLICTS" -> {
                                        if (conflicts.isEmpty()) PortalEmptyCard("暂无多家庭归属冲突。")
                                        else PortalCard {
                                            Text("归属冲突明细", style = MaterialTheme.typography.titleMedium)
                                            conflicts.forEach { c ->
                                                PortalInfoRow("${c.field("displayName")}（${c.field("username")}）", "家庭 #${c.getLong("householdId")} ${c.field("householdName")}")
                                            }
                                        }
                                    }
                                    "HOMES" -> {
                                        if (homes.isEmpty()) PortalEmptyCard("暂无在册家庭。")
                                        else PortalCard {
                                            Text("在册家庭列表", style = MaterialTheme.typography.titleMedium)
                                            homes.forEach { h ->
                                                PortalInfoRow("#${h.getLong("id")} ${h.field("name")}", "负责人：${h.field("ownerName")}")
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        if (module == StaffModule.AdminUtilityLinks && reviewId == null) {
                            AdminUtilityLinkForm(homes, data.optJSONArray("utilityKinds")?.entries().orEmpty(),
                                enabled = !loading && !saving) { body, onSaved ->
                                submit("/admin/households/utility-links", body, "户号已关联。家属仍需单独获得权限。",
                                    updateList = true, onSaved = onSaved)
                            }
                        }
                        if (module == StaffModule.AdminUtilityLinks && links.isEmpty()) PortalEmptyCard("暂无户号关联申请。")
                        if (module == StaffModule.AdminUtilityLinks && links.isNotEmpty()) {
                            PortalCard {
                                Text("户号关联申请审核（${links.size}）", style = MaterialTheme.typography.titleMedium)
                                OutlinedTextField(
                                    value = noteInput,
                                    onValueChange = { noteInput = it },
                                    label = { Text("审核备注（驳回时必填）") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth(),
                                    enabled = !saving,
                                )
                                links.forEach { q ->
                                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                    val pending = q.field("status") == "PENDING"
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                        Text("${q.field("householdName")} · ${q.field("kindLabel")}", style = MaterialTheme.typography.titleSmall)
                                        StatusPill(q.field("statusLabel"), if (pending) PortalTone.Warning else PortalTone.Success)
                                    }
                                    PortalInfoRow("申请人 / 户号", "${q.field("requesterName")} · ${q.field("accountNumber")}")
                                    PortalInfoRow("地址", q.field("address"))
                                    if (pending) {
                                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            Button(
                                                onClick = {
                                                    submit(
                                                        "/admin/households/utility-links/${q.getLong("id")}",
                                                        JSONObject().put("decision", "APPROVED").put("note", noteInput.ifBlank { "核验通过" }),
                                                        "已通过户号关联申请。",
                                                        updateList = true,
                                                    )
                                                },
                                                enabled = !saving,
                                                modifier = Modifier.weight(1f),
                                            ) { Text("通过") }
                                            OutlinedButton(
                                                onClick = {
                                                    submit(
                                                        "/admin/households/utility-links/${q.getLong("id")}",
                                                        JSONObject().put("decision", "REJECTED").put("note", noteInput.ifBlank { "资料核验未通过" }),
                                                        "已驳回户号关联申请。",
                                                        updateList = true,
                                                    )
                                                },
                                                enabled = !saving,
                                                modifier = Modifier.weight(1f),
                                            ) { Text("驳回") }
                                        }
                                    } else if (q.field("reviewNote").isNotBlank()) {
                                        PortalInfoRow("审核意见", q.field("reviewNote"))
                                    }
                                }
                            }
                        }
                    }

                    StaffModule.AdminReports -> {
                        val reports = data.optJSONArray("reports")?.entries().orEmpty()
                        if (reports.isEmpty()) PortalEmptyCard("暂无邻里广场举报记录。")
                        else {
                            PortalCard {
                                OutlinedTextField(
                                    value = noteInput,
                                    onValueChange = { noteInput = it },
                                    label = { Text("处理结论（点击处置时提交）") },
                                    modifier = Modifier.fillMaxWidth(),
                                    enabled = !saving,
                                )
                            }
                        }
                        reports.forEach { r ->
                            val resolved = r.optBoolean("resolved")
                            PortalCard {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    Text("举报 #${r.getLong("id")} · ${r.field("title")}", style = MaterialTheme.typography.titleMedium)
                                    StatusPill(if (resolved) "已处理" else "待处理", if (resolved) PortalTone.Success else PortalTone.Warning)
                                }
                                PortalInfoRow("举报人 / 时间", "${r.field("reporter")} · ${r.field("createdAt")}")
                                Text("举报依据：${r.field("evidence")}", style = MaterialTheme.typography.bodySmall)
                                if (!resolved) {
                                    Button(
                                        onClick = {
                                            submit(
                                                "/admin/square/reports/${r.getLong("id")}",
                                                JSONObject().put("result", noteInput.ifBlank { "已核查并记录处理结果" }),
                                                "举报已登记处理结论。",
                                                updateList = true,
                                            )
                                        },
                                        enabled = !saving,
                                        modifier = Modifier.fillMaxWidth(),
                                    ) { Text("登记处理结论") }
                                } else {
                                    PortalInfoRow("处理结论", "${r.field("reviewer")} · ${r.field("resolution")}")
                                }
                            }
                        }
                    }

                    else -> Unit
                }
            }
        }
        }
    }
    }
    incidentPhoto?.let { image ->
        AlertDialog(
            onDismissRequest = { incidentPhoto = null },
            title = { Text("异常附件") },
            text = {
                Image(image.asImageBitmap(), contentDescription = "异常附件",
                    modifier = Modifier.fillMaxWidth().heightIn(max = 360.dp), contentScale = ContentScale.Fit)
            },
            confirmButton = { TextButton(onClick = { incidentPhoto = null }) { Text("关闭") } },
        )
    }
}

@Composable
private fun CatalogEntry(title: String, location: String, enabled: Boolean, metadata: String = "") {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.Top) {
            Text(title, modifier = Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
            StatusPill(if (enabled) "已启用" else "已停用", if (enabled) PortalTone.Success else PortalTone.Neutral)
        }
        if (metadata.isNotBlank()) Text(metadata, style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (location.isNotBlank()) Text(location, modifier = Modifier.fillMaxWidth(),
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
