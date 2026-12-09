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
    AdminCommunityMap("楼栋服务分布"),
    AdminMutualGifts("月度互助礼品"),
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
    if (module == StaffModule.CarerTasks) {
        CarerPetScreen(api, onBack, onExpired, initialId)
        return
    }
    if (module == StaffModule.AdminCommunityMap) {
        AdminCommunityMapScreen(api, onBack, onExpired)
        return
    }
    if (module == StaffModule.AdminMutualGifts) {
        AdminMutualGiftsScreen(api, onBack, onExpired)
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
    var inspectNote by remember { mutableStateOf("") }
    val wishStatuses = remember { mutableStateMapOf<Long, String>() }
    val wishNotes = remember { mutableStateMapOf<Long, String>() }
    var repairDetailTab by remember(selectedId) { mutableStateOf("WORK") }
    var showEventForm by remember { mutableStateOf(false) }
    var repairStatusFilter by remember(module) { mutableStateOf("") }
    var repairPage by remember(module) { mutableIntStateOf(1) }
    var previewPhoto by remember { mutableStateOf<Pair<String, Bitmap>?>(null) }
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
            inspectNote = ""
            previewPhoto = null
            error = ""
            notice = ""
            reload++
        } else {
            onBack()
        }
    }

    BackHandler { back() }

    var reviewPage by remember { mutableIntStateOf(1) }
    LaunchedEffect(module, selectedId, reload, reviewPage, repairPage, repairStatusFilter) {
        loading = true
        error = ""
        try {
            if (selectedId > 0L) {
                detailData = when (module) {
                    StaffModule.MealOrders, StaffModule.CourierDeliveries -> api.get("/staff/meals/orders/$selectedId")
                    StaffModule.RepairDispatches, StaffModule.AdminRepairs -> api.get("/staff/repairs/$selectedId")
                    else -> null
                }
            } else {
                val state = queueState?.let { "&state=$it" }.orEmpty()
                listData = when (module) {
                    StaffModule.MealOrders, StaffModule.CourierDeliveries -> api.get("/staff/meals/orders?page=1")
                    StaffModule.PlanChanges -> api.get("/staff/plan-changes")
                    StaffModule.RepairDispatches, StaffModule.AdminRepairs -> {
                        val suffix = if (repairStatusFilter.isBlank()) "" else "&status=$repairStatusFilter"
                        api.get("/staff/repairs?page=$repairPage$suffix")
                    }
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
                                val statusChoices = listOf(
                                    "" to "全部",
                                    "SUBMITTED" to "待受理",
                                    "ACCEPTED" to "已受理",
                                    "ASSIGNED" to "已派单",
                                    "AWAITING_INSPECTION" to "待验收",
                                    "COMPLETED" to "已完成",
                                )
                                PortalSegmentedTabs(
                                    options = statusChoices,
                                    selected = repairStatusFilter,
                                    onSelect = { key ->
                                        if (repairStatusFilter != key) {
                                            repairStatusFilter = key
                                            repairPage = 1
                                        }
                                    },
                                    enabled = !busy,
                                    scrollable = true,
                                )
                                if (listData != null && rows.isEmpty()) PortalEmptyCard("暂无报修与便民工单。")
                                rows.forEach { row ->
                                    val id = row.optLong("id")
                                    PortalCard(onClick = { if (!busy) selectedId = id }) {
                                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                            Text("工单 #$id · ${row.field("category")}", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                                            StatusPill(row.field("statusLabel"), statusTone(row.field("statusLabel")))
                                        }
                                        if (row.field("location").isNotBlank()) Text(row.field("location"), style = MaterialTheme.typography.bodyMedium)
                                        if (!row.isNull("mergedInto")) {
                                            StatusPill("已合并至 #${row.optLong("mergedInto")}", PortalTone.Neutral)
                                        }
                                        if (module == StaffModule.AdminRepairs && row.field("status") == "AWAITING_INSPECTION") {
                                            val isPrivate = row.optBoolean("privateService", false)
                                            Text(
                                                if (isPrivate) "待居民验收" else "待社区验收 · 点击进入验收",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = if (isPrivate) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary,
                                            )
                                        }
                                        Text(row.field("updatedAt"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                                val lastRepairPage = listData?.optInt("lastPage", 1) ?: 1
                                if (lastRepairPage > 1) {
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                        TextButton(onClick = { repairPage-- }, enabled = !busy && repairPage > 1) { Text("上一页") }
                                        Text("$repairPage / $lastRepairPage")
                                        TextButton(onClick = { repairPage++ }, enabled = !busy && repairPage < lastRepairPage) { Text("下一页") }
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
                                    val curStatus = wishStatuses[id] ?: "REVIEWING"
                                    val curNote = wishNotes[id].orEmpty()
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
                                                curStatus,
                                                listOf("REVIEWING" to "处理中", "DONE" to "已完成", "DECLINED" to "暂不办理"),
                                                !busy,
                                            ) { wishStatuses[id] = it }
                                            OutlinedTextField(
                                                value = curNote,
                                                onValueChange = { wishNotes[id] = it },
                                                label = { Text("跟进说明") },
                                                singleLine = true,
                                                modifier = Modifier.fillMaxWidth(),
                                                enabled = !busy,
                                            )
                                            Button(
                                                onClick = {
                                                    if (curNote.trim().isEmpty()) {
                                                        error = "请填写跟进说明。"
                                                    } else {
                                                        postAction("/admin/square/wishes/$id", JSONObject().put("revision", rev).put("status", curStatus).put("note", curNote.trim()), "已更新愿望 #$id 状态。")
                                                        wishNotes.remove(id)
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
                                OutlinedButton(
                                    onClick = { showEventForm = !showEventForm },
                                    enabled = !busy,
                                    modifier = Modifier.fillMaxWidth(),
                                ) { Text(if (showEventForm) "收起发布活动表单" else "＋ 发布新社区活动") }
                                PortalExpandable(showEventForm) {
                                    PortalCard {
                                        Text("发布新社区活动", style = MaterialTheme.typography.titleMedium)
                                        OutlinedTextField(evName, { evName = it }, Modifier.fillMaxWidth(), enabled = !busy, singleLine = true, label = { Text("活动名称") })
                                        OutlinedTextField(evLoc, { evLoc = it }, Modifier.fillMaxWidth(), enabled = !busy, singleLine = true, label = { Text("活动地点") })
                                        OutlinedTextField(evDesc, { evDesc = it }, Modifier.fillMaxWidth(), enabled = !busy, label = { Text("活动简介") })
                                        PortalDateTimeChoice("活动开始", evStart, !busy) { evStart = it }
                                        PortalDateTimeChoice("活动结束", evEnd, !busy) { evEnd = it }
                                        if (startsAt != null && endsAt != null && !validInterval) {
                                            Text("结束时间须晚于开始时间。", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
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
                                                showEventForm = false
                                            },
                                            enabled = !busy && evName.isNotBlank() && validInterval,
                                            modifier = Modifier.fillMaxWidth(),
                                        ) { Text("发布活动") }
                                    }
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
                                    val archived = d.optBoolean("archived", false)
                                    val primaryId = d.optLong("primaryRepairId", d.optLong("id"))
                                    val photos = d.optJSONArray("photos")?.entries().orEmpty()
                                    val quotes = d.optJSONArray("quotes")?.entries().orEmpty()
                                    val history = d.optJSONArray("history")?.entries().orEmpty()
                                    val feedbacks = d.optJSONArray("feedback")?.entries().orEmpty()
                                    val booking = d.optJSONObject("booking")

                                    if (archived) {
                                        PortalBanner("此工单已合并至主工单 #$primaryId，请从主工单查看并办理后续流程。", isError = false)
                                    }

                                    PortalCard {
                                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                            Text(
                                                "工单 #${d.optLong("id")} · ${d.field("category")}",
                                                style = MaterialTheme.typography.titleLarge,
                                                modifier = Modifier.weight(1f),
                                            )
                                            StatusPill(d.field("statusLabel"), statusTone(d.field("statusLabel")))
                                        }
                                        Text(
                                            "第 ${d.optInt("roundNo", 1)} 轮" + if (d.optBoolean("privateService")) " · 便民服务" else " · 公共报修",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                        if (d.field("facilityCode").isNotBlank()) PortalInfoRow("设施编号", d.field("facilityCode"))
                                        if (d.field("facilityName").isNotBlank()) PortalInfoRow("设施名称", d.field("facilityName"))
                                        if (d.field("facilityLocation").isNotBlank()) PortalInfoRow("设施位置", d.field("facilityLocation"))
                                        if (d.field("location").isNotBlank()) PortalInfoRow("具体位置", d.field("location"))
                                        if (d.field("impactScope").isNotBlank()) PortalInfoRow("影响范围", d.field("impactScope"))
                                        if (!d.optBoolean("privateService")) {
                                            PortalInfoRow("社区受理人", d.field("coordinator").ifBlank { "待受理" })
                                        }
                                        if (booking != null) {
                                            if (booking.field("address").isNotBlank()) PortalInfoRow("服务地址", booking.field("address"))
                                            PortalInfoRow("预约时段", "${booking.field("startsAt")} – ${booking.field("endsAt")}")
                                            if (booking.field("waterSpec").isNotBlank()) {
                                                PortalInfoRow("品牌规格", booking.field("waterSpec"))
                                                PortalInfoRow("数量", "${booking.optInt("waterQuantity", 1)} 桶")
                                                PortalInfoRow("换空桶", if (booking.optBoolean("exchangeBucket")) "需要" else "不需要")
                                            }
                                        }
                                        if (d.field("description").isNotBlank()) {
                                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                            Text("问题描述", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                            Text(d.field("description"), style = MaterialTheme.typography.bodyMedium)
                                        }
                                    }

                                    PortalSegmentedTabs(
                                        options = listOf("WORK" to "工单与处置", "QUOTE" to "报价与费用", "RECORDS" to "照片与记录"),
                                        selected = repairDetailTab,
                                        onSelect = { repairDetailTab = it },
                                        enabled = !busy,
                                    )

                                    PortalTabContent(repairDetailTab) { tabKey ->
                                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                            when (tabKey) {
                                                "WORK" -> {
                                                    if (d.optBoolean("canInspect", false)) {
                                                        val latestResult = history.lastOrNull {
                                                            it.field("actionLabel").contains("验收") || it.field("actionLabel").contains("结果")
                                                        } ?: history.lastOrNull()
                                                        PortalCard {
                                                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                                                Text("社区验收", style = MaterialTheme.typography.titleMedium)
                                                                StatusPill("待验收", PortalTone.Warning)
                                                            }
                                                            if (latestResult != null && latestResult.field("note").isNotBlank()) {
                                                                Text(
                                                                    "维修提交结果：${latestResult.field("actorName")}（${latestResult.field("occurredAt")}）：${latestResult.field("note")}",
                                                                    style = MaterialTheme.typography.bodySmall,
                                                                    color = MaterialTheme.colorScheme.onSurface,
                                                                )
                                                            }
                                                            Text("请核对合作人员提交的维修结果与完工照片，确认无误后验收通过。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                                            OutlinedTextField(
                                                                value = inspectNote,
                                                                onValueChange = { inspectNote = it },
                                                                label = { Text("验收说明") },
                                                                placeholder = { Text("例如：现场已恢复照明，验收通过") },
                                                                minLines = 2,
                                                                modifier = Modifier.fillMaxWidth(),
                                                                enabled = !busy,
                                                            )
                                                            Button(
                                                                onClick = {
                                                                    val noteText = inspectNote.trim().ifBlank { "社区核查完工结果，验收通过" }
                                                                    postAction("/staff/repairs/$selectedId/inspect", JSONObject().put("note", noteText), "工单已完成社区验收。", updatesDetail = true)
                                                                    inspectNote = ""
                                                                },
                                                                enabled = !busy,
                                                                modifier = Modifier.fillMaxWidth(),
                                                            ) { Text("验收通过") }
                                                        }
                                                    } else if (module == StaffModule.AdminRepairs && d.field("status") == "AWAITING_INSPECTION" && d.optBoolean("privateService", false)) {
                                                        PortalBanner("便民预约工单待居民在居民端确认验收。", isError = false)
                                                    }

                                                    if (d.optBoolean("canStart", false)) {
                                                        PortalCard {
                                                            Text("上门履约", style = MaterialTheme.typography.titleMedium)
                                                            Button(
                                                                onClick = { postAction("/staff/repairs/$selectedId/begin", JSONObject(), "已登记开始处理。", updatesDetail = true) },
                                                                enabled = !busy,
                                                                modifier = Modifier.fillMaxWidth(),
                                                            ) { Text("开始处理") }
                                                        }
                                                    }

                                                    if (d.optBoolean("canSubmitResult", false) || d.optBoolean("canAccept", false)) {
                                                        PortalCard {
                                                            Text(if (d.optBoolean("canAccept", false)) "受理工单" else "提交维修结果", style = MaterialTheme.typography.titleMedium)
                                                            OutlinedTextField(
                                                                value = noteInput,
                                                                onValueChange = { noteInput = it },
                                                                label = { Text(if (d.optBoolean("canAccept", false)) "受理说明 / 备注" else "维修措施与处理结果") },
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
                                                                    enabled = !busy && noteInput.isNotBlank(),
                                                                    modifier = Modifier.fillMaxWidth(),
                                                                ) { Text("提交处理结果") }
                                                            }
                                                            if (d.optBoolean("canAccept", false)) {
                                                                Button(
                                                                    onClick = { postAction("/staff/repairs/$selectedId/accept", JSONObject().put("note", noteInput.trim().ifBlank { "已受理" }), "已受理工单。", updatesDetail = true) },
                                                                    enabled = !busy,
                                                                    modifier = Modifier.fillMaxWidth(),
                                                                ) { Text("确认受理工单") }
                                                            }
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

                                                "QUOTE" -> {
                                                    if (d.optBoolean("canQuote", false)) {
                                                        val nextKind = d.field("nextQuoteKind").ifBlank { "ONSITE" }
                                                        val nextLabel = d.field("nextQuoteLabel").ifBlank { "便民报价" }
                                                        var quoteKind by remember(selectedId, nextKind) { mutableStateOf(nextKind) }
                                                        var quoteAmount by remember { mutableStateOf("") }
                                                        var quoteNote by remember { mutableStateOf("") }
                                                        PortalCard {
                                                            Text("提交$nextLabel", style = MaterialTheme.typography.titleMedium)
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

                                                    if (quotes.isEmpty() && !d.optBoolean("canQuote", false)) {
                                                        PortalEmptyCard("该工单暂无报价与费用记录。")
                                                    } else if (quotes.isNotEmpty()) {
                                                        PortalCard {
                                                            Text("费用与报价（${quotes.size}）", style = MaterialTheme.typography.titleMedium)
                                                            quotes.forEachIndexed { idx, q ->
                                                                if (idx > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                                                val qId = q.optLong("id")
                                                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                                                    Text("#$qId · ${q.field("label")} · ¥${q.field("amount")}", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                                                                    StatusPill(q.field("status"), statusTone(q.field("status")))
                                                                }
                                                                if (q.field("note").isNotBlank()) Text(q.field("note"), style = MaterialTheme.typography.bodySmall)
                                                                PortalInfoRow("提交轮次", "${q.field("proposer")} · 第 ${q.optInt("roundNo", 1)} 轮 · ${q.field("proposedAt")}")
                                                                if (q.field("reviewer").isNotBlank()) {
                                                                    PortalInfoRow("审核记录", "${q.field("reviewer")} · ${q.field("decidedAt")}")
                                                                }
                                                                if (q.optBoolean("actionable", false)) {
                                                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                                        Button(
                                                                            onClick = {
                                                                                postAction(
                                                                                    "/staff/repairs/$selectedId/quotes/$qId/decide",
                                                                                    JSONObject().put("decision", "APPROVED"),
                                                                                    "已确认报价 #$qId。",
                                                                                    updatesDetail = true,
                                                                                )
                                                                            },
                                                                            enabled = !busy,
                                                                            modifier = Modifier.weight(1f),
                                                                        ) { Text("确认费用") }
                                                                        OutlinedButton(
                                                                            onClick = {
                                                                                postAction(
                                                                                    "/staff/repairs/$selectedId/quotes/$qId/decide",
                                                                                    JSONObject().put("decision", "REJECTED"),
                                                                                    "已拒绝报价 #$qId。",
                                                                                    updatesDetail = true,
                                                                                )
                                                                            },
                                                                            enabled = !busy,
                                                                            modifier = Modifier.weight(1f),
                                                                        ) { Text("拒绝报价") }
                                                                    }
                                                                }
                                                            }
                                                        }
                                                    }
                                                }

                                                "RECORDS" -> {
                                                    if (photos.isEmpty() && feedbacks.isEmpty() && history.isEmpty()) {
                                                        PortalEmptyCard("暂无照片或处理记录。")
                                                    }
                                                    if (photos.isNotEmpty()) {
                                                        PortalCard {
                                                            Text("现场与处理照片（${photos.size} 张 · 点击放大）", style = MaterialTheme.typography.titleMedium)
                                                            photos.forEach { photo ->
                                                                val photoId = photo.optLong("id")
                                                                val label = photo.field("label").ifBlank { "工单照片 #$photoId" }
                                                                StaffRepairPhotoItem(
                                                                    api = api,
                                                                    orderId = selectedId,
                                                                    photoId = photoId,
                                                                    label = label,
                                                                    refreshKey = reload,
                                                                    onExpired = onExpired,
                                                                    onClick = { bmp -> previewPhoto = label to bmp },
                                                                )
                                                            }
                                                        }
                                                    }
                                                    if (feedbacks.isNotEmpty()) {
                                                        PortalCard {
                                                            Text("居民评价与反馈（${feedbacks.size}）", style = MaterialTheme.typography.titleMedium)
                                                            feedbacks.forEachIndexed { idx, fb ->
                                                                if (idx > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                                                val ratingText = if (fb.isNull("rating")) "" else " · ${fb.optInt("rating")} 星"
                                                                Text("${fb.field("kindLabel")}$ratingText · ${fb.field("author")}", style = MaterialTheme.typography.titleSmall)
                                                                if (fb.field("note").isNotBlank()) Text(fb.field("note"), style = MaterialTheme.typography.bodySmall)
                                                                if (fb.field("responseNote").isNotBlank()) {
                                                                    Text(
                                                                        "社区答复：${fb.field("conclusionLabel")} ${fb.field("responseNote")}",
                                                                        style = MaterialTheme.typography.bodySmall,
                                                                        color = MaterialTheme.colorScheme.primary,
                                                                    )
                                                                }
                                                            }
                                                        }
                                                    }
                                                    if (history.isNotEmpty()) {
                                                        PortalCard {
                                                            Text("处理时间线", style = MaterialTheme.typography.titleMedium)
                                                            history.forEachIndexed { idx, ev ->
                                                                if (idx > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                                                Text(ev.field("actionLabel"), style = MaterialTheme.typography.titleSmall)
                                                                Text(
                                                                    "${ev.field("actorName")} · ${ev.field("occurredAt")}",
                                                                    style = MaterialTheme.typography.labelSmall,
                                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                                )
                                                                if (ev.field("note").isNotBlank()) Text(ev.field("note"), style = MaterialTheme.typography.bodySmall)
                                                            }
                                                        }
                                                    }
                                                }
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
    }
    previewPhoto?.let { (label, bmp) ->
        AlertDialog(
            onDismissRequest = { previewPhoto = null },
            title = { Text(label) },
            text = {
                Image(
                    bmp.asImageBitmap(),
                    contentDescription = label,
                    modifier = Modifier.fillMaxWidth().heightIn(max = 420.dp),
                    contentScale = ContentScale.Fit,
                )
            },
            confirmButton = { TextButton(onClick = { previewPhoto = null }) { Text("关闭") } },
        )
    }
}

@Composable
private fun StaffRepairPhotoItem(
    api: AccountApi,
    orderId: Long,
    photoId: Long,
    label: String,
    refreshKey: Int,
    onExpired: () -> Unit,
    onClick: (Bitmap) -> Unit,
) {
    var bitmap by remember(orderId, photoId) { mutableStateOf<Bitmap?>(null) }
    var loading by remember(orderId, photoId) { mutableStateOf(true) }
    var failed by remember(orderId, photoId) { mutableStateOf(false) }
    var attempt by remember(orderId, photoId) { mutableIntStateOf(0) }
    LaunchedEffect(api, orderId, photoId, refreshKey, attempt) {
        bitmap = null
        loading = true
        failed = false
        try {
            bitmap = api.staffRepairPhoto(orderId, photoId)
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
        Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (loading) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
        }
        bitmap?.let { bmp ->
            Image(
                bmp.asImageBitmap(),
                contentDescription = label,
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
