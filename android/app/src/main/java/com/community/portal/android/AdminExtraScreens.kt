package com.community.portal.android

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
) {
    val scope = rememberCoroutineScope()
    val scroll = rememberScrollState()
    var billPage by remember { mutableIntStateOf(1) }
    var selectedId by remember(module, initialId) { mutableLongStateOf(initialId ?: 0L) }
    var listData by remember { mutableStateOf<JSONObject?>(null) }
    var detailData by remember { mutableStateOf<JSONObject?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var notice by remember { mutableStateOf("") }
    var noteInput by remember { mutableStateOf("") }
    var extraInput by remember { mutableStateOf("") }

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

    LaunchedEffect(billPage) { scroll.scrollTo(0) }

    LaunchedEffect(module, selectedId, billPage, reload) {
        loading = true
        error = ""
        try {
            if (selectedId > 0L) {
                detailData = when (module) {
                    StaffModule.AdminBills -> api.get("/admin/bills/$selectedId")
                    StaffModule.AdminIncidents -> api.get("/admin/incidents/$selectedId")
                    StaffModule.AdminPartners -> api.get("/admin/partners/$selectedId")
                    else -> null
                }
            } else {
                listData = when (module) {
                    StaffModule.RestaurantMenu -> api.get("/staff/meals/menu")
                    StaffModule.AdminBills -> api.get("/admin/bills?page=$billPage")
                    StaffModule.AdminIncidents -> api.get("/admin/incidents")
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

    fun submit(path: String, body: JSONObject, okMsg: String, updateList: Boolean = false) {
        scope.launch {
            saving = true
            error = ""
            notice = ""
            try {
                val res = api.send(path, "POST", body)
                if (updateList) listData = res else detailData = res
                noteInput = ""
                extraInput = ""
                notice = okMsg
            } catch (failure: Exception) {
                error = problem(failure, "提交失败，请检查输入。")
            } finally {
                saving = false
            }
        }
    }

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
        val pageScroll = if (!inDetail) scroll else rememberScrollState()
        Column(
            modifier = Modifier.fillMaxSize().verticalScroll(pageScroll).padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (notice.isNotEmpty()) PortalBanner(notice, isError = false)
            if (error.isNotEmpty()) PortalBanner(error, isError = true)

            if (inDetail && detailData != null) {
                val d = detailData!!
                when (module) {
                    StaffModule.AdminBills -> {
                        val b = d.getJSONObject("bill")
                        PortalCard {
                            AdminBillHeading(b)
                            PortalInfoRow("户号", b.field("accountNumber"))
                            if (b.field("address").isNotBlank()) {
                                Text("地址", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(b.field("address"), style = MaterialTheme.typography.bodyMedium)
                            }
                            PortalInfoRow("账期", b.field("period"))
                            PortalInfoRow("金额", "¥${b.opt("amount")}")
                            PortalInfoRow("截止日期", b.field("dueDate").ifBlank { "未提供" })
                        }
                        val feedbacks = d.optJSONArray("feedbacks")?.entries().orEmpty()
                        PortalCard {
                            Text("缴费反馈审核（${feedbacks.size}）", style = MaterialTheme.typography.titleMedium)
                            if (feedbacks.isEmpty()) {
                                Text("暂无居民缴费反馈。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            } else {
                                OutlinedTextField(
                                    value = noteInput,
                                    onValueChange = { noteInput = it },
                                    label = { Text("审核依据（退回时必填）") },
                                    modifier = Modifier.fillMaxWidth(),
                                    enabled = !saving,
                                )
                                feedbacks.forEach { f ->
                                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                    val dec = f.field("decision")
                                    PortalInfoRow("提交人", f.field("submitter"))
                                    PortalInfoRow("提交时间", f.field("submittedAt"))
                                    PortalInfoRow("缴费金额", "¥${f.opt("amount")}")
                                    if (f.field("note").isNotBlank()) PortalInfoRow("备注", f.field("note"))
                                    if (dec.isNotBlank()) {
                                        PortalInfoRow("审核结果", "$dec ${f.field("basis")}")
                                    } else {
                                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            Button(
                                                onClick = {
                                                    submit(
                                                        "/admin/bills/$selectedId/review",
                                                        JSONObject()
                                                            .put("version", f.getInt("versionNo"))
                                                            .put("feedbackId", f.getLong("id"))
                                                            .put("decision", "CONFIRMED")
                                                            .put("basis", noteInput.ifBlank { "凭证核验无误" }),
                                                        "已通过缴费反馈审核。",
                                                    )
                                                },
                                                enabled = !saving,
                                                modifier = Modifier.weight(1f),
                                            ) { Text("核验通过") }
                                            OutlinedButton(
                                                onClick = {
                                                    submit(
                                                        "/admin/bills/$selectedId/review",
                                                        JSONObject()
                                                            .put("version", f.getInt("versionNo"))
                                                            .put("feedbackId", f.getLong("id"))
                                                            .put("decision", "RETURNED")
                                                            .put("basis", noteInput.ifBlank { "凭证信息不完整，请补交" }),
                                                        "已退回缴费反馈。",
                                                    )
                                                },
                                                enabled = !saving,
                                                modifier = Modifier.weight(1f),
                                            ) { Text("退回补交") }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    StaffModule.AdminIncidents -> {
                        val inc = d.getJSONObject("incident")
                        val revision = d.getInt("revision")
                        PortalCard {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Text("${inc.field("sourceLabel")} · ${inc.field("categoryLabel")}", style = MaterialTheme.typography.titleMedium)
                                StatusPill(inc.field("statusLabel"), PortalTone.Warning)
                            }
                            PortalInfoRow("严重程度", inc.field("severityLabel"))
                            PortalInfoRow("发现时间", inc.field("detectedAt"))
                            PortalInfoRow("处理人", inc.field("handler").ifBlank { "未分派" })
                            Text(inc.field("description"), style = MaterialTheme.typography.bodyMedium)
                            if (inc.field("result").isNotBlank()) PortalInfoRow("处理结果", inc.field("result"))
                        }
                        val actions = d.optJSONArray("actions")?.entries().orEmpty()
                        if (actions.isNotEmpty()) {
                            PortalCard {
                                Text("登记处置进展", style = MaterialTheme.typography.titleMedium)
                                OutlinedTextField(
                                    value = noteInput,
                                    onValueChange = { noteInput = it },
                                    label = { Text("处置说明 / 居民可见结果") },
                                    modifier = Modifier.fillMaxWidth(),
                                    enabled = !saving,
                                )
                                actions.chunked(2).forEach { row ->
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        row.forEach { act ->
                                            val actId = act.field("id")
                                            val actLabel = act.field("label")
                                            val reqPub = act.optBoolean("requiresPublic", false)
                                            Button(
                                                onClick = {
                                                    val txt = noteInput.ifBlank { "管理员已执行：$actLabel" }
                                                    submit(
                                                        "/admin/incidents/$selectedId/actions",
                                                        JSONObject()
                                                            .put("revision", revision)
                                                            .put("action", actId)
                                                            .put("publicNote", if (reqPub) txt else "")
                                                            .put("internalNote", txt),
                                                        "已登记：$actLabel",
                                                    )
                                                },
                                                enabled = !saving,
                                                modifier = Modifier.weight(1f),
                                            ) { Text(actLabel) }
                                        }
                                        if (row.size == 1) Spacer(Modifier.weight(1f))
                                    }
                                }
                            }
                        }
                        val events = d.optJSONArray("events")?.entries().orEmpty()
                        if (events.isNotEmpty()) {
                            PortalCard {
                                Text("处理记录", style = MaterialTheme.typography.titleMedium)
                                events.forEach { ev ->
                                    PortalInfoRow("${ev.field("actionLabel")} · ${ev.field("actorName")}", "${ev.field("happenedAt")} ${ev.field("note")}")
                                }
                            }
                        }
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
                    StaffModule.RestaurantMenu -> {
                        val restaurants = data.optJSONArray("restaurants")?.entries().orEmpty()
                        if (restaurants.isEmpty()) {
                            PortalCard { Text("当前账号暂未分配餐厅。", style = MaterialTheme.typography.bodyMedium) }
                        }
                        restaurants.forEach { r ->
                            val restId = r.getLong("restaurantId")
                            val activeSlotId = r.optLong("activeSlotId", 0L)
                            val activeSlotLabel = r.field("activeSlotLabel")
                            val slots = r.optJSONArray("slots")?.entries().orEmpty()
                            val dishes = r.optJSONArray("dishes")?.entries().orEmpty()
                            PortalCard {
                                Text(r.field("name"), style = MaterialTheme.typography.titleMedium)
                                PortalInfoRow("餐厅地址", r.field("address"))
                                if (activeSlotLabel.isNotBlank()) PortalInfoRow("当前供应时段", activeSlotLabel)
                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                Text("新增供餐时段", style = MaterialTheme.typography.titleSmall)
                                OutlinedTextField(
                                    value = noteInput,
                                    onValueChange = { noteInput = it },
                                    label = { Text("服务日期（如 2026-12-05）") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth(),
                                    enabled = !saving,
                                )
                                OutlinedTextField(
                                    value = extraInput,
                                    onValueChange = { extraInput = it },
                                    label = { Text("起止时间（如 11:00-13:00）") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth(),
                                    enabled = !saving,
                                )
                                Button(
                                    onClick = {
                                        val parts = extraInput.trim().split("-", "–", "~")
                                        val start = parts.getOrNull(0)?.trim().orEmpty()
                                        val end = parts.getOrNull(1)?.trim().orEmpty()
                                        submit(
                                            "/staff/meals/menu/$restId/slots",
                                            JSONObject()
                                                .put("serviceDate", noteInput.trim())
                                                .put("startTime", start)
                                                .put("endTime", end),
                                            "新供餐时段已添加。",
                                            updateList = true,
                                        )
                                    },
                                    enabled = !saving && noteInput.isNotBlank() && extraInput.contains("-"),
                                    modifier = Modifier.fillMaxWidth(),
                                ) { Text("新增供餐时段") }
                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                Text("近期供餐时段（${slots.size}）", style = MaterialTheme.typography.titleSmall)
                                slots.take(8).forEach { s ->
                                    val sid = s.getLong("id")
                                    val isOpen = s.optBoolean("open")
                                    Row(
                                        Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Column(Modifier.weight(1f)) {
                                            Text("${s.field("date")} ${s.field("window")}", style = MaterialTheme.typography.bodyMedium)
                                            Text(if (isOpen) "开放中" else "已关闭", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                        OutlinedButton(
                                            onClick = {
                                                submit(
                                                    "/staff/meals/menu/$restId/slots/$sid/toggle",
                                                    JSONObject().put("enable", !isOpen),
                                                    if (isOpen) "时段已关闭。" else "时段已开放。",
                                                    updateList = true,
                                                )
                                            },
                                            enabled = !saving,
                                        ) { Text(if (isOpen) "关闭" else "开放") }
                                    }
                                }
                            }
                            dishes.forEach { dish ->
                                val dishId = dish.getLong("id")
                                val dishEnabled = dish.optBoolean("enabled")
                                val variants = dish.optJSONArray("variants")?.entries().orEmpty()
                                val tags = buildList {
                                    if (dish.optBoolean("elderRecommended")) add("长者推荐")
                                    if (dish.optBoolean("childRecommended")) add("儿童推荐")
                                }.joinToString(" · ")
                                PortalCard {
                                    Row(
                                        Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Column(Modifier.weight(1f)) {
                                            Text("${dish.field("name")} · ¥${dish.opt("price")}", style = MaterialTheme.typography.titleMedium)
                                            if (tags.isNotBlank()) Text(tags, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                                        }
                                        OutlinedButton(
                                            onClick = {
                                                submit(
                                                    "/staff/meals/menu/$restId/dishes/$dishId/toggle",
                                                    JSONObject().put("enable", !dishEnabled),
                                                    if (dishEnabled) "菜品已停售。" else "菜品已恢复上架。",
                                                    updateList = true,
                                                )
                                            },
                                            enabled = !saving,
                                        ) { Text(if (dishEnabled) "停售" else "上架") }
                                    }
                                    if (dish.field("ingredients").isNotBlank()) {
                                        Text("食材：${dish.field("ingredients")}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    if (activeSlotId > 0L && variants.isNotEmpty()) {
                                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                        Text("当前时段供应状态", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        variants.forEach { v ->
                                            val vid = v.getLong("id")
                                            val curSupply = v.field("supply")
                                            val avail = curSupply == "AVAILABLE"
                                            Row(
                                                Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically,
                                            ) {
                                                Text("${v.field("portion")} · ${v.field("texture")}（${v.field("supplyLabel")}）", style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                                                TextButton(
                                                    onClick = {
                                                        submit(
                                                            "/staff/meals/menu/$restId/supply",
                                                            JSONObject()
                                                                .put("slotId", activeSlotId)
                                                                .put("variantId", vid)
                                                                .put("supply", if (avail) "SOLD_OUT" else "AVAILABLE"),
                                                            if (avail) "已标记售罄。" else "已恢复可订。",
                                                            updateList = true,
                                                        )
                                                    },
                                                    enabled = !saving,
                                                ) { Text(if (avail) "标为售罄" else "恢复可订") }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    StaffModule.AdminBills -> {
                        val entries = data.optJSONArray("entries")?.entries().orEmpty()
                        if (entries.isEmpty()) PortalCard { Text("暂无水电账单。", style = MaterialTheme.typography.bodyMedium) }
                        entries.forEach { b ->
                            PortalCard(onClick = { selectedId = b.getLong("id") }) {
                                AdminBillHeading(b)
                                PortalInfoRow("户号", b.field("accountNumber"))
                                PortalInfoRow("账期", b.field("period"))
                                PortalInfoRow("金额", "¥${b.opt("amount")}")
                                PortalInfoRow("截止日期", b.field("dueDate").ifBlank { "未提供" })
                            }
                        }
                        val lastPage = data.optInt("lastPage", 1)
                        if (lastPage > 1) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically) {
                                TextButton(onClick = { billPage-- }, enabled = !loading && billPage > 1) { Text("上一页") }
                                Text("$billPage / $lastPage")
                                TextButton(onClick = { billPage++ }, enabled = !loading && billPage < lastPage) { Text("下一页") }
                            }
                        }
                    }

                    StaffModule.AdminIncidents -> {
                        val incidents = data.optJSONArray("incidents")?.entries().orEmpty()
                        if (incidents.isEmpty()) PortalCard { Text("暂无社区异常工单。", style = MaterialTheme.typography.bodyMedium) }
                        incidents.forEach { inc ->
                            PortalCard(onClick = { selectedId = inc.getLong("id") }) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    Text("#${inc.getLong("id")} · ${inc.field("categoryLabel")}", style = MaterialTheme.typography.titleMedium)
                                    StatusPill(inc.field("statusLabel"), PortalTone.Warning)
                                }
                                PortalInfoRow("来源 / 等级", "${inc.field("sourceLabel")} · ${inc.field("severityLabel")}")
                                Text(inc.field("description"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }

                    StaffModule.AdminPetQualifications -> {
                        val entries = data.optJSONArray("entries")?.entries().orEmpty()
                            .filter { queueState != "PENDING" || it.field("status") == "PENDING" }
                        var resUser by remember { mutableStateOf("") }
                        var resEvidence by remember { mutableStateOf("") }
                        PortalCard {
                            Text("登记居民宠物发布核验", style = MaterialTheme.typography.titleMedium)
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
                        if (entries.isEmpty()) PortalCard { Text("暂无照护者资格申请。", style = MaterialTheme.typography.bodyMedium) }
                        else {
                            PortalCard {
                                OutlinedTextField(
                                    value = noteInput,
                                    onValueChange = { noteInput = it },
                                    label = { Text("审核意见（驳回时必填）") },
                                    modifier = Modifier.fillMaxWidth(),
                                    enabled = !saving,
                                )
                            }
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

                    StaffModule.AdminPetRefusals -> {
                        val entries = data.optJSONArray("entries")?.entries().orEmpty()
                            .filter { (queueState != "PENDING" || it.optBoolean("pending")) &&
                                (reviewId == null || it.optLong("id") == reviewId) }
                        if (entries.isEmpty()) PortalCard { Text("暂无拒绝派单申请。", style = MaterialTheme.typography.bodyMedium) }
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
                        var feeInput by remember(data.opt("checkFee")) { mutableStateOf(data.opt("checkFee")?.toString().orEmpty()) }
                        var facCode by remember { mutableStateOf("") }
                        var facName by remember { mutableStateOf("") }
                        var facLoc by remember { mutableStateOf("") }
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
                        PortalCard {
                            Text("登记新餐厅", style = MaterialTheme.typography.titleMedium)
                            OutlinedTextField(value = noteInput, onValueChange = { noteInput = it }, label = { Text("餐厅名称") }, modifier = Modifier.fillMaxWidth(), enabled = !saving)
                            OutlinedTextField(value = extraInput, onValueChange = { extraInput = it }, label = { Text("餐厅地址") }, modifier = Modifier.fillMaxWidth(), enabled = !saving)
                            Button(
                                onClick = {
                                    submit(
                                        "/admin/catalog/restaurants",
                                        JSONObject().put("name", noteInput).put("address", extraInput),
                                        "新餐厅已登记。",
                                        updateList = true,
                                    )
                                },
                                enabled = !saving && noteInput.isNotBlank(),
                                modifier = Modifier.fillMaxWidth(),
                            ) { Text("登记餐厅") }
                        }
                        PortalCard {
                            Text("登记新公共设施", style = MaterialTheme.typography.titleMedium)
                            OutlinedTextField(value = facCode, onValueChange = { facCode = it }, label = { Text("设施编号（如 LAMP-09）") }, singleLine = true, modifier = Modifier.fillMaxWidth(), enabled = !saving)
                            OutlinedTextField(value = facName, onValueChange = { facName = it }, label = { Text("设施名称") }, singleLine = true, modifier = Modifier.fillMaxWidth(), enabled = !saving)
                            OutlinedTextField(value = facLoc, onValueChange = { facLoc = it }, label = { Text("所在位置") }, singleLine = true, modifier = Modifier.fillMaxWidth(), enabled = !saving)
                            Button(
                                onClick = {
                                    submit(
                                        "/admin/catalog/facilities",
                                        JSONObject().put("code", facCode).put("name", facName).put("location", facLoc).put("category", "LIGHTING"),
                                        "公共设施已登记。",
                                        updateList = true,
                                    )
                                    facCode = ""
                                    facName = ""
                                    facLoc = ""
                                },
                                enabled = !saving && facCode.isNotBlank() && facLoc.isNotBlank(),
                                modifier = Modifier.fillMaxWidth(),
                            ) { Text("登记设施") }
                        }
                        PortalCard {
                            Text("社区餐厅（${rests.size}）", style = MaterialTheme.typography.titleMedium)
                            rests.forEach { r ->
                                PortalInfoRow(r.field("name"), "${r.field("address")} · ${if (r.optBoolean("enabled")) "启用" else "停用"}")
                            }
                        }
                        PortalCard {
                            Text("公共设施台账（${facs.size}）", style = MaterialTheme.typography.titleMedium)
                            facs.forEach { f ->
                                PortalInfoRow("${f.field("code")} ${f.field("name")}", "${f.field("category")} · ${f.field("location")}")
                            }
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
                        if (entries.isEmpty()) PortalCard { Text("暂无家庭业务交接事项。", style = MaterialTheme.typography.bodyMedium) }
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
                        if (module == StaffModule.AdminHouseholdAudit) PortalCard {
                            Text("家庭归属与户号核对概览", style = MaterialTheme.typography.titleMedium)
                            PortalInfoRow("多家庭归属冲突", "${conflicts.size} 条")
                            PortalInfoRow("待审户号关联申请", "${data.optLong("pendingUtilityLinks", 0)} 条")
                            PortalInfoRow("本社区在册家庭", "${homes.size} 户")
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
                        if (module == StaffModule.AdminHouseholdAudit && conflicts.isNotEmpty()) {
                            PortalCard {
                                Text("归属冲突明细", style = MaterialTheme.typography.titleMedium)
                                conflicts.forEach { c ->
                                    PortalInfoRow("${c.field("displayName")}（${c.field("username")}）", "家庭 #${c.getLong("householdId")} ${c.field("householdName")}")
                                }
                            }
                        }
                        if (module == StaffModule.AdminHouseholdAudit) PortalCard {
                            Text("在册家庭列表", style = MaterialTheme.typography.titleMedium)
                            if (homes.isEmpty()) Text("暂无在册家庭。", style = MaterialTheme.typography.bodySmall)
                            homes.forEach { h ->
                                PortalInfoRow("#${h.getLong("id")} ${h.field("name")}", "负责人：${h.field("ownerName")}")
                            }
                        }
                    }

                    StaffModule.AdminReports -> {
                        val reports = data.optJSONArray("reports")?.entries().orEmpty()
                        if (reports.isEmpty()) PortalCard { Text("暂无邻里广场举报记录。", style = MaterialTheme.typography.bodyMedium) }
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AdminBillHeading(bill: JSONObject) {
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("${bill.field("kindLabel")}账单 #${bill.getLong("id")}", style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.align(Alignment.CenterVertically))
        val status = bill.field("statusLabel")
        StatusPill(status, statusTone(status), Modifier.align(Alignment.CenterVertically))
    }
}
