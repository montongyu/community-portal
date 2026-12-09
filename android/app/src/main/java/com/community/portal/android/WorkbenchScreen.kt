package com.community.portal.android

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import kotlinx.coroutines.CancellationException
import org.json.JSONObject
import java.net.URI
import java.net.URLEncoder
import java.time.LocalDate
import java.util.Locale

internal data class WorkbenchLink(val title: String, val href: String, val queue: Boolean = false)

internal enum class WorkbenchSection { Tasks, Upcoming, UpcomingCompact, Operations, RecentIncidents, RecentHistory }

private const val recentIncidentsPath = "/app/workbench/recent-incidents"
private const val recentHistoryPath = "/app/workbench/recent-history"

internal data class WorkbenchFeed(val data: JSONObject?, val error: String, val retry: () -> Unit)

@Composable
internal fun rememberWorkbenchFeed(api: AccountApi, resume: Int, onExpired: () -> Unit): WorkbenchFeed {
    var board by remember(api) { mutableStateOf<JSONObject?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    var error by remember { mutableStateOf("") }
    LaunchedEffect(api, resume, reload) {
        error = ""
        try {
            board = api.get("/workbench")
        } catch (failure: Exception) {
            error = workbenchError(failure, onExpired)
        }
    }
    return WorkbenchFeed(board, error) { reload++ }
}

@Composable
internal fun WorkbenchContent(
    feed: WorkbenchFeed,
    section: WorkbenchSection,
    openLink: (WorkbenchLink) -> Unit,
    showLoading: Boolean = false,
    onOpenAllUpcoming: (() -> Unit)? = null,
) {
    val data = feed.data
    if (data == null) {
        if (feed.error.isNotBlank()) {
            PortalBanner(feed.error, isError = true)
            TextButton(onClick = feed.retry) { Text("重试") }
        } else if (showLoading) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
        }
        return
    }
    when (section) {
        WorkbenchSection.Tasks -> data.optJSONArray("groups")?.entries().orEmpty().forEach { group ->
            PortalCard {
                PortalSectionAccentHeader(group.field("label"))
                val items = group.optJSONArray("items")?.entries().orEmpty()
                if (items.isEmpty()) Text("暂无待办。", style = MaterialTheme.typography.bodySmall)
                items.forEachIndexed { index, task ->
                    if (index > 0) HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant)
                    val href = task.field("href")
                    val target = task.field("target")
                    val title = task.field("label")
                    val opensQueue = href == target && href.substringBefore('?') in filteredQueues
                    WorkbenchRow(
                        title, task.field("context"), task.optLong("count"),
                        task.optBoolean("risk"),
                    ) { openLink(WorkbenchLink(title, target, opensQueue)) }
                }
            }
        }
        WorkbenchSection.Upcoming -> WorkbenchRows(
            "近期预约与账单提醒", "未来两周暂无预约或到期账单。", data, "upcoming", maxCollapsed = 3, openLink = openLink,
        )
        WorkbenchSection.UpcomingCompact -> WorkbenchCompactUpcoming(
            data = data,
            openLink = openLink,
            onOpenAll = onOpenAllUpcoming,
        )
        WorkbenchSection.Operations -> {
            PortalCard {
                PortalSectionAccentHeader("日常运营摘要")
                WorkbenchRow("近期异常", count = data.optJSONArray("incidents")?.length()?.toLong()) {
                    openLink(WorkbenchLink("近期异常", recentIncidentsPath))
                }
                HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant)
                WorkbenchRow("最近办理记录", count = data.optJSONArray("history")?.length()?.toLong()) {
                    openLink(WorkbenchLink("最近办理记录", recentHistoryPath))
                }
            }
        }
        WorkbenchSection.RecentIncidents ->
            WorkbenchRows("近期异常", "暂无需要跟进的异常。", data, "incidents", openLink = openLink)
        WorkbenchSection.RecentHistory ->
            WorkbenchRows("最近办理记录", "暂无办理记录。", data, "history", openLink = openLink)
    }
}

@Composable
private fun WorkbenchCompactUpcoming(
    data: JSONObject,
    openLink: (WorkbenchLink) -> Unit,
    onOpenAll: (() -> Unit)?,
) {
    val items = data.optJSONArray("upcoming")?.entries().orEmpty()
    val visible = items.take(2)
    val colors = MaterialTheme.colorScheme
    PortalCard {
        PortalSectionAccentHeader(
            title = "近期预约与账单提醒",
            accentColor = Color(0xFF1677FF),
            trailing = if (items.isNotEmpty() && onOpenAll != null) {
                {
                    Text(
                        text = "全部 ${items.size} 条 ›",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.primary,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable(onClick = onOpenAll)
                            .padding(horizontal = 4.dp, vertical = 2.dp),
                    )
                }
            } else null,
        )
        if (visible.isEmpty()) {
            Text(
                text = "未来两周暂无待办预约或到期账单",
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
            )
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                visible.forEach { row ->
                    val title = row.field("title")
                    val context = row.field("context")
                    val href = row.field("href")
                    val isBill = title.contains("账单") || title.contains("电费") || title.contains("水费") ||
                        context.contains("¥") || context.contains("待缴")
                    val barColor = if (isBill) Color(0xFFF59E0B) else Color(0xFF10B981)
                    Surface(
                        onClick = { openLink(WorkbenchLink(title, href)) },
                        shape = RoundedCornerShape(14.dp),
                        color = colors.surfaceVariant.copy(alpha = 0.55f),
                        border = BorderStroke(0.5.dp, colors.outlineVariant),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(IntrinsicSize.Min)
                                .padding(horizontal = 10.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(3.5.dp)
                                    .fillMaxHeight()
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(barColor),
                            )
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Text(
                                    text = title,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = colors.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (context.isNotBlank()) {
                                    Text(
                                        text = context,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                            PortalVectorIcon(PortalIconKind.ChevronRight, colors.onSurfaceVariant, size = 15.dp)
                        }
                    }
                }
            }
        }
    }
}

private val filteredQueues = setOf(
    "/resident/repairs", "/admin/repairs", "/partner/repairs",
    "/resident/pets", "/staff/carer/pets",
    "/resident/meals/orders", "/staff/courier/meals/orders", "/staff/restaurant/meals/orders",
    "/resident/bills", "/admin/bills",
)

@Composable
private fun WorkbenchRows(
    title: String,
    empty: String,
    data: JSONObject,
    key: String,
    maxCollapsed: Int = 0,
    openLink: (WorkbenchLink) -> Unit,
) {
    val items = data.optJSONArray(key)?.entries().orEmpty()
    var expanded by remember(key, items.size) { mutableStateOf(false) }
    val visible = if (maxCollapsed > 0 && !expanded) items.take(maxCollapsed) else items
    PortalCard {
        PortalSectionAccentHeader(
            title = title,
            trailing = if (items.isNotEmpty()) {
                {
                    Text(
                        text = "共 ${items.size} 条",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else null,
        )
        if (items.isEmpty()) Text(empty, style = MaterialTheme.typography.bodySmall)
        visible.forEachIndexed { index, row ->
            if (index > 0) HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant)
            WorkbenchRow(row.field("title"), row.field("context")) {
                openLink(WorkbenchLink(row.field("title"), row.field("href")))
            }
        }
        if (maxCollapsed > 0 && items.size > maxCollapsed) {
            HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant)
            TextButton(
                onClick = { expanded = !expanded },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(if (expanded) "收起" else "展开其余 ${items.size - maxCollapsed} 条")
            }
        }
    }
}

@Composable
private fun WorkbenchRow(title: String, context: String = "", count: Long? = null, risk: Boolean = false,
    open: () -> Unit) {
    Surface(
        onClick = open,
        color = Color.Transparent,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    title,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                if (context.isNotBlank()) {
                    Text(
                        context,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (risk) StatusPill("已逾期", PortalTone.Danger)
            if (count != null) CountBadge(count)
            PortalVectorIcon(
                PortalIconKind.ChevronRight,
                MaterialTheme.colorScheme.onSurfaceVariant,
                size = 16.dp,
            )
        }
    }
}

@Composable
internal fun WorkbenchLinkScreen(api: AccountApi, link: WorkbenchLink, onBack: () -> Unit, onExpired: () -> Unit) {
    if (!link.queue) {
        WorkbenchDestination(api, link.href, onBack, onExpired)
        return
    }
    var detail by remember(link) { mutableStateOf<String?>(null) }
    var page by remember(link) { mutableIntStateOf(1) }
    val target = detail
    if (target != null) {
        WorkbenchDestination(api, target, { detail = null }, onExpired)
        return
    }
    var pageData by remember { mutableStateOf<JSONObject?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf("") }
    LaunchedEffect(link, page, reload) {
        loading = true
        error = ""
        try {
            pageData = api.get("/workbench/queue?href=" + URLEncoder.encode(link.href, "UTF-8") + "&page=$page")
        } catch (failure: Exception) {
            pageData = null
            error = workbenchError(failure, onExpired)
        } finally {
            loading = false
        }
    }
    BackHandler(onBack = onBack)
    Column(Modifier.fillMaxSize()) {
        PortalTopBar(link.title, "工作台", onBack, loading, actionLabel = "刷新", onAction = { reload++ })
        Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState())
            .padding(14.dp).navigationBarsPadding(), verticalArrangement = Arrangement.spacedBy(9.dp)) {
            if (error.isNotBlank()) PortalBanner(error, isError = true)
            pageData?.let { data ->
                val entries = data.optJSONArray("entries")?.entries().orEmpty()
                if (entries.isEmpty()) PortalEmptyCard("该队列暂无待办。")
                else WorkbenchRows("办理队列", "", data, "entries") { detail = it.href }
                val last = data.optInt("lastPage")
                if (last > 1) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = { page-- }, enabled = !loading && page > 1) { Text("上一页") }
                    Text("$page / $last")
                    TextButton(onClick = { page++ }, enabled = !loading && page < last) { Text("下一页") }
                }
            }
        }
    }
}

@Composable
private fun WorkbenchDestination(api: AccountApi, href: String, onBack: () -> Unit, onExpired: () -> Unit) {
    val uri = runCatching { URI(href) }.getOrNull()?.takeIf { !it.isAbsolute && it.rawAuthority == null }
    val path = uri?.path.orEmpty()
    val leaf = path.substringAfterLast('/').toLongOrNull()
    when {
        path == recentIncidentsPath ->
            WorkbenchRecords(api, "近期异常", WorkbenchSection.RecentIncidents, onBack, onExpired)
        path == recentHistoryPath ->
            WorkbenchRecords(api, "最近办理记录", WorkbenchSection.RecentHistory, onBack, onExpired)
        path.startsWith("/resident/repairs/") && leaf != null ->
            RepairScreen(api, false, onBack, onExpired, initialOrderId = leaf)
        path.startsWith("/resident/meals/orders/") -> {
            val id = path.substringAfter("/resident/meals/orders/").substringBefore('/').toLongOrNull()
            MealScreen(api, onBack, onExpired, initialOrderId = id)
        }
        path.startsWith("/resident/pets/") -> {
            val id = path.substringAfter("/resident/pets/").substringBefore('/').toLongOrNull()
            PetScreen(api, onBack, onExpired, initialTaskId = id)
        }
        path.startsWith("/resident/bills/") && leaf != null ->
            BillScreen(api, onBack, onExpired, initialBillId = leaf)
        path == "/resident/households" || path.startsWith("/resident/households/") ->
            HouseholdScreen(api, onBack, onExpired)
        path.startsWith("/resident/calendar") -> FamilyCalendarScreen(api, onBack, onExpired)
        path.startsWith("/resident/mutual") -> MutualScreen(api, onBack, onExpired)
        path.startsWith("/resident/health") -> {
            val tab = if (path.contains("tab=plan")) "plan" else if (path.contains("tab=vitals")) "vitals" else if (path.contains("tab=history")) "history" else "today"
            HealthScreen(api, onBack, onExpired, initialTab = tab)
        }
        path.startsWith("/resident/care-visits/") && leaf != null ->
            CareVisitTrailScreen(api, leaf, carer = false, onBack, onExpired)
        path.startsWith("/staff/carer/care-visits/") && leaf != null ->
            CareVisitTrailScreen(api, leaf, carer = true, onBack, onExpired)
        path == "/admin/community-map" -> AdminCommunityMapScreen(api, onBack, onExpired)
        path.startsWith("/admin/mutual") -> AdminMutualGiftsScreen(api, onBack, onExpired)
        path == "/admin/operations" -> WorkbenchOperations(api, onBack, onExpired)
        else -> {
            val module = when {
                path.startsWith("/admin/repairs/") -> StaffModule.AdminRepairs
                path.startsWith("/partner/repairs/") -> StaffModule.RepairDispatches
                path.startsWith("/admin/bills/") -> StaffModule.AdminBills
                path.startsWith("/admin/incidents/") -> StaffModule.AdminIncidents
                path.startsWith("/staff/restaurant/meals/orders/") -> StaffModule.MealOrders
                path.startsWith("/staff/courier/meals/orders/") -> StaffModule.CourierDeliveries
                path.startsWith("/staff/carer/pets/") -> StaffModule.CarerTasks
                path.endsWith("/plan-changes") -> StaffModule.PlanChanges
                path.startsWith("/admin/registrations") -> StaffModule.AdminRegistrations
                path.startsWith("/admin/square/reviews") -> StaffModule.AdminPostReviews
                path.startsWith("/admin/pet-qualifications") -> StaffModule.AdminPetQualifications
                path.startsWith("/admin/pet-refusals") -> StaffModule.AdminPetRefusals
                path.startsWith("/admin/utility-links") -> StaffModule.AdminUtilityLinks
                else -> null
            }
            if (module == null) {
                BackHandler(onBack = onBack)
                Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
                    Column(Modifier.fillMaxSize().navigationBarsPadding()) {
                        PortalTopBar("办理入口", "工作台", onBack, false)
                        Box(Modifier.padding(16.dp)) { PortalEmptyCard("当前 App 暂未提供此记录的办理页。") }
                    }
                }
            } else {
                val initialId = if (module in setOf(
                        StaffModule.AdminRepairs, StaffModule.RepairDispatches, StaffModule.AdminBills,
                        StaffModule.AdminIncidents, StaffModule.MealOrders, StaffModule.CourierDeliveries,
                        StaffModule.CarerTasks,
                    )) leaf else null
                val state = uri?.rawQuery.orEmpty().split('&').firstOrNull { it.startsWith("state=") }
                    ?.substringAfter('=')?.takeIf { it in setOf("PENDING", "ENABLED", "REJECTED", "APPROVED") }
                    ?: if (uri?.rawQuery in setOf("pending=true", "status=PENDING")) "PENDING" else null
                StaffWorkScreen(api, module, onBack, onExpired, initialId,
                    queueState = state, reviewId = if (initialId == null) leaf else null)
            }
        }
    }
}

@Composable
private fun WorkbenchRecords(api: AccountApi, title: String, section: WorkbenchSection,
    onBack: () -> Unit, onExpired: () -> Unit) {
    var detail by remember(section) { mutableStateOf<WorkbenchLink?>(null) }
    var reload by remember(section) { mutableIntStateOf(0) }
    val scroll = rememberScrollState()
    val target = detail
    if (target != null) {
        WorkbenchLinkScreen(api, target, { detail = null }, onExpired)
        return
    }
    BackHandler(onBack = onBack)
    Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            PortalTopBar(title, "运营", onBack, false, actionLabel = "刷新", onAction = { reload++ })
            Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(scroll).padding(16.dp)
                .navigationBarsPadding(), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                val feed = rememberWorkbenchFeed(api, reload, onExpired)
                WorkbenchContent(feed, section, { detail = it }, showLoading = true)
            }
        }
    }
}

@Composable
private fun WorkbenchOperations(api: AccountApi, onBack: () -> Unit, onExpired: () -> Unit) {
    var from by remember { mutableStateOf("") }
    var to by remember { mutableStateOf("") }
    var query by remember { mutableStateOf("") }
    var attempt by remember { mutableIntStateOf(0) }
    var data by remember { mutableStateOf<JSONObject?>(null) }
    var validation by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(true) }
    var showDateFilter by remember { mutableStateOf(false) }
    LaunchedEffect(query, attempt) {
        loading = true
        error = ""
        try {
            val updated = api.get("/workbench/operations$query")
            data = updated
            from = updated.field("from")
            to = updated.field("to")
        } catch (failure: Exception) {
            error = workbenchError(failure, onExpired)
        } finally {
            loading = false
        }
    }
    BackHandler(onBack = onBack)
    Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().imePadding()) {
            PortalTopBar("运营概览", "返回", onBack, loading)
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)
                .navigationBarsPadding(), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                if (error.isNotBlank()) PortalBanner(error, isError = true)
                if (validation.isNotBlank()) PortalBanner(validation, isError = true)
                PortalCard {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .clickable(enabled = !loading) { showDateFilter = !showDateFilter }
                            .padding(vertical = 2.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            if (from.isNotBlank() && to.isNotBlank()) "统计区间：$from 至 $to" else "统计区间",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f).padding(end = 8.dp),
                        )
                        Text(
                            if (showDateFilter) "收起" else "调整时间",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    PortalExpandable(showDateFilter) {
                        Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            PortalDateChoice("开始日期", from, !loading) { from = it; validation = "" }
                            PortalDateChoice("结束日期", to, !loading) { to = it; validation = "" }
                            Button(
                                enabled = !loading,
                                modifier = Modifier.fillMaxWidth(),
                                onClick = {
                                    val start = runCatching { LocalDate.parse(from.trim()) }.getOrNull()
                                    val end = runCatching { LocalDate.parse(to.trim()) }.getOrNull()
                                    if (start == null || end == null || end < start) validation = "请输入有效的开始日期和结束日期。"
                                    else {
                                        query = "?from=$start&to=$end"
                                        showDateFilter = false
                                        attempt++
                                    }
                                },
                            ) { Text("更新统计") }
                        }
                    }
                }
                val metrics = data?.optJSONArray("metrics")?.entries().orEmpty()
                metrics.chunked(2).forEach { pair ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                        pair.forEach { row ->
                            val valueText = if (!row.isNull("average")) {
                                "${row.optLong("count")} · 均 ${String.format(Locale.ROOT, "%.1f", row.optDouble("average"))}h"
                            } else {
                                row.optLong("count").toString()
                            }
                            PortalMetricTile(
                                label = row.field("label"),
                                value = valueText,
                                modifier = Modifier.weight(1f),
                            )
                        }
                        if (pair.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

private fun workbenchError(failure: Exception, onExpired: () -> Unit): String {
    if (failure is CancellationException) throw failure
    if (failure is ApiError && failure.code == "SESSION_EXPIRED") onExpired()
    return failure.message?.takeIf { failure is ApiError && it.isNotBlank() }
        ?: "暂时无法加载工作台数据。"
}
