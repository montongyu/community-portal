package com.community.portal.android

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import java.math.BigDecimal
import java.time.LocalDate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.json.JSONObject

private enum class AdminBillPage { List, Detail, New, Correction }

private data class BillDraft(
    val version: Int = 0,
    val account: String = "",
    val start: String = "",
    val end: String = "",
    val amount: String = "",
    val due: String = "",
    val source: String = "",
    val reason: String = "",
)

private val largestBill = BigDecimal("9999999999.99")

@Composable
internal fun AdminBillsScreen(api: AccountApi, onBack: () -> Unit, onExpired: () -> Unit,
    initialId: Long? = null, initialIssueId: Long? = null, returnToIncidentId: Long? = null) {
    val scope = rememberCoroutineScope()
    val listScroll = rememberScrollState()
    var page by remember(initialId) { mutableStateOf(if (initialId == null) AdminBillPage.List else AdminBillPage.Detail) }
    var id by remember(initialId) { mutableLongStateOf(initialId ?: 0L) }
    var pageNumber by remember { mutableIntStateOf(1) }
    var attempt by remember { mutableIntStateOf(0) }
    var list by remember { mutableStateOf<JSONObject?>(null) }
    var loadedListPath by remember { mutableStateOf("") }
    var billOptions by remember { mutableStateOf<JSONObject?>(null) }
    var billFilter by remember { mutableStateOf(AdminBillFilter()) }
    var appliedBillFilter by remember { mutableStateOf(AdminBillFilter()) }
    var filtersExpanded by remember { mutableStateOf(false) }
    var detail by remember { mutableStateOf<JSONObject?>(null) }
    var draft by remember { mutableStateOf(BillDraft()) }
    var basis by remember { mutableStateOf("") }
    var receipt by remember { mutableStateOf<Bitmap?>(null) }
    var loading by remember { mutableStateOf(true) }
    var working by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var notice by remember { mutableStateOf("") }
    var showingReminders by remember { mutableStateOf(false) }
    var incidentId by remember { mutableLongStateOf(0L) }
    val detailScroll = key(id) { rememberScrollState() }
    val historyState = rememberSaveableStateHolder()

    if (showingReminders) {
        AdminRemindersScreen(api, onBack = { showingReminders = false }, onExpired = onExpired)
        return
    }
    if (incidentId > 0L) {
        val returnToBill: () -> Unit = { incidentId = 0L; attempt++ }
        AdminExtraWorkScreen(api, StaffModule.AdminIncidents, returnToBill, onExpired, initialId = incidentId,
            onOpenBillIssue = returnToBill)
        return
    }

    fun problem(failure: Exception): String {
        if (failure is CancellationException) throw failure
        if (failure is ApiError && failure.code == "SESSION_EXPIRED") onExpired()
        return if (failure is ApiError) failure.message.orEmpty() else "暂时无法连接服务器，请重试。"
    }

    fun navigate(target: AdminBillPage) {
        error = ""
        notice = ""
        page = target
    }

    fun back() {
        if (working) return
        when (page) {
            AdminBillPage.List -> onBack()
            AdminBillPage.Detail -> if (initialId != null) onBack() else navigate(AdminBillPage.List)
            AdminBillPage.New -> navigate(AdminBillPage.List)
            AdminBillPage.Correction -> navigate(AdminBillPage.Detail)
        }
    }

    fun applyBillFilter(filter: AdminBillFilter) {
        appliedBillFilter = filter
        filtersExpanded = false
        pageNumber = 1
        attempt++
        error = ""
    }

    BackHandler { back() }
    LaunchedEffect(pageNumber) { listScroll.scrollTo(0) }
    val listPath = appliedBillFilter.path(pageNumber)
    LaunchedEffect(api, page, id, listPath, attempt) {
        if (page == AdminBillPage.Correction) return@LaunchedEffect
        loading = true
        try {
            when (page) {
                AdminBillPage.List -> {
                    if (billOptions == null) billOptions = api.get("/admin/bills/options")
                    list = api.get(listPath)
                    loadedListPath = listPath
                }
                AdminBillPage.Detail -> detail = api.get("/admin/bills/$id")
                AdminBillPage.New -> billOptions = api.get("/admin/bills/options")
                AdminBillPage.Correction -> Unit
            }
        } catch (failure: Exception) {
            error = problem(failure)
        } finally {
            loading = false
        }
    }

    fun perform(action: suspend () -> Unit) {
        if (working || loading) return
        working = true
        error = ""
        notice = ""
        scope.launch {
            try {
                action()
            } catch (failure: Exception) {
                error = problem(failure)
            } finally {
                working = false
            }
        }
    }

    fun saveBill() {
        val amount = draft.amount.trim().toBigDecimalOrNull()
        val create = page == AdminBillPage.New
        val account = draft.account.toLongOrNull()
        val starts = draft.start.takeIf { it.isNotBlank() }?.let(LocalDate::parse)
        val ends = draft.end.takeIf { it.isNotBlank() }?.let(LocalDate::parse)
        error = when {
            create && account == null -> "请选择水电户号。"
            create && (starts == null || ends == null || ends < starts) -> "请选择有效的账期，结束日期不能早于起始日期。"
            amount == null || amount.signum() < 0 || amount > largestBill ||
                amount.stripTrailingZeros().scale() > 2 -> "请填写有效的应缴金额，最多两位小数。"
            draft.source.isBlank() -> "请填写资料来源。"
            !create && draft.reason.isBlank() -> "请填写更正原因。"
            else -> ""
        }
        if (error.isNotBlank()) return
        val body = JSONObject().put("amount", amount).put("source", draft.source.trim())
            .put("dueDate", draft.due.ifBlank { null } ?: JSONObject.NULL)
        if (create) {
            body.put("accountId", account).put("periodStart", draft.start).put("periodEnd", draft.end)
        } else {
            body.put("version", draft.version).put("reason", draft.reason.trim())
        }
        val path = if (create) "/admin/bills" else "/admin/bills/$id/corrections"
        perform {
            val saved = api.send(path, "POST", body)
            detail = saved
            id = saved.getJSONObject("bill").getLong("id")
            basis = ""
            navigate(AdminBillPage.Detail)
            notice = if (create) "账单已录入。" else "更正已保存，原版本仍可在账单时间线查看。"
        }
    }

    fun showReceipt(feedbackId: Long) = perform {
        receipt = api.billReceipt(id, feedbackId, administrator = true)
        if (receipt == null) error = "无法读取这张缴费凭证。"
    }

    fun openIncident(target: Long) {
        if (target == returnToIncidentId) onBack() else incidentId = target
    }

    fun transferIssue(issueId: Long) = perform {
        val result = api.send("/admin/bills/$id/issues/$issueId/incident", "POST")
        openIncident(result.getLong("incidentId"))
    }

    val title = when (page) {
        AdminBillPage.List -> "水电管理"
        AdminBillPage.Detail -> "水电账单 #$id"
        AdminBillPage.New -> "录入水电账单"
        AdminBillPage.Correction -> "更正水电账单"
    }
    val backLabel = when (page) {
        AdminBillPage.List -> "工作台"
        AdminBillPage.Detail -> if (initialId == null) "列表" else "返回"
        AdminBillPage.New -> "列表"
        AdminBillPage.Correction -> "账单详情"
    }
    val enabled = !loading && !working
    Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
    Column(Modifier.fillMaxSize().navigationBarsPadding().imePadding()) {
        PortalTopBar(title, backLabel, ::back, loading || working,
            actionLabel = if (page != AdminBillPage.Correction) "刷新" else null,
            onAction = { error = ""; attempt++ })
        if (error.isNotBlank()) PortalBanner(error, true, Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
        if (notice.isNotBlank()) PortalBanner(notice, false, Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
        PortalPageTransition(page, Modifier.weight(1f), page != AdminBillPage.List) { visible ->
            val scroll = when (visible) {
                AdminBillPage.List -> listScroll
                AdminBillPage.Detail -> detailScroll
                else -> rememberScrollState()
            }
            Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                when (visible) {
                    AdminBillPage.List -> {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                enabled = enabled,
                                modifier = Modifier.weight(1f),
                                onClick = {
                                    draft = BillDraft()
                                    navigate(AdminBillPage.New)
                                },
                            ) { Text("录入账单") }
                            OutlinedButton(
                                enabled = enabled,
                                modifier = Modifier.weight(1f),
                                onClick = { showingReminders = true },
                            ) {
                                Text("人工提醒")
                            }
                        }
                        billOptions?.let { options ->
                            AdminBillFilters(options, billFilter, appliedBillFilter, filtersExpanded, enabled,
                                onToggle = { filtersExpanded = !filtersExpanded },
                                onChange = { billFilter = it },
                                onApply = { applyBillFilter(billFilter) },
                                onClear = {
                                    billFilter = AdminBillFilter()
                                    applyBillFilter(billFilter)
                                },
                                onTogglePending = {
                                    val status = if (appliedBillFilter.pendingOnly) "" else "PENDING"
                                    billFilter = billFilter.copy(status = status)
                                    applyBillFilter(appliedBillFilter.copy(status = status))
                                })
                        }
                        list?.takeIf { loadedListPath == listPath }?.let { data ->
                            val rows = data.getJSONArray("entries").entries()
                            if (rows.isEmpty()) PortalEmptyCard(if (appliedBillFilter.count == 0) "暂无水电账单。"
                                else "暂无符合条件的账单。")
                            rows.forEach { bill ->
                                PortalCard(onClick = {
                                    if (enabled) {
                                        id = bill.getLong("id")
                                        detail = null
                                        basis = ""
                                        navigate(AdminBillPage.Detail)
                                    }
                                }) { AdminBillSummary(bill) }
                            }
                            val lastPage = data.optInt("lastPage", 1)
                            val currentPage = data.optInt("page", pageNumber)
                            if (lastPage > 1) Row(Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                TextButton(onClick = { pageNumber = currentPage - 1 }, enabled = enabled && currentPage > 1) { Text("上一页") }
                                Text("$currentPage / $lastPage")
                                TextButton(onClick = { pageNumber = currentPage + 1 }, enabled = enabled && currentPage < lastPage) { Text("下一页") }
                            }
                        }
                    }
                    AdminBillPage.Detail -> detail?.let { data ->
                        val bill = data.getJSONObject("bill")
                        val version = bill.getInt("versionNo")
                        val history = data.optJSONArray("history")?.entries().orEmpty()
                        val current = history.firstOrNull { it.getJSONObject("version").optInt("versionNo") == version }
                            ?.getJSONObject("version")
                        PortalCard {
                            AdminBillSummary(bill)
                            current?.let { PortalInfoRow("资料来源", it.field("source")) }
                            if (current != null) OutlinedButton(enabled = enabled, modifier = Modifier.fillMaxWidth(), onClick = {
                                draft = BillDraft(version = version, amount = current.money("amountDue"),
                                    due = current.field("dueDate"), source = current.field("source"))
                                navigate(AdminBillPage.Correction)
                            }) { Text("更正账单") }
                        }
                        val pending = data.optJSONArray("feedbacks")?.entries()?.firstOrNull { it.optBoolean("canReview") }
                        if (pending != null) PortalCard {
                            Text("待核对的缴费反馈", style = MaterialTheme.typography.titleMedium)
                            PortalInfoRow("提交人", pending.field("submitter"))
                            PortalInfoRow("原渠道缴费时间", pending.field("paidAt"))
                            PortalInfoRow("实际缴费金额", "¥" + pending.money("amount"))
                            if (pending.field("note").isNotBlank()) PortalInfoRow("说明", pending.field("note"))
                            if (pending.optBoolean("hasReceipt")) TextButton(enabled = enabled,
                                onClick = { showReceipt(pending.getLong("id")) }) { Text("查看缴费凭证") }
                            BillField("核对依据或退回理由", basis, { basis = it.take(400) }, enabled, multiline = true)
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(
                                    enabled = enabled && basis.isNotBlank(),
                                    modifier = Modifier.weight(1f),
                                    onClick = {
                                        perform {
                                            detail = api.send("/admin/bills/$id/review", "POST", JSONObject()
                                                .put("version", pending.getInt("versionNo"))
                                                .put("feedbackId", pending.getLong("id")).put("decision", "CONFIRMED")
                                                .put("basis", basis.trim()))
                                            basis = ""
                                            notice = "缴费反馈已核对。"
                                        }
                                    },
                                ) { Text("核对通过") }
                                OutlinedButton(
                                    enabled = enabled && basis.isNotBlank(),
                                    modifier = Modifier.weight(1f),
                                    onClick = {
                                        perform {
                                            detail = api.send("/admin/bills/$id/review", "POST", JSONObject()
                                                .put("version", pending.getInt("versionNo"))
                                                .put("feedbackId", pending.getLong("id")).put("decision", "RETURNED")
                                                .put("basis", basis.trim()))
                                            basis = ""
                                            notice = "已退回居民补充。"
                                        }
                                    },
                                ) { Text("退回补充") }
                            }
                        }
                        historyState.SaveableStateProvider(id) {
                            BillHistory(bill.getLong("id"), version, history, enabled, ::showReceipt,
                                openIncident = ::openIncident, transferIssue = ::transferIssue, sourceIssueId = initialIssueId)
                        }
                    }
                    AdminBillPage.New, AdminBillPage.Correction -> {
                        val create = visible == AdminBillPage.New
                        val options = billOptions?.getJSONArray("accounts")?.entries().orEmpty()
                        when {
                            !create || options.isNotEmpty() -> AdminBillEditor(draft, options, create, enabled,
                                { draft = it }, ::saveBill)
                            billOptions != null -> PortalEmptyCard("本社区暂无可用的水电户号，请先从「户号关联」办理。")
                        }
                    }
                }
            }
        }
    }
    }
    receipt?.let { BillReceiptDialog(it) { receipt = null } }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AdminBillSummary(bill: JSONObject) {
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(bill.field("kindLabel") + "账单 #" + bill.field("id"), style = MaterialTheme.typography.titleMedium)
        StatusPill(bill.field("statusLabel"), statusTone(bill.field("statusLabel")))
    }
    PortalInfoRow("户号", bill.field("accountNumber"))
    if (bill.field("address").isNotBlank()) PortalInfoRow("服务地址", bill.field("address"))
    PortalInfoRow("账期", bill.field("period"))
    PortalInfoRow("应缴金额", "¥" + bill.money("amount"))
    PortalInfoRow("截止日期", bill.field("dueDate"))
    PortalInfoRow("当前版本", "第 " + bill.field("versionNo") + " 版")
}

@Composable
private fun AdminBillEditor(draft: BillDraft, accounts: List<JSONObject>, create: Boolean, enabled: Boolean,
    change: (BillDraft) -> Unit, save: () -> Unit) {
    PortalCard {
        if (create) {
            ChoiceMenu("水电户号", draft.account, accounts.map {
                it.field("id") to listOf(it.field("kindLabel"), it.field("accountNumber"), it.field("address"))
                    .filter(String::isNotBlank).joinToString(" · ")
            }, enabled) { change(draft.copy(account = it)) }
            PortalDateChoice("账期起始日期", draft.start, enabled) { change(draft.copy(start = it)) }
            PortalDateChoice("账期结束日期", draft.end, enabled) { change(draft.copy(end = it)) }
        } else {
            Text("基于第 " + draft.version + " 版进行更正", style = MaterialTheme.typography.titleMedium)
        }
        BillField("应缴金额（元）", draft.amount, { change(draft.copy(amount = it.take(16))) }, enabled,
            keyboard = KeyboardType.Decimal)
        PortalDateChoice("截止日期（可选）", draft.due, enabled) { change(draft.copy(due = it)) }
        if (draft.due.isNotBlank()) TextButton(onClick = { change(draft.copy(due = "")) }, enabled = enabled) {
            Text("清除截止日期")
        }
        BillField("资料来源", draft.source, { change(draft.copy(source = it.take(400))) }, enabled, multiline = true)
        if (!create) BillField("更正原因", draft.reason, { change(draft.copy(reason = it.take(400))) },
            enabled, multiline = true)
        Button(onClick = save, enabled = enabled, modifier = Modifier.fillMaxWidth()) { Text(if (create) "保存账单" else "保存更正") }
    }
}
