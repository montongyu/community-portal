package com.community.portal.android

import android.Manifest
import android.os.Build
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.json.JSONObject

private enum class InboxPage { List, Detail }

private fun staffDestination(kind: String): StaffModule? =
    if (kind.startsWith("STAFF_")) StaffModule.entries.firstOrNull { it.name == kind.removePrefix("STAFF_") } else null

private data class InboxDestination(
    val kind: String,
    val id: Long,
    val publicView: Boolean = false,
    val quoteId: Long? = null,
)

@Composable
internal fun InboxScreen(api: AccountApi, onBack: () -> Unit, onExpired: () -> Unit,
    onUnreadCount: (Long) -> Unit, onMessageRead: () -> Unit, rootBackLabel: String,
    onOpenSquare: () -> Unit = {}, initialMessageId: Long = 0L) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val scroll = rememberScrollState()
    var notificationGranted by remember { mutableStateOf(hasNotificationPermission(context)) }
    val notifPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        notificationGranted = granted || hasNotificationPermission(context)
    }
    var page by remember { mutableStateOf(if (initialMessageId > 0L) InboxPage.Detail else InboxPage.List) }
    var filter by remember { mutableStateOf("ALL") }
    var listPage by remember { mutableIntStateOf(1) }
    var listData by remember { mutableStateOf<JSONObject?>(null) }
    var selectedId by remember { mutableLongStateOf(initialMessageId) }
    var detail by remember { mutableStateOf<JSONObject?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var notice by remember { mutableStateOf("") }
    var outcome by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    var target by remember { mutableStateOf<InboxDestination?>(null) }

    LaunchedEffect(initialMessageId) {
        if (initialMessageId > 0L) {
            target = null
            selectedId = initialMessageId
            detail = null
            outcome = ""
            note = ""
            page = InboxPage.Detail
            reload++
        }
    }

    fun problem(failure: Exception, fallback: String = "暂时无法连接服务器，请重试。"): String {
        if (failure is CancellationException) throw failure
        if (failure is ApiError && failure.code == "SESSION_EXPIRED") onExpired()
        return if (failure is ApiError) failure.message.orEmpty() else fallback
    }

    val activeTarget = target
    if (activeTarget != null) {
        val returnToInbox: () -> Unit = { target = null; reload++ }
        key(activeTarget) {
            val module = staffDestination(activeTarget.kind)
            if (module != null) {
                val isReviewModule = module in setOf(
                    StaffModule.AdminPostReviews,
                    StaffModule.AdminUtilityLinks,
                    StaffModule.AdminPetRefusals,
                )
                StaffWorkScreen(
                    api,
                    module,
                    returnToInbox,
                    onExpired,
                    initialId = if (!isReviewModule) activeTarget.id.takeIf { it > 0 } else null,
                    reviewId = if (isReviewModule) activeTarget.id.takeIf { it > 0 } else null,
                )
            } else when (activeTarget.kind) {
                "REPAIR" -> RepairScreen(
                    api,
                    false,
                    returnToInbox,
                    onExpired,
                    initialOrderId = activeTarget.id,
                    initialPublicView = activeTarget.publicView,
                    initialQuoteId = activeTarget.quoteId,
                )
                "MEAL" -> MealScreen(api, returnToInbox, onExpired, initialOrderId = activeTarget.id)
                "PET" -> PetScreen(api, returnToInbox, onExpired, initialTaskId = activeTarget.id)
                "PET_PUBLISH" -> PetScreen(api, returnToInbox, onExpired, initialPublish = true)
                "BILLS" -> BillScreen(api, returnToInbox, onExpired)
                "BILL" -> BillScreen(api, returnToInbox, onExpired, initialBillId = activeTarget.id)
                "BILL_LINK" -> BillScreen(api, returnToInbox, onExpired, initialLinkId = activeTarget.id)
                "PLAN" -> RecurringPlanScreen(api, returnToInbox, onExpired, initialPlanId = activeTarget.id)
                "INCIDENT" -> IncidentScreen(api, returnToInbox, onExpired, initialIncidentId = activeTarget.id)
                "SQUARE_MINE" -> LaunchedEffect(activeTarget) {
                    target = null
                    onOpenSquare()
                }
                else -> returnToInbox()
            }
        }
        return
    }

    fun back() {
        if (saving) return
        if (page == InboxPage.Detail) {
            page = InboxPage.List
            error = ""
            notice = ""
            reload++
        } else {
            onBack()
        }
    }

    BackHandler { back() }

    LaunchedEffect(page, filter, listPage, selectedId, reload) {
        loading = true
        error = ""
        try {
            when (page) {
                InboxPage.List -> {
                    val data = api.get("/messages?filter=$filter&page=$listPage")
                    listData = data
                    onUnreadCount(data.optLong("unreadCount"))
                }
                InboxPage.Detail -> if (selectedId > 0) {
                    val data = api.get("/messages/$selectedId")
                    detail = data
                    if (data.optBoolean("unread") && !data.optBoolean("expired")) {
                        detail = api.send("/messages/$selectedId/read", "POST")
                        onMessageRead()
                    }
                    val outcomes = data.optJSONArray("outcomes")?.entries().orEmpty()
                    if (outcome.isBlank() && outcomes.isNotEmpty()) {
                        outcome = outcomes.first().field("id")
                    }
                }
            }
        } catch (failure: Exception) {
            error = problem(failure, "暂时无法加载站内消息，请刷新重试。")
        } finally {
            loading = false
        }
    }

    fun markAllRead() {
        if (saving) return
        saving = true
        error = ""
        notice = ""
        scope.launch {
            try {
                val updated = api.send("/messages/read-all", "POST")
                onUnreadCount(updated.optLong("unreadCount"))
                notice = "已将全部未读消息标为已读。"
                reload++
            } catch (failure: Exception) {
                error = problem(failure)
            } finally {
                saving = false
            }
        }
    }

    fun markRead(id: Long) {
        if (saving) return
        saving = true
        error = ""
        notice = ""
        scope.launch {
            try {
                detail = api.send("/messages/$id/read", "POST")
                onMessageRead()
                notice = "已标为已读。"
            } catch (failure: Exception) {
                error = problem(failure)
            } finally {
                saving = false
            }
        }
    }

    fun submitFeedback(id: Long) {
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
                    "/messages/$id/feedback",
                    "POST",
                    JSONObject().put("outcome", outcome).put("note", note.trim()),
                )
                note = ""
                notice = "提醒反馈已提交。"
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
                title = if (page == InboxPage.List) "站内消息" else "消息详情",
                backLabel = if (page == InboxPage.List) rootBackLabel else "消息列表",
                onBack = ::back,
                busy = busy,
                actionLabel = "刷新",
                onAction = { error = ""; notice = ""; reload++ },
            )
            PortalPageTransition(page, modifier = Modifier.weight(1f), forward = page == InboxPage.Detail) { activePage ->
                val pageScroll = if (activePage == InboxPage.List) scroll else rememberScrollState()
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
                        InboxPage.List -> {
                            val unreadCount = listData?.optLong("unreadCount", 0L) ?: 0L
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !notificationGranted) {
                                PortalCard {
                                    Text("开启手机系统消息通知", style = MaterialTheme.typography.titleSmall)
                                    Text(
                                        "授权通知权限后，收到新站内消息、报修进度或互助提醒时将在手机通知栏实时弹窗提醒。",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    OutlinedButton(
                                        onClick = { notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) },
                                        enabled = !saving,
                                    ) { Text("允许发送系统通知") }
                                }
                            }
                            PortalCard {
                                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                                    val filters = listOf("ALL" to "全部", "UNREAD" to "未读", "READ" to "已读")
                                    filters.forEachIndexed { index, (key, label) ->
                                        SegmentedButton(
                                            selected = filter == key,
                                            enabled = !saving,
                                            onClick = {
                                                if (filter != key) {
                                                    filter = key
                                                    listPage = 1
                                                }
                                            },
                                            shape = SegmentedButtonDefaults.itemShape(index, filters.size),
                                            icon = {},
                                        ) { Text(label, maxLines = 1) }
                                    }
                                }
                                if (unreadCount > 0) {
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                        TextButton(onClick = ::markAllRead, enabled = !saving) {
                                            Text("全部标记已读")
                                        }
                                    }
                                }
                            }
                            val entries = listData?.optJSONArray("entries")?.entries().orEmpty()
                            PortalFadeContent(filter to listPage) { _ ->
                                if (listData != null && entries.isEmpty()) {
                                    PortalEmptyCard("暂无符合条件的站内消息。")
                                } else if (entries.isNotEmpty()) {
                                    Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surface,
                                        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
                                        Column(Modifier.fillMaxWidth()) {
                                            entries.forEachIndexed { index, row ->
                                                if (index > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant,
                                                    modifier = Modifier.padding(horizontal = 14.dp))
                                                val unread = row.optBoolean("unread") && !row.optBoolean("expired")
                                                Surface(
                                                    onClick = {
                                                        selectedId = row.optLong("id")
                                                        detail = null
                                                        outcome = ""
                                                        note = ""
                                                        page = InboxPage.Detail
                                                    },
                                                    enabled = !saving,
                                                    color = if (unread) MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
                                                        else MaterialTheme.colorScheme.surface,
                                                ) {
                                                    Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
                                                        verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                                        Row(verticalAlignment = Alignment.CenterVertically,
                                                            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                            if (unread) UnreadDot()
                                                            Text(row.field("title"),
                                                                color = if (unread) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                                                fontWeight = if (unread) FontWeight.SemiBold else FontWeight.Normal,
                                                                style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                                                            val status = if (row.optBoolean("expired")) "已失效" else if (unread) "未读" else "已读"
                                                            Text(status, style = MaterialTheme.typography.labelSmall,
                                                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                                                        }
                                                        if (row.field("summary").isNotBlank()) {
                                                            Text(row.field("summary"), style = MaterialTheme.typography.bodySmall)
                                                        }
                                                        val rowDest = row.optJSONObject("target")
                                                        val rowKind = rowDest?.field("kind").orEmpty()
                                                        val rowDestId = rowDest?.optLong("id", 0L) ?: 0L
                                                        val canJumpRow = rowKind.isNotBlank() && (
                                                            rowDestId > 0 ||
                                                                rowKind in setOf("BILLS", "SQUARE_MINE", "PET_PUBLISH") ||
                                                                staffDestination(rowKind) != null
                                                            )
                                                        Row(
                                                            Modifier.fillMaxWidth(),
                                                            horizontalArrangement = Arrangement.SpaceBetween,
                                                            verticalAlignment = Alignment.CenterVertically,
                                                        ) {
                                                            Text(
                                                                "收到 " + row.field("deliveredAt"),
                                                                style = MaterialTheme.typography.labelSmall,
                                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                            )
                                                            if (canJumpRow && rowDest != null) {
                                                                TextButton(
                                                                    enabled = !saving,
                                                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                                                    onClick = {
                                                                        val msgId = row.optLong("id")
                                                                        if (unread && msgId > 0L) {
                                                                            scope.launch {
                                                                                runCatching {
                                                                                    api.send("/messages/$msgId/read", "POST")
                                                                                    onMessageRead()
                                                                                }
                                                                            }
                                                                        }
                                                                        target = InboxDestination(
                                                                            kind = rowKind,
                                                                            id = rowDestId,
                                                                            publicView = rowDest.optBoolean("publicView", false),
                                                                            quoteId = if (rowDest.isNull("quoteId")) null else rowDest.optLong("quoteId"),
                                                                        )
                                                                    },
                                                                ) {
                                                                    Text(
                                                                        rowDest.field("label").ifBlank { "前往查看" },
                                                                        style = MaterialTheme.typography.labelMedium,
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
                            val last = listData?.optInt("lastPage", 1) ?: 1
                            if (last > 1) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    TextButton(enabled = !busy && listPage > 1, onClick = { listPage-- }) { Text("上一页") }
                                    Text("$listPage / $last", Modifier.padding(top = 12.dp))
                                    TextButton(enabled = !busy && listPage < last, onClick = { listPage++ }) { Text("下一页") }
                                }
                            }
                        }

                        InboxPage.Detail -> {
                            val current = detail
                            if (current != null) {
                                val id = current.optLong("id")
                                val unread = current.optBoolean("unread", false)
                                val expired = current.optBoolean("expired", false)
                                val statusText = when {
                                    expired -> "已失效"
                                    unread -> "未读"
                                    else -> "已读"
                                }
                                PortalCard {
                                    Row(
                                        Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(current.field("title"), style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                                        if (unread && !expired) UnreadDot(Modifier.padding(end = 6.dp))
                                        StatusPill(statusText, statusTone(statusText))
                                    }
                                    Text(current.field("summary"), style = MaterialTheme.typography.bodyMedium)
                                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                    PortalInfoRow("送达时间", current.field("deliveredAt"))
                                    PortalInfoRow("已读时间", current.field("readAt"))
                                    if (unread) {
                                        OutlinedButton(
                                            onClick = { markRead(id) },
                                            enabled = !busy,
                                            modifier = Modifier.fillMaxWidth(),
                                        ) { Text("标为已读") }
                                    }
                                }

                                current.optJSONObject("bill")?.let { bill ->
                                    PortalCard {
                                        Text("关联水电账单", style = MaterialTheme.typography.titleMedium)
                                        PortalInfoRow("类型", bill.field("kindLabel"))
                                        PortalInfoRow("户号", bill.field("accountNumber"))
                                        PortalInfoRow("账期", bill.field("periodStart") + " 至 " + bill.field("periodEnd"))
                                        PortalInfoRow("截止日期", bill.field("dueDate").ifBlank { "未提供" })
                                        PortalInfoRow("应缴金额", "¥" + bill.field("amountDue"))
                                        if (bill.optBoolean("overdue", false)) {
                                            StatusPill("已过截止日期", PortalTone.Danger)
                                        }
                                    }
                                }

                                current.optJSONObject("manual")?.let { manual ->
                                    PortalCard {
                                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                            Text("社区人工提醒", style = MaterialTheme.typography.titleMedium)
                                            StatusPill(manual.field("statusLabel"), statusTone(manual.field("statusLabel")))
                                        }
                                        PortalInfoRow("类别", manual.field("categoryLabel"))
                                        PortalInfoRow("户号", manual.field("accountNumber"))
                                        PortalInfoRow("负责人", manual.field("handler"))
                                        PortalInfoRow("提醒事由", manual.field("reason"))
                                        PortalInfoRow("补充说明", manual.field("note"))
                                        if (!manual.isNull("balance")) {
                                            PortalInfoRow("参考余额", "¥" + manual.field("balance"))
                                        }
                                        val incId = current.optLong("incidentId", 0L)
                                        if (incId > 0) {
                                            OutlinedButton(
                                                onClick = { target = InboxDestination("INCIDENT", incId) },
                                                enabled = !busy,
                                                modifier = Modifier.fillMaxWidth(),
                                            ) { Text("查看关联异常 #$incId") }
                                        }
                                    }
                                }

                                current.optJSONObject("target")?.let { dest ->
                                    val kind = dest.field("kind")
                                    val destId = dest.optLong("id", 0L)
                                    val canJump = kind.isNotBlank() && (
                                        destId > 0 ||
                                            kind in setOf("BILLS", "SQUARE_MINE", "PET_PUBLISH") ||
                                            staffDestination(kind) != null
                                        )
                                    if (canJump) {
                                        Button(
                                            onClick = {
                                                target = InboxDestination(
                                                    kind = kind,
                                                    id = destId,
                                                    publicView = dest.optBoolean("publicView", false),
                                                    quoteId = if (dest.isNull("quoteId")) null else dest.optLong("quoteId"),
                                                )
                                            },
                                            enabled = !busy,
                                            modifier = Modifier.fillMaxWidth(),
                                        ) { Text(dest.field("label").ifBlank { "查看关联业务" }) }
                                    }
                                }

                                val feedbacks = current.optJSONArray("feedback")?.entries().orEmpty()
                                if (feedbacks.isNotEmpty()) {
                                    Text("我的反馈记录", style = MaterialTheme.typography.titleMedium)
                                    feedbacks.forEach { fb ->
                                        PortalCard {
                                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                                Text(fb.field("outcomeLabel"), style = MaterialTheme.typography.titleSmall)
                                                Text(fb.field("submittedAt"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                            }
                                            if (fb.field("note").isNotBlank()) Text(fb.field("note"))
                                        }
                                    }
                                }

                                if (current.optBoolean("canFeedback", false)) {
                                    val outcomes = current.optJSONArray("outcomes")?.entries().orEmpty()
                                        .map { it.field("id") to it.field("label") }
                                    PortalCard {
                                        Text("提交提醒反馈", style = MaterialTheme.typography.titleMedium)
                                        ChoiceMenu("处理情况", outcome, outcomes, !busy) { outcome = it }
                                        OutlinedTextField(
                                            value = note,
                                            onValueChange = { if (it.length <= 500) note = it },
                                            label = { Text("反馈说明") },
                                            minLines = 2,
                                            modifier = Modifier.fillMaxWidth(),
                                            enabled = !busy,
                                        )
                                        Button(
                                            onClick = { submitFeedback(id) },
                                            enabled = !busy,
                                            modifier = Modifier.fillMaxWidth(),
                                        ) { Text("提交反馈") }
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
