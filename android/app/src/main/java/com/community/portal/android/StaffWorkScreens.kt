package com.community.portal.android

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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

internal enum class StaffModule(val title: String) {
    MealOrders("助餐订单"),
    CourierDeliveries("我的配送"),
    PlanChanges("周期变更审批"),
    RepairDispatches("我的派单"),
    CarerTasks("照护需求与任务"),
    AdminRepairs("报修与便民管理"),
    AdminRegistrations("账号审核"),
    AdminPostReviews("帖子审核"),
    AdminWishes("愿望清单管理"),
    AdminEvents("活动管理"),
    RestaurantMenu("菜单和供餐"),
    AdminBills("水电管理"),
    AdminIncidents("异常中心"),
    AdminPetQualifications("宠物照护审核"),
    AdminPetRefusals("拒绝派单申请"),
    AdminCatalog("社区基础资料"),
    AdminPartners("合作人员"),
    AdminHandoffs("家庭业务交接"),
    AdminHouseholdAudit("家庭归属核对"),
    AdminUtilityLinks("户号关联"),
    AdminReports("处理举报"),
}

@Composable
internal fun StaffWorkScreen(
    api: AccountApi,
    module: StaffModule,
    onBack: () -> Unit,
    onExpired: () -> Unit,
    initialId: Long? = null,
    queueState: String? = null,
    reviewId: Long? = null,
) {
    if (module == StaffModule.RestaurantMenu) {
        RestaurantMenuScreen(api, onBack, onExpired)
        return
    }
    if (module == StaffModule.AdminBills) {
        AdminBillsScreen(api, onBack, onExpired, initialId)
        return
    }
    if (module in setOf(
            StaffModule.AdminIncidents,
            StaffModule.AdminPetQualifications,
            StaffModule.AdminPetRefusals,
            StaffModule.AdminCatalog,
            StaffModule.AdminPartners,
            StaffModule.AdminHandoffs,
            StaffModule.AdminHouseholdAudit,
            StaffModule.AdminUtilityLinks,
            StaffModule.AdminReports,
        )
    ) {
        AdminExtraWorkScreen(api, module, onBack, onExpired, initialId, queueState, reviewId)
        return
    }
    val scope = rememberCoroutineScope()
    val scroll = rememberScrollState()
    var selectedId by remember(module, initialId) { mutableLongStateOf(initialId ?: 0L) }
    var listData by remember { mutableStateOf<JSONObject?>(null) }
    var detailData by remember { mutableStateOf<JSONObject?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var notice by remember { mutableStateOf("") }

    // Inline inputs
    var selectedCourier by remember { mutableStateOf("") }
    var selectedPartner by remember { mutableStateOf("") }
    var noteInput by remember { mutableStateOf("") }
    var wishStatus by remember { mutableStateOf("REVIEWING") }
    var pickedPhotoUri by remember { mutableStateOf<Uri?>(null) }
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
            noteInput = ""
            error = ""
            notice = ""
            reload++
        } else {
            onBack()
        }
    }

    BackHandler { back() }

    var reviewPage by remember { mutableIntStateOf(1) }
    LaunchedEffect(module, selectedId, reload, reviewPage) {
        loading = true
        error = ""
        try {
            if (selectedId > 0L) {
                detailData = when (module) {
                    StaffModule.MealOrders, StaffModule.CourierDeliveries -> api.get("/staff/meals/orders/$selectedId")
                    StaffModule.RepairDispatches, StaffModule.AdminRepairs -> api.get("/staff/repairs/$selectedId")
                    StaffModule.CarerTasks -> api.get("/staff/pets/$selectedId")
                    else -> null
                }
            } else {
                val state = queueState?.let { "&state=$it" }.orEmpty()
                listData = when (module) {
                    StaffModule.MealOrders, StaffModule.CourierDeliveries -> api.get("/staff/meals/orders?page=1")
                    StaffModule.PlanChanges -> api.get("/staff/plan-changes")
                    StaffModule.RepairDispatches, StaffModule.AdminRepairs -> api.get("/staff/repairs?page=1")
                    StaffModule.CarerTasks -> api.get("/staff/pets?page=1")
                    StaffModule.AdminRegistrations -> api.get("/admin/registrations?page=$reviewPage$state")
                    StaffModule.AdminPostReviews -> if (reviewId != null) api.get("/admin/square/reviews/$reviewId")
                    else api.get("/admin/square/reviews?page=$reviewPage$state")
                    StaffModule.AdminWishes -> api.get("/admin/square/wishes")
                    StaffModule.AdminEvents -> api.get("/admin/square/events")
                    else -> null
                }
            }
        } catch (failure: Exception) {
            error = problem(failure, "暂时无法加载数据，请刷新重试。")
        } finally {
            loading = false
        }
    }

    fun postAction(path: String, body: JSONObject = JSONObject(), successText: String, updatesDetail: Boolean = false) {
        if (saving) return
        saving = true
        error = ""
        notice = ""
        scope.launch {
            try {
                val res = api.send(path, "POST", body)
                if (updatesDetail) detailData = res
                else if (module in setOf(StaffModule.AdminRegistrations, StaffModule.AdminPostReviews)) reload++
                else listData = res
                noteInput = ""
                notice = successText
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
                title = if (selectedId > 0L) "${module.title} #$selectedId" else module.title,
                backLabel = if (initialId != null) "返回" else if (selectedId > 0L) "列表" else "工作台",
                onBack = ::back,
                busy = busy,
                actionLabel = "刷新",
                onAction = { error = ""; notice = ""; reload++ },
            )
            PortalPageTransition(selectedId > 0L, modifier = Modifier.weight(1f), forward = selectedId > 0L) { inDetail ->
                val pageScroll = if (!inDetail) scroll else rememberScrollState()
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
                        when (module) {
                            StaffModule.MealOrders, StaffModule.CourierDeliveries -> {
                                val rows = listData?.optJSONArray("entries")?.entries().orEmpty()
                                if (listData != null && rows.isEmpty()) PortalEmptyCard("暂无待处理的助餐订单。")
                                rows.forEach { row ->
                                    val id = row.optLong("id")
                                    PortalCard(onClick = { if (!busy) selectedId = id }) {
                                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                            Text("订单 #$id · ${row.field("restaurantName")}", style = MaterialTheme.typography.titleMedium)
                                            StatusPill(row.field("statusLabel"), statusTone(row.field("statusLabel")))
                                        }
                                        if (row.field("dishes").isNotBlank()) Text(row.field("dishes"), style = MaterialTheme.typography.bodySmall)
                                        Text("${row.field("time")} · ${row.field("modeLabel")}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                            }

                            StaffModule.PlanChanges -> {
                                val rows = listData?.optJSONArray("requests")?.entries().orEmpty()
                                if (listData != null && rows.isEmpty()) PortalEmptyCard("暂无待确认的周期变更申请。")
                                rows.forEach { row ->
                                    val id = row.optLong("id")
                                    PortalCard {
                                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                            Text("变更 #$id · ${row.field("kindLabel")}", style = MaterialTheme.typography.titleMedium)
                                            StatusPill("待确认", PortalTone.Warning)
                                        }
                                        PortalInfoRow("原时段", "${row.field("oldDate")} ${row.field("oldStart").take(5)}–${row.field("oldEnd").take(5)}")
                                        if (row.field("newDate").isNotBlank()) {
                                            PortalInfoRow("申请时段", "${row.field("newDate")} ${row.field("newStart").take(5)}–${row.field("newEnd").take(5)}")
                                        }
                                        PortalInfoRow("原因", row.field("reason"))
                                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            Button(
                                                onClick = { postAction("/staff/plan-changes/$id", JSONObject().put("approve", true), "已同意变更 #$id。") },
                                                enabled = !busy,
                                                modifier = Modifier.weight(1f),
                                            ) { Text("同意变更") }
                                            OutlinedButton(
                                                onClick = { postAction("/staff/plan-changes/$id", JSONObject().put("approve", false), "已拒绝变更 #$id。") },
                                                enabled = !busy,
                                                modifier = Modifier.weight(1f),
                                            ) { Text("拒绝") }
                                        }
                                    }
                                }
                            }

                            StaffModule.RepairDispatches, StaffModule.AdminRepairs -> {
                                val rows = listData?.optJSONArray("entries")?.entries().orEmpty()
                                if (listData != null && rows.isEmpty()) PortalEmptyCard("暂无报修与便民工单。")
                                rows.forEach { row ->
                                    val id = row.optLong("id")
                                    PortalCard(onClick = { if (!busy) selectedId = id }) {
                                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                            Text("工单 #$id · ${row.field("category")}", style = MaterialTheme.typography.titleMedium)
                                            StatusPill(row.field("statusLabel"), statusTone(row.field("statusLabel")))
                                        }
                                        if (row.field("location").isNotBlank()) Text(row.field("location"), style = MaterialTheme.typography.bodyMedium)
                                        Text(row.field("updatedAt"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                            }

                            StaffModule.CarerTasks -> {
                                val rows = listData?.optJSONArray("entries")?.entries().orEmpty()
                                var showQual by remember { mutableStateOf(false) }
                                var qualKind by remember { mutableStateOf("CAT") }
                                var qualExp by remember { mutableStateOf("") }
                                PortalCard {
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                        Text("照护接单资格申请", style = MaterialTheme.typography.titleMedium)
                                        TextButton(onClick = { showQual = !showQual }, enabled = !busy) { Text(if (showQual) "收起" else "申请资格") }
                                    }
                                    if (showQual) {
                                        ChoiceMenu("宠物类型", qualKind, listOf("CAT" to "猫", "DOG" to "狗", "OTHER" to "其他小宠"), !busy) { qualKind = it }
                                        OutlinedTextField(qualExp, { qualExp = it }, Modifier.fillMaxWidth(), enabled = !busy, label = { Text("照护经验与申请理由 *") })
                                        Button(
                                            onClick = {
                                                postAction(
                                                    "/staff/pets/qualification",
                                                    JSONObject().put("kind", qualKind).put("experience", qualExp.trim()),
                                                    "照护资格申请已提交管理员审核。",
                                                )
                                                qualExp = ""
                                                showQual = false
                                            },
                                            enabled = !busy && qualExp.isNotBlank(),
                                            modifier = Modifier.fillMaxWidth(),
                                        ) { Text("提交资格申请") }
                                    }
                                }
                                if (listData != null && rows.isEmpty()) PortalEmptyCard("暂无可见的宠物照护任务。")
                                rows.forEach { row ->
                                    val id = row.optLong("id")
                                    PortalCard(onClick = { if (!busy) selectedId = id }) {
                                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                            Text("照护 #$id · ${row.field("kind")}", style = MaterialTheme.typography.titleMedium)
                                            StatusPill(row.field("status"), statusTone(row.field("status")))
                                        }
                                        Text("${row.field("start")} 至 ${row.field("end")}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                            Text(row.field("services"), style = MaterialTheme.typography.bodySmall)
                                            Text("¥${row.field("fee")} / ${row.field("feeBasis")}", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                                        }
                                    }
                                }
                            }

                            StaffModule.AdminRegistrations -> {
                                val rows = listData?.optJSONArray("entries")?.entries().orEmpty()
                                if (listData != null && rows.isEmpty()) PortalEmptyCard("暂无待审核账号申请。")
                                rows.forEach { row ->
                                    val id = row.optLong("id")
                                    val status = row.field("status")
                                    val (statusLabel, tone) = when (status) {
                                        "PENDING" -> "待审核" to PortalTone.Warning
                                        "ENABLED" -> "已启用" to PortalTone.Success
                                        "REJECTED" -> "已驳回" to PortalTone.Danger
                                        "REVIEW_REQUIRED" -> "待身份复核" to PortalTone.Warning
                                        else -> status.ifBlank { "状态未知" } to PortalTone.Neutral
                                    }
                                    PortalCard {
                                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp),
                                            verticalAlignment = Alignment.Top) {
                                            Text(row.field("displayName"), modifier = Modifier.weight(1f),
                                                style = MaterialTheme.typography.titleMedium)
                                            StatusPill(statusLabel, tone)
                                        }
                                        Text(row.field("username"), modifier = Modifier.fillMaxWidth(),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        PortalInfoRow("申请身份", row.field("roleLabel"))
                                        PortalInfoRow("提交时间", row.field("registeredAt"))
                                        if (status == "PENDING") {
                                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                Button(
                                                    onClick = {
                                                        postAction("/admin/registrations/$id", JSONObject().put("decision", "ENABLED").put("note", "移动端审核通过"), "已批准账号 ${row.field("username")}。")
                                                    },
                                                    enabled = !busy,
                                                    modifier = Modifier.weight(1f),
                                                ) { Text("批准启用") }
                                                OutlinedButton(
                                                    onClick = {
                                                        postAction("/admin/registrations/$id", JSONObject().put("decision", "REJECTED").put("note", "信息不符"), "已驳回账号 ${row.field("username")}。")
                                                    },
                                                    enabled = !busy,
                                                    modifier = Modifier.weight(1f),
                                                ) { Text("驳回") }
                                            }
                                        }
                                    }
                                }
                                val lastPage = listData?.optInt("lastPage", 1) ?: 1
                                if (lastPage > 1) Row(Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    TextButton(onClick = { reviewPage-- }, enabled = !busy && reviewPage > 1) { Text("上一页") }
                                    Text("$reviewPage / $lastPage")
                                    TextButton(onClick = { reviewPage++ }, enabled = !busy && reviewPage < lastPage) { Text("下一页") }
                                }
                            }

                            StaffModule.AdminPostReviews -> {
                                val rows = listData?.optJSONArray("entries")?.entries().orEmpty()
                                if (listData != null && rows.isEmpty()) PortalEmptyCard("暂无待审核帖子。")
                                rows.forEach { row ->
                                    val id = row.optLong("id")
                                    val version = row.optInt("version", 1)
                                    val status = row.field("status")
                                    PortalCard {
                                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                            Text(row.field("title"), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                                            StatusPill(row.field("statusLabel"), statusTone(row.field("statusLabel")))
                                        }
                                        Text("${row.field("category")} · ${row.field("author")} · ${row.field("createdAt")}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        Text(row.field("body"), style = MaterialTheme.typography.bodyMedium)
                                        if (status == "PENDING") {
                                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                Button(
                                                    onClick = {
                                                        postAction("/admin/square/reviews/$id", JSONObject().put("version", version).put("decision", "APPROVED").put("reason", "审核通过"), "已通过帖子 #$id。")
                                                    },
                                                    enabled = !busy,
                                                    modifier = Modifier.weight(1f),
                                                ) { Text("审核通过") }
                                                OutlinedButton(
                                                    onClick = {
                                                        postAction("/admin/square/reviews/$id", JSONObject().put("version", version).put("decision", "REJECTED").put("reason", "内容不符合社区规范"), "已驳回帖子 #$id。")
                                                    },
                                                    enabled = !busy,
                                                    modifier = Modifier.weight(1f),
                                                ) { Text("驳回") }
                                            }
                                        }
                                    }
                                }
                                val lastPage = listData?.optInt("lastPage", 1) ?: 1
                                if (lastPage > 1) Row(Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    TextButton(onClick = { reviewPage-- }, enabled = !busy && reviewPage > 1) { Text("上一页") }
                                    Text("$reviewPage / $lastPage")
                                    TextButton(onClick = { reviewPage++ }, enabled = !busy && reviewPage < lastPage) { Text("下一页") }
                                }
                            }

                            StaffModule.AdminWishes -> {
                                val rows = listData?.optJSONArray("wishes")?.entries().orEmpty()
                                if (listData != null && rows.isEmpty()) PortalEmptyCard("暂无社区愿望清单。")
                                rows.forEach { row ->
                                    val id = row.optLong("id")
                                    val rev = row.optInt("revision", 0)
                                    val finished = row.field("status") in listOf("DONE", "DECLINED")
                                    PortalCard {
                                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                            Text(row.field("title"), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                                            StatusPill(row.field("statusLabel"), statusTone(row.field("statusLabel")))
                                        }
                                        Text(row.field("description"), style = MaterialTheme.typography.bodyMedium)
                                        Text("${row.field("author")} · 支持 ${row.optLong("supporters")} · ${row.field("createdAt")}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        if (!finished) {
                                            ChoiceMenu(
                                                "更新状态",
                                                wishStatus,
                                                listOf("REVIEWING" to "处理中", "DONE" to "已完成", "DECLINED" to "暂不办理"),
                                                !busy,
                                            ) { wishStatus = it }
                                            OutlinedTextField(
                                                value = noteInput,
                                                onValueChange = { noteInput = it },
                                                label = { Text("跟进说明") },
                                                singleLine = true,
                                                modifier = Modifier.fillMaxWidth(),
                                                enabled = !busy,
                                            )
                                            Button(
                                                onClick = {
                                                    if (noteInput.trim().isEmpty()) {
                                                        error = "请填写跟进说明。"
                                                    } else {
                                                        postAction("/admin/square/wishes/$id", JSONObject().put("revision", rev).put("status", wishStatus).put("note", noteInput.trim()), "已更新愿望 #$id 状态。")
                                                    }
                                                },
                                                enabled = !busy,
                                                modifier = Modifier.fillMaxWidth(),
                                            ) { Text("保存处理进度") }
                                        }
                                    }
                                }
                            }

                            StaffModule.AdminEvents -> {
                                val rows = listData?.optJSONArray("events")?.entries().orEmpty()
                                var evName by remember { mutableStateOf("") }
                                var evLoc by remember { mutableStateOf("") }
                                var evDesc by remember { mutableStateOf("") }
                                var evStart by remember { mutableStateOf(PortalDateTimeInput()) }
                                var evEnd by remember { mutableStateOf(PortalDateTimeInput()) }
                                val startsAt = evStart.timestamp()
                                val endsAt = evEnd.timestamp()
                                val validInterval = startsAt != null && endsAt != null && endsAt.isAfter(startsAt)
                                var evCap by remember { mutableStateOf("") }
                                PortalCard {
                                    Text("发布新社区活动", style = MaterialTheme.typography.titleMedium)
                                    OutlinedTextField(evName, { evName = it }, Modifier.fillMaxWidth(), enabled = !busy, singleLine = true, label = { Text("活动名称") })
                                    OutlinedTextField(evLoc, { evLoc = it }, Modifier.fillMaxWidth(), enabled = !busy, singleLine = true, label = { Text("活动地点") })
                                    OutlinedTextField(evDesc, { evDesc = it }, Modifier.fillMaxWidth(), enabled = !busy, label = { Text("活动简介") })
                                    PortalDateTimeChoice("活动开始", evStart, !busy) { evStart = it }
                                    PortalDateTimeChoice("活动结束", evEnd, !busy) { evEnd = it }
                                    if (startsAt != null && endsAt != null && !validInterval) {
                                        Text("结束时间须晚于开始时间。", color = MaterialTheme.colorScheme.error)
                                    }
                                    OutlinedTextField(evCap, { evCap = it }, Modifier.fillMaxWidth(), enabled = !busy, singleLine = true, label = { Text("人数上限（留空不限）") })
                                    Button(
                                        onClick = {
                                            postAction(
                                                "/admin/square/events",
                                                JSONObject()
                                                    .put("name", evName)
                                                    .put("location", evLoc)
                                                    .put("description", evDesc)
                                                    .put("startsAt", startsAt.toString())
                                                    .put("endsAt", endsAt.toString())
                                                    .put("capacity", evCap.trim().toIntOrNull() ?: JSONObject.NULL),
                                                "新社区活动已发布。",
                                            )
                                            evName = ""
                                            evLoc = ""
                                            evDesc = ""
                                        },
                                        enabled = !busy && evName.isNotBlank() && validInterval,
                                        modifier = Modifier.fillMaxWidth(),
                                    ) { Text("发布活动") }
                                }
                                if (listData != null && rows.isEmpty()) PortalEmptyCard("暂无社区活动。")
                                rows.forEach { row ->
                                    val id = row.optLong("id")
                                    val cancelled = row.optBoolean("cancelled", false)
                                    val cap = if (row.isNull("capacity")) "不限人数" else "${row.optLong("signedCount")} / ${row.optInt("capacity")} 人"
                                    PortalCard {
                                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                            Text(row.field("name"), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                                            StatusPill(row.field("status"), statusTone(row.field("status")))
                                        }
                                        PortalInfoRow("地点", row.field("location"))
                                        PortalInfoRow("时间", "${row.field("startsAt")} – ${row.field("endsAt")}")
                                        PortalInfoRow("报名人数", cap)
                                        if (!cancelled) {
                                            OutlinedButton(
                                                onClick = { postAction("/admin/square/events/$id/cancel", JSONObject(), "已取消活动 #$id。") },
                                                enabled = !busy,
                                                modifier = Modifier.fillMaxWidth(),
                                            ) { Text("取消活动") }
                                        }
                                    }
                                }
                            }

                            else -> Unit
                        }
                    } else {
                        val d = detailData
                        if (d != null) {
                            when (module) {
                                StaffModule.MealOrders, StaffModule.CourierDeliveries -> {
                                    PortalCard {
                                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                            Text("订单 #${d.optLong("id")} · ${d.field("restaurantName")}", style = MaterialTheme.typography.titleLarge)
                                            StatusPill(d.field("statusLabel"), statusTone(d.field("statusLabel")))
                                        }
                                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                        PortalInfoRow("时段", d.field("time"))
                                        PortalInfoRow("方式", d.field("modeLabel"))
                                        PortalInfoRow("就餐人", d.field("dinerName"))
                                        PortalInfoRow("联系人", d.field("contactName"))
                                        PortalInfoRow("联系电话", d.field("contactPhone"))
                                        PortalInfoRow("送餐地址", d.field("deliveryAddress"))
                                        PortalInfoRow("偏好", d.field("preferences"))
                                        PortalInfoRow("忌口", d.field("restrictions"))
                                        if (!d.isNull("total")) PortalInfoRow("合计", "¥" + d.field("total"))
                                        if (d.field("preparationBlock").isNotBlank()) {
                                            PortalBanner(d.field("preparationBlock"), isError = true)
                                        }
                                        val nextStatus = d.field("nextStatus")
                                        if (nextStatus.isNotBlank()) {
                                            Button(
                                                onClick = {
                                                    postAction(
                                                        "/staff/meals/orders/$selectedId/advance",
                                                        JSONObject().put("status", nextStatus),
                                                        "已推进至「${d.field("nextLabel")}」。",
                                                        updatesDetail = true,
                                                    )
                                                },
                                                enabled = !busy,
                                                modifier = Modifier.fillMaxWidth(),
                                            ) { Text("推进状态：${d.field("nextLabel")}") }
                                        }
                                    }
                                    val couriers = d.optJSONArray("couriers")?.entries().orEmpty()
                                        .map { it.optLong("id").toString() to it.field("name") }
                                    if (couriers.isNotEmpty()) {
                                        PortalCard {
                                            Text("分配配送员", style = MaterialTheme.typography.titleMedium)
                                            ChoiceMenu("配送员", selectedCourier, couriers, !busy) { selectedCourier = it }
                                            Button(
                                                onClick = {
                                                    val cid = selectedCourier.toLongOrNull()
                                                    if (cid == null) error = "请选择配送员。"
                                                    else postAction(
                                                        "/staff/meals/orders/$selectedId/assign",
                                                        JSONObject().put("courierId", cid),
                                                        "已分配配送员。",
                                                        updatesDetail = true,
                                                    )
                                                },
                                                enabled = !busy,
                                                modifier = Modifier.fillMaxWidth(),
                                            ) { Text("确认分配") }
                                        }
                                    }
                                }

                                StaffModule.RepairDispatches, StaffModule.AdminRepairs -> {
                                    PortalCard {
                                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                            Text("工单 #${d.optLong("id")} · ${d.field("category")}", style = MaterialTheme.typography.titleLarge)
                                            StatusPill(d.field("statusLabel"), statusTone(d.field("statusLabel")))
                                        }
                                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                        PortalInfoRow("位置", d.field("location"))
                                        PortalInfoRow("跟进人", d.field("coordinator"))
                                        if (d.field("description").isNotBlank()) Text(d.field("description"))
                                        if (d.optBoolean("canStart", false)) {
                                            Button(
                                                onClick = { postAction("/staff/repairs/$selectedId/begin", JSONObject(), "已登记开始处理。", updatesDetail = true) },
                                                enabled = !busy,
                                                modifier = Modifier.fillMaxWidth(),
                                            ) { Text("开始处理") }
                                        }
                                        if (d.optBoolean("canSubmitResult", false) || d.optBoolean("canAccept", false) || d.optBoolean("canInspect", false)) {
                                            OutlinedTextField(
                                                value = noteInput,
                                                onValueChange = { noteInput = it },
                                                label = { Text("处理说明 / 备注") },
                                                minLines = 2,
                                                modifier = Modifier.fillMaxWidth(),
                                                enabled = !busy,
                                            )
                                            if (d.optBoolean("canSubmitResult", false)) {
                                                OutlinedButton(
                                                    onClick = { photoPicker.launch("image/*") },
                                                    enabled = !busy,
                                                    modifier = Modifier.fillMaxWidth(),
                                                ) { Text(if (pickedPhotoUri == null) "选择现场完工照片（可选）" else "已选完工照片 · 点击重选") }
                                                Button(
                                                    onClick = {
                                                        if (pickedPhotoUri != null) {
                                                            saving = true
                                                            error = ""
                                                            notice = ""
                                                            scope.launch {
                                                                try {
                                                                    detailData = api.submitStaffDish(
                                                                        "/staff/repairs/$selectedId/result-photo",
                                                                        mapOf("note" to noteInput.trim()),
                                                                        pickedPhotoUri,
                                                                    )
                                                                    noteInput = ""
                                                                    pickedPhotoUri = null
                                                                    notice = "已提交处理结果与完工照片。"
                                                                } catch (failure: Exception) {
                                                                    error = problem(failure)
                                                                } finally {
                                                                    saving = false
                                                                }
                                                            }
                                                        } else {
                                                            postAction("/staff/repairs/$selectedId/result", JSONObject().put("note", noteInput.trim()), "已提交处理结果。", updatesDetail = true)
                                                        }
                                                    },
                                                    enabled = !busy,
                                                    modifier = Modifier.fillMaxWidth(),
                                                ) { Text("提交处理结果") }
                                            }
                                            if (d.optBoolean("canAccept", false)) {
                                                Button(
                                                    onClick = { postAction("/staff/repairs/$selectedId/accept", JSONObject().put("note", noteInput.trim().ifBlank { "已受理" }), "已受理工单。", updatesDetail = true) },
                                                    enabled = !busy,
                                                    modifier = Modifier.fillMaxWidth(),
                                                ) { Text("受理工单") }
                                            }
                                            if (d.optBoolean("canInspect", false)) {
                                                Button(
                                                    onClick = { postAction("/staff/repairs/$selectedId/inspect", JSONObject().put("note", noteInput.trim().ifBlank { "验收通过" }), "已验收通过。", updatesDetail = true) },
                                                    enabled = !busy,
                                                    modifier = Modifier.fillMaxWidth(),
                                                ) { Text("验收通过") }
                                            }
                                        }
                                    }
                                    if (d.optBoolean("canQuote", false)) {
                                        var quoteKind by remember { mutableStateOf("ONSITE") }
                                        var quoteAmount by remember { mutableStateOf("") }
                                        var quoteNote by remember { mutableStateOf("") }
                                        PortalCard {
                                            Text("提交便民报价", style = MaterialTheme.typography.titleMedium)
                                            ChoiceMenu(
                                                "费用类型",
                                                quoteKind,
                                                listOf(
                                                    "WATER" to "送水总价",
                                                    "CHECK" to "上门检查费",
                                                    "ONSITE" to "现场疏通报价",
                                                    "PUBLIC" to "公共项目报价",
                                                    "EXTRA" to "追加费用",
                                                ),
                                                !busy,
                                            ) { quoteKind = it }
                                            OutlinedTextField(quoteAmount, { quoteAmount = it }, Modifier.fillMaxWidth(), enabled = !busy, singleLine = true, label = { Text("报价金额（元）") })
                                            OutlinedTextField(quoteNote, { quoteNote = it }, Modifier.fillMaxWidth(), enabled = !busy, label = { Text("报价说明") })
                                            Button(
                                                onClick = {
                                                    val amt = quoteAmount.trim().toDoubleOrNull()
                                                    if (amt == null) error = "请填写有效金额。"
                                                    else {
                                                        postAction(
                                                            "/staff/repairs/$selectedId/quote",
                                                            JSONObject().put("kind", quoteKind).put("amount", amt).put("note", quoteNote.trim()),
                                                            "便民报价已提交。",
                                                            updatesDetail = true,
                                                        )
                                                        quoteAmount = ""
                                                        quoteNote = ""
                                                    }
                                                },
                                                enabled = !busy && quoteAmount.isNotBlank(),
                                                modifier = Modifier.fillMaxWidth(),
                                            ) { Text("提交报价") }
                                        }
                                    }
                                    val partners = d.optJSONArray("partners")?.entries().orEmpty()
                                        .map { it.optLong("id").toString() to it.field("name") }
                                    if (d.optBoolean("canAssign", false) && partners.isNotEmpty()) {
                                        PortalCard {
                                            Text("分派合作人员", style = MaterialTheme.typography.titleMedium)
                                            ChoiceMenu("合作人员", selectedPartner, partners, !busy) { selectedPartner = it }
                                            Button(
                                                onClick = {
                                                    val pid = selectedPartner.toLongOrNull()
                                                    if (pid == null) error = "请选择合作人员。"
                                                    else postAction("/staff/repairs/$selectedId/assign", JSONObject().put("assigneeId", pid), "已派单。", updatesDetail = true)
                                                },
                                                enabled = !busy,
                                                modifier = Modifier.fillMaxWidth(),
                                            ) { Text("确认派单") }
                                        }
                                    }
                                }

                                StaffModule.CarerTasks -> {
                                    val task = d.getJSONObject("task")
                                    PortalCard {
                                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                            Text("照护 #${task.optLong("id")} · ${task.field("kind")}", style = MaterialTheme.typography.titleLarge)
                                            StatusPill(task.field("status"), statusTone(task.field("status")))
                                        }
                                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                        PortalInfoRow("宠物", d.field("petName"))
                                        PortalInfoRow("时段", "${task.field("start")} 至 ${task.field("end")}")
                                        PortalInfoRow("模拟报酬", "¥${task.field("fee")} / ${task.field("feeBasis")}")
                                        PortalInfoRow("照护卡", d.field("careCard"))
                                        PortalInfoRow("入户地址", d.field("address"))
                                        PortalInfoRow("联系方式", d.field("contact"))
                                        PortalInfoRow("交接说明", d.field("handover"))
                                        if (d.optBoolean("canArrive", false)) {
                                            Button(
                                                onClick = { postAction("/staff/pets/$selectedId/arrive", JSONObject(), "已登记到达。", updatesDetail = true) },
                                                enabled = !busy,
                                                modifier = Modifier.fillMaxWidth(),
                                            ) { Text("登记到达") }
                                        }
                                        if (d.optBoolean("canReceiveKey", false)) {
                                            OutlinedButton(
                                                onClick = { postAction("/staff/pets/$selectedId/keys/RECEIVE", JSONObject(), "已确认领取实体钥匙。", updatesDetail = true) },
                                                enabled = !busy,
                                                modifier = Modifier.fillMaxWidth(),
                                            ) { Text("确认领取实体钥匙") }
                                        }
                                        if (d.optBoolean("canReturnKey", false)) {
                                            OutlinedButton(
                                                onClick = { postAction("/staff/pets/$selectedId/keys/RETURN", JSONObject(), "已确认归还实体钥匙。", updatesDetail = true) },
                                                enabled = !busy,
                                                modifier = Modifier.fillMaxWidth(),
                                            ) { Text("确认归还实体钥匙") }
                                        }
                                    }
                                    if (d.optBoolean("canApply", false)) {
                                        var applyStart by remember { mutableStateOf("09:30") }
                                        var applyNote by remember { mutableStateOf("") }
                                        PortalCard {
                                            Text("申请接单", style = MaterialTheme.typography.titleMedium)
                                            PortalTimeChoice("可上门时间", applyStart, !busy) { applyStart = it }
                                            OutlinedTextField(applyNote, { applyNote = it }, Modifier.fillMaxWidth(), enabled = !busy, label = { Text("接单说明") })
                                            Button(
                                                onClick = {
                                                    postAction(
                                                        "/staff/pets/$selectedId/apply",
                                                        JSONObject().put("startTime", applyStart.trim()).put("note", applyNote.trim()),
                                                        "已提交接单申请。",
                                                        updatesDetail = true,
                                                    )
                                                    applyNote = ""
                                                },
                                                enabled = !busy && applyStart.isNotBlank(),
                                                modifier = Modifier.fillMaxWidth(),
                                            ) { Text("提交接单申请") }
                                        }
                                    }
                                    val checklist = d.optJSONArray("checklist")?.entries().orEmpty()
                                    if (checklist.isNotEmpty()) {
                                        PortalCard {
                                            Text("照护清单", style = MaterialTheme.typography.titleMedium)
                                            checklist.forEach { item ->
                                                val doneAt = item.field("doneAt")
                                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                                    Text(item.field("label"), style = MaterialTheme.typography.bodyMedium)
                                                    if (doneAt.isNotBlank()) {
                                                        StatusPill("已完成", PortalTone.Success)
                                                    } else if (d.optBoolean("canCheck", false)) {
                                                        OutlinedButton(
                                                            onClick = { postAction("/staff/pets/$selectedId/checklist/${item.field("id")}", JSONObject(), "已完成「${item.field("label")}」。", updatesDetail = true) },
                                                            enabled = !busy,
                                                        ) { Text("标记完成") }
                                                    } else {
                                                        StatusPill("待完成", PortalTone.Neutral)
                                                    }
                                                }
                                            }
                                        }
                                    }
                                    if (d.optBoolean("canLeave", false)) {
                                        var doorsOk by remember { mutableStateOf(true) }
                                        var petOk by remember { mutableStateOf(true) }
                                        var leaveNote by remember { mutableStateOf("") }
                                        PortalCard {
                                            Text("提交离场回执", style = MaterialTheme.typography.titleMedium)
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
                                                enabled = !busy && leaveNote.isNotBlank(),
                                                modifier = Modifier.fillMaxWidth(),
                                            ) { Text("提交离场回执") }
                                        }
                                    }
                                    if (d.optBoolean("canRefuse", false)) {
                                        var refuseReason by remember { mutableStateOf("") }
                                        PortalCard {
                                            Text("申请拒绝派单", style = MaterialTheme.typography.titleMedium)
                                            OutlinedTextField(refuseReason, { refuseReason = it }, Modifier.fillMaxWidth(), enabled = !busy, label = { Text("无法履约原因 *") })
                                            OutlinedButton(
                                                onClick = {
                                                    postAction(
                                                        "/staff/pets/$selectedId/refusals",
                                                        JSONObject().put("reason", refuseReason.trim()),
                                                        "拒绝派单申请已提交管理员审核。",
                                                        updatesDetail = true,
                                                    )
                                                    refuseReason = ""
                                                },
                                                enabled = !busy && refuseReason.isNotBlank(),
                                                modifier = Modifier.fillMaxWidth(),
                                            ) { Text("提交拒绝派单申请") }
                                        }
                                    }
                                    PetExtraSection(api, selectedId, isResident = false, onExpired = onExpired)
                                }

                                else -> Unit
                            }
                        }
                    }
                }
            }
        }
    }
}
