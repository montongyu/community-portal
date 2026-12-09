package com.community.portal.android

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.math.BigDecimal
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

private const val remindersPath = "/admin/utility-reminders"
private enum class ReminderPage { List, Form, Detail, Preview, Result, Transfer }

private data class ReminderFilter(val account: String = "", val category: String = "", val status: String = "") {
    fun query() = listOf("accountId" to account, "category" to category, "status" to status)
        .filter { it.second.isNotBlank() }.joinToString("&") { (key, value) -> "$key=$value" }
}

private data class ReminderDraft(
    val account: String = "",
    val category: String = "",
    val reason: String = "",
    val source: String = "",
    val note: String = "",
    val information: PortalDateTimeInput = PortalDateTimeInput(),
    val hasBalance: Boolean = false,
    val balance: String = "",
    val balanceTime: PortalDateTimeInput = PortalDateTimeInput(),
    val balanceSource: String = "",
)

private fun JSONObject.reminderRows(key: String) = optJSONArray(key)?.entries().orEmpty()
private fun JSONObject.reminderChoices(key: String) = reminderRows(key).map { it.field("id") to it.field("label") }
private fun JSONObject.accountLabel() = field("kindLabel") + " · " + field("accountNumber")
private fun List<Pair<String, String>>.label(key: String) = firstOrNull { it.first == key }?.second ?: key
private val reminderDateTime = DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm:ss")
private val balanceLimit = BigDecimal("10000000000")

@Composable
internal fun AdminRemindersScreen(
    api: AccountApi,
    onBack: () -> Unit,
    onExpired: () -> Unit,
    initialId: Long? = null,
    onOpenIncident: (() -> Unit)? = null,
) {
    val scope = rememberCoroutineScope()
    val listScroll = rememberScrollState()
    var page by remember(initialId) { mutableStateOf(if (initialId == null) ReminderPage.List else ReminderPage.Detail) }
    var options by remember { mutableStateOf<JSONObject?>(null) }
    var rows by remember { mutableStateOf<List<JSONObject>?>(null) }
    var filter by remember { mutableStateOf(ReminderFilter()) }
    var applied by remember { mutableStateOf(ReminderFilter()) }
    var draft by remember { mutableStateOf(ReminderDraft()) }
    var batch by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf(setOf<Long>()) }
    var preview by remember { mutableStateOf<JSONObject?>(null) }
    var confirmed by remember { mutableStateOf(false) }
    var results by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var detail by remember { mutableStateOf<JSONObject?>(null) }
    var id by remember(initialId) { mutableLongStateOf(initialId ?: 0L) }
    var fromResult by remember { mutableStateOf(false) }
    var revision by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(true) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var notice by remember { mutableStateOf("") }
    var transferOptions by remember { mutableStateOf<JSONObject?>(null) }
    var openIncidentId by remember { mutableLongStateOf(0L) }
    val detailScroll = key(id) { rememberScrollState() }

    if (openIncidentId > 0L) {
        val returnToReminder: () -> Unit = {
            openIncidentId = 0L
            revision++
        }
        AdminExtraWorkScreen(api, StaffModule.AdminIncidents, returnToReminder, onExpired,
            initialId = openIncidentId, onOpenReminder = returnToReminder)
        return
    }

    fun failureText(failure: Exception): String {
        if (failure is CancellationException) throw failure
        if (failure is ApiError && failure.code == "SESSION_EXPIRED") onExpired()
        return if (failure is ApiError) failure.message.orEmpty() else "暂时无法连接服务器，请重试。"
    }

    fun navigate(target: ReminderPage) {
        page = target
        error = ""
        notice = ""
    }

    fun back() {
        if (saving) return
        when (page) {
            ReminderPage.List -> onBack()
            ReminderPage.Form, ReminderPage.Result -> navigate(ReminderPage.List)
            ReminderPage.Detail -> if (initialId != null) onBack()
                else navigate(if (fromResult) ReminderPage.Result else ReminderPage.List)
            ReminderPage.Preview -> navigate(ReminderPage.Form)
            ReminderPage.Transfer -> navigate(ReminderPage.Detail)
        }
    }

    BackHandler { back() }
    LaunchedEffect(api, page, id, applied, revision) {
        if (page != ReminderPage.List && page != ReminderPage.Detail) return@LaunchedEffect
        loading = true
        try {
            if (options == null || page == ReminderPage.List) options = api.get("$remindersPath/options")
            if (page == ReminderPage.List) {
                val query = applied.query()
                rows = api.get(remindersPath + if (query.isEmpty()) "" else "?$query").reminderRows("entries")
            } else {
                detail = api.get("$remindersPath/$id")
            }
        } catch (failure: Exception) {
            error = failureText(failure)
        } finally {
            loading = false
        }
    }

    fun perform(action: suspend () -> Unit) {
        if (saving || loading) return
        saving = true
        error = ""
        notice = ""
        scope.launch {
            try {
                action()
            } catch (failure: Exception) {
                error = failureText(failure)
            } finally {
                saving = false
            }
        }
    }

    fun openForm(forBatch: Boolean) {
        val now = options?.field("localTime").orEmpty()
        draft = ReminderDraft(information = PortalDateTimeInput(now.substringBefore('T'), now.substringAfter('T', "").take(5)))
        selected = emptySet()
        batch = forBatch
        navigate(ReminderPage.Form)
    }

    fun openDetail(target: Long, fromBatch: Boolean = false) {
        if (target <= 0 || saving) return
        detail = null
        id = target
        fromResult = fromBatch
        navigate(ReminderPage.Detail)
    }

    fun showIncident(incidentId: Long) {
        if (onOpenIncident != null) onOpenIncident() else openIncidentId = incidentId
    }

    fun startTransfer() = perform {
        val data = api.get("$remindersPath/$id/incident")
        val linked = data.optLong("incidentId", 0L)
        if (linked > 0L) {
            showIncident(linked)
        } else {
            transferOptions = data
            navigate(ReminderPage.Transfer)
        }
    }

    fun saveDraft() {
        val time = draft.information.timestamp()
        val balance = draft.balance.trim().toBigDecimalOrNull()
        val balanceTime = draft.balanceTime.timestamp()
        error = when {
            batch && selected.isEmpty() -> "请选择要生成草稿的户号。"
            !batch && draft.account.isBlank() -> "请选择水电户号。"
            draft.category.isBlank() -> "请选择提醒类型。"
            draft.reason.isBlank() -> "请填写提醒原因。"
            time == null -> "请选择核实或反馈时间。"
            draft.source.isBlank() -> "请填写资料来源。"
            draft.hasBalance && (balance == null || balance.scale() > 2 || balance.abs() >= balanceLimit ||
                balanceTime == null || draft.balanceSource.isBlank()) -> "请填写有效余额、余额时点及余额来源。"
            else -> ""
        }
        if (error.isNotBlank()) return
        val form = JSONObject()
            .put("accountId", draft.account.toLongOrNull() ?: 0)
            .put("category", draft.category).put("reason", draft.reason.trim()).put("note", draft.note.trim())
            .put("informationAt", time.toString()).put("source", draft.source.trim())
            .put("balance", if (draft.hasBalance) balance else JSONObject.NULL)
            .put("balanceAt", if (draft.hasBalance) balanceTime.toString() else JSONObject.NULL)
            .put("balanceSource", if (draft.hasBalance) draft.balanceSource.trim() else JSONObject.NULL)
        perform {
            if (batch) {
                preview = api.send("$remindersPath/batch/preview", "POST", JSONObject()
                    .put("ids", JSONArray(selected.toList())).put("form", form))
                confirmed = false
                navigate(ReminderPage.Preview)
            } else {
                val saved = api.send(remindersPath, "POST", form)
                id = saved.getJSONObject("detail").getJSONObject("reminder").getLong("id")
                detail = saved
                fromResult = false
                navigate(ReminderPage.Detail)
                notice = "提醒已登记，请核对接收范围。"
            }
        }
    }

    val enabled = !loading && !saving
    val settings = options
    val accounts = settings?.reminderRows("accounts").orEmpty()
    val categories = settings?.reminderChoices("categories").orEmpty()
    val statuses = settings?.reminderChoices("statuses").orEmpty()
    val outcomes = settings?.reminderChoices("outcomes").orEmpty()
    val zone = settings?.field("timeZone").orEmpty()
    val showRefresh = page == ReminderPage.List || page == ReminderPage.Detail
    val title = when (page) {
        ReminderPage.List -> "人工提醒"
        ReminderPage.Form -> if (batch) "批量生成提醒草稿" else "登记人工提醒"
        ReminderPage.Detail -> "人工提醒 #$id"
        ReminderPage.Preview -> "批量草稿预览"
        ReminderPage.Result -> "批量草稿结果"
        ReminderPage.Transfer -> "转入异常中心"
    }
    val backLabel = when (page) {
        ReminderPage.List -> "水电管理"
        ReminderPage.Preview -> "编辑草稿"
        ReminderPage.Detail -> when {
            initialId != null -> "返回异常"
            fromResult -> "批量结果"
            else -> "提醒列表"
        }
        ReminderPage.Transfer -> "提醒详情"
        else -> "提醒列表"
    }
    Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
    Column(Modifier.fillMaxSize().navigationBarsPadding().imePadding()) {
        PortalTopBar(title, backLabel, ::back, loading || saving,
            actionLabel = if (showRefresh) "刷新" else null, onAction = { error = ""; revision++ })
        if (error.isNotBlank()) PortalBanner(error, true, Modifier.padding(horizontal = 16.dp))
        if (notice.isNotBlank()) PortalBanner(notice, false, Modifier.padding(horizontal = 16.dp))
        PortalPageTransition(page, Modifier.weight(1f), page != ReminderPage.List) { visible ->
            val scroll = when (visible) {
                ReminderPage.List -> listScroll
                ReminderPage.Detail -> detailScroll
                else -> rememberScrollState()
            }
            Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                when (visible) {
                    ReminderPage.List -> {
                        var showFilters by remember { mutableStateOf(false) }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(enabled = enabled && accounts.isNotEmpty(), modifier = Modifier.weight(1f),
                                onClick = { openForm(false) }) { Text("登记人工提醒") }
                            OutlinedButton(enabled = enabled && accounts.isNotEmpty(), modifier = Modifier.weight(1f),
                                onClick = { openForm(true) }) { Text("批量生成草稿") }
                        }
                        if (settings != null) PortalCard {
                            val activeFilters = listOf(applied.account, applied.category, applied.status).count { it.isNotBlank() }
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable(enabled = enabled) { showFilters = !showFilters }
                                    .padding(vertical = 2.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Text("筛选条件", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                    if (activeFilters > 0) StatusPill("已选 $activeFilters 项", PortalTone.Primary)
                                }
                                Text(
                                    if (showFilters) "收起" else "展开",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                            PortalExpandable(showFilters) {
                                Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    if (accounts.isEmpty()) Text("本社区暂无可用户号。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    ChoiceMenu("户号", filter.account,
                                        listOf("" to "全部户号") + accounts.map { it.field("id") to it.accountLabel() }, enabled) {
                                        filter = filter.copy(account = it)
                                    }
                                    ChoiceMenu("提醒类型", filter.category, listOf("" to "全部类型") + categories, enabled) {
                                        filter = filter.copy(category = it)
                                    }
                                    ChoiceMenu("处理状态", filter.status, listOf("" to "全部状态") + statuses, enabled) {
                                        filter = filter.copy(status = it)
                                    }
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Button(enabled = enabled, modifier = Modifier.weight(1f), onClick = {
                                            applied = filter
                                            showFilters = false
                                        }) { Text("筛选提醒") }
                                        OutlinedButton(enabled = enabled, modifier = Modifier.weight(1f), onClick = {
                                            filter = ReminderFilter()
                                            applied = filter
                                            showFilters = false
                                        }) { Text("清除筛选") }
                                    }
                                }
                            }
                        }
                        rows?.let { data ->
                            if (data.isEmpty()) PortalEmptyCard("暂无符合条件的人工提醒。")
                            data.forEach { row ->
                                val stLabel = statuses.label(row.field("status"))
                                PortalCard(onClick = { if (enabled) openDetail(row.getLong("id")) }) {
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            "提醒 #" + row.field("id") + " · " + categories.label(row.field("category")),
                                            style = MaterialTheme.typography.titleMedium,
                                            modifier = Modifier.weight(1f).padding(end = 8.dp),
                                        )
                                        StatusPill(stLabel, statusTone(stLabel))
                                    }
                                    PortalInfoRow("户号", row.field("accountNumber"))
                                    Text(row.field("reason"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                    ReminderPage.Form -> ReminderEditor(draft, accounts, categories, selected, batch, enabled,
                        { draft = it }, { account -> selected = if (account in selected) selected - account else selected + account },
                        ::saveDraft)
                    ReminderPage.Detail -> detail?.let { data ->
                        ReminderDetailCards(data, categories, statuses, outcomes, zone, enabled,
                            openIncident = ::showIncident, transfer = ::startTransfer, send = {
                            perform {
                                val sent = api.send("$remindersPath/$id/send", "POST")
                                detail = sent.getJSONObject("reminder")
                                val count = sent.getJSONObject("result")
                                notice = "符合条件 " + count.optInt("eligible") + " 位，本次新增 " + count.optInt("delivered") + " 条消息。"
                            }
                        }, check = { body ->
                            perform {
                                detail = api.send("$remindersPath/$id/checks", "POST", body)
                                notice = "已保存核查记录。"
                            }
                        })
                    }
                    ReminderPage.Transfer -> transferOptions?.let { choices ->
                        val source = detail?.optJSONObject("detail")?.optJSONObject("reminder")
                        PortalCard {
                            Text("人工提醒 #$id", style = MaterialTheme.typography.titleMedium)
                            PortalInfoRow("户号", source?.field("accountNumber").orEmpty())
                        }
                        IncidentRegistrationForm(choices, enabled) { fields, photo ->
                            perform {
                                val created = api.registerIncident("$remindersPath/$id/incident", fields, photo)
                                navigate(ReminderPage.Detail)
                                showIncident(created.getLong("incidentId"))
                            }
                        }
                    }
                    ReminderPage.Preview -> preview?.let { data ->
                        val accepted = data.reminderRows("accounts")
                        PortalCard {
                            Text(categories.label(draft.category) + " · " + draft.reason,
                                style = MaterialTheme.typography.titleMedium)
                            PortalInfoRow("资料来源", draft.source)
                            Text("可生成 " + accepted.size + " 条草稿。生成后可逐条核对接收范围并发送。")
                            accepted.forEach { Text(it.accountLabel()) }
                            data.reminderRows("skipped").forEach {
                                val label = it.field("label").ifBlank { "户号 #" + it.field("id") }
                                Text("$label · " + it.field("reason"), color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        if (accepted.isNotEmpty()) {
                            ReminderCheckbox("确认生成上述提醒草稿", confirmed, enabled) { confirmed = it }
                            Button(
                                enabled = enabled && confirmed,
                                modifier = Modifier.fillMaxWidth(),
                                onClick = {
                                    perform {
                                        val saved = api.send("$remindersPath/batch", "POST",
                                            JSONObject().put("key", data.field("key")).put("confirmed", true))
                                        results = saved.reminderRows("results")
                                        navigate(ReminderPage.Result)
                                    }
                                },
                            ) { Text("生成草稿") }
                        }
                    }
                    ReminderPage.Result -> {
                        results.forEach { row ->
                            val reminderId = row.field("href").takeIf { it.startsWith("$remindersPath/") }
                                ?.substringAfterLast('/')?.toLongOrNull()
                            PortalCard {
                                Text(row.field("label").ifBlank { "户号 #" + row.field("id") },
                                    style = MaterialTheme.typography.titleMedium)
                                PortalInfoRow(row.field("outcome"), row.field("reason"))
                                if (reminderId != null) TextButton(enabled = enabled,
                                    onClick = { openDetail(reminderId, fromBatch = true) }) {
                                    Text("查看提醒 #$reminderId")
                                }
                            }
                        }
                        OutlinedButton(onClick = ::back, enabled = enabled, modifier = Modifier.fillMaxWidth()) { Text("返回提醒列表") }
                    }
                }
            }
        }
    }
    }
}

@Composable
private fun ReminderCheckbox(label: String, checked: Boolean, enabled: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp)
            .toggleable(value = checked, enabled = enabled, role = Role.Checkbox, onValueChange = onChange),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked, onCheckedChange = null, enabled = enabled)
        Text(label)
    }
}

@Composable
private fun ReminderEditor(draft: ReminderDraft, accounts: List<JSONObject>, categories: List<Pair<String, String>>,
    selected: Set<Long>, batch: Boolean, enabled: Boolean, edit: (ReminderDraft) -> Unit,
    toggleAccount: (Long) -> Unit, save: () -> Unit) {
    PortalCard {
        if (batch) {
            Text("选择户号（已选 " + selected.size + " / 20）", style = MaterialTheme.typography.titleMedium)
            accounts.forEach { a ->
                val id = a.getLong("id")
                val checked = id in selected
                ReminderCheckbox(a.accountLabel(), checked, enabled && (checked || selected.size < 20)) {
                    toggleAccount(id)
                }
            }
        } else {
            ChoiceMenu("户号", draft.account, accounts.map { it.field("id") to it.accountLabel() }, enabled) {
                edit(draft.copy(account = it))
            }
        }
        ChoiceMenu("提醒类型", draft.category, categories, enabled) { edit(draft.copy(category = it)) }
        BillField("原因", draft.reason, { edit(draft.copy(reason = it.take(120))) }, enabled)
        PortalDateTimeChoice("核实或反馈", draft.information, enabled) { edit(draft.copy(information = it)) }
        BillField("说明（可选）", draft.note, { edit(draft.copy(note = it.take(600))) }, enabled, multiline = true)
        BillField("资料来源", draft.source, { edit(draft.copy(source = it.take(400))) }, enabled, multiline = true)
        ReminderCheckbox("记录已核实的余额", draft.hasBalance, enabled) {
            edit(draft.copy(hasBalance = it))
        }
        if (draft.hasBalance) {
            BillField("余额（元）", draft.balance, { edit(draft.copy(balance = it.take(16))) }, enabled)
            PortalDateTimeChoice("余额", draft.balanceTime, enabled) { edit(draft.copy(balanceTime = it)) }
            BillField("余额来源", draft.balanceSource, { edit(draft.copy(balanceSource = it.take(400))) }, enabled)
        }
        Button(enabled = enabled, onClick = save, modifier = Modifier.fillMaxWidth()) { Text(if (batch) "预览草稿" else "登记并预览接收范围") }
    }
}

@Composable
private fun ReminderDetailCards(data: JSONObject, categories: List<Pair<String, String>>, statuses: List<Pair<String, String>>,
    outcomes: List<Pair<String, String>>, zone: String, enabled: Boolean, openIncident: (Long) -> Unit,
    transfer: () -> Unit, send: () -> Unit, check: (JSONObject) -> Unit) {
    val detail = data.getJSONObject("detail")
    val reminder = detail.getJSONObject("reminder")
    val checks = detail.reminderRows("checks")
    val id = reminder.getLong("id")
    var status by remember(id, reminder.field("status")) { mutableStateOf(reminder.field("status")) }
    var handler by remember(id, reminder.field("handlerId")) { mutableStateOf(reminder.field("handlerId")) }
    var basis by remember(id, checks.size) { mutableStateOf("") }
    var note by remember(id, checks.size) { mutableStateOf("") }
    var result by remember(id, checks.size) { mutableStateOf("") }
    fun timestamp(text: String) = runCatching {
        OffsetDateTime.parse(text).atZoneSameInstant(ZoneId.of(zone)).format(reminderDateTime)
    }.getOrDefault(text)

    var detailTab by remember(id) { mutableStateOf("DETAIL") }

    PortalCard {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text(categories.label(reminder.field("category")), style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f).padding(end = 8.dp))
            StatusPill(statuses.label(reminder.field("status")), statusTone(statuses.label(reminder.field("status"))))
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        PortalInfoRow("户号", reminder.field("accountNumber"))
        PortalInfoRow("原因", reminder.field("reason"))
        if (reminder.field("note").isNotBlank()) PortalInfoRow("说明", reminder.field("note"))
        PortalInfoRow("核实或反馈时间", timestamp(reminder.field("informationAt")))
        PortalInfoRow("资料来源", reminder.field("source"))
        if (!reminder.isNull("balance")) {
            PortalInfoRow("已核实余额", "¥" + reminder.money("balance"))
            PortalInfoRow("余额时点", timestamp(reminder.field("balanceAt")))
            PortalInfoRow("余额来源", reminder.field("balanceSource"))
        }
        PortalInfoRow("负责人", reminder.field("handler"))
        PortalInfoRow("登记", "${reminder.field("creator")} · ${timestamp(reminder.field("createdAt"))}")
        val linked = data.optLong("incidentId", 0L)
        if (linked > 0) {
            OutlinedButton(enabled = enabled, modifier = Modifier.fillMaxWidth(), onClick = { openIncident(linked) }) {
                Text("查看关联异常 #$linked")
            }
        } else if (data.optBoolean("canTransfer")) {
            OutlinedButton(enabled = enabled, modifier = Modifier.fillMaxWidth(), onClick = transfer) { Text("转入异常中心") }
        }
    }

    PortalSegmentedTabs(
        options = listOf("DETAIL" to "发送范围", "FEEDBACK" to "居民反馈", "CHECK" to "社区核查"),
        selected = detailTab,
        onSelect = { detailTab = it },
        enabled = enabled,
    )

    PortalTabContent(detailTab) { tabKey ->
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            when (tabKey) {
                "DETAIL" -> {
                    PortalCard {
                        Text("接收范围预览", style = MaterialTheme.typography.titleMedium)
                        val preview = detail.reminderRows("preview")
                        if (preview.isEmpty()) Text("当前没有符合条件的接收人。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        preview.forEach { Text("${it.field("displayName")}（${it.field("username")}）", style = MaterialTheme.typography.bodyMedium) }
                        Text("发送时重新校验户号关联和接收权限。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Button(onClick = send, enabled = enabled, modifier = Modifier.fillMaxWidth()) { Text("发送站内提醒") }
                    }
                    PortalCard {
                        Text("发送记录", style = MaterialTheme.typography.titleMedium)
                        val dispatches = detail.reminderRows("dispatches")
                        val deliveries = detail.reminderRows("deliveries").groupBy { it.optLong("dispatchId") }
                        if (dispatches.isEmpty()) Text("尚未发送。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        dispatches.forEachIndexed { idx, dispatch ->
                            if (idx > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                            Text("${dispatch.field("sender")} · ${timestamp(dispatch.field("sentAt"))}",
                                style = MaterialTheme.typography.titleSmall)
                            Text("符合条件 ${dispatch.field("eligibleCount")} 位 · 新增 ${dispatch.field("deliveredCount")} 条", style = MaterialTheme.typography.bodySmall)
                            deliveries[dispatch.optLong("id")].orEmpty().forEach { item ->
                                val read = if (item.isNull("readAt")) "未读" else "已读"
                                Text("${item.field("recipient")} · 消息 #${item.field("messageId")} · ${timestamp(item.field("deliveredAt"))} · $read",
                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
                "FEEDBACK" -> {
                    PortalCard {
                        Text("居民反馈", style = MaterialTheme.typography.titleMedium)
                        val feedback = detail.reminderRows("feedback")
                        if (feedback.isEmpty()) {
                            Text("暂无居民反馈。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        feedback.forEachIndexed { idx, fb ->
                            if (idx > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                            PortalInfoRow("${outcomes.label(fb.field("outcome"))} · ${fb.field("sender")}", timestamp(fb.field("submittedAt")))
                            if (fb.field("note").isNotBlank()) Text(fb.field("note"), style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
                "CHECK" -> {
                    PortalCard {
                        Text("登记社区核查", style = MaterialTheme.typography.titleMedium)
                        ChoiceMenu("处理状态", status, statuses, enabled) { status = it }
                        ChoiceMenu("负责人", handler, data.reminderRows("handlers").map { it.field("id") to it.field("displayName") }, enabled) {
                            handler = it
                        }
                        BillField("核查依据", basis, { basis = it.take(400) }, enabled, multiline = true)
                        BillField("处理记录", note, { note = it.take(600) }, enabled, multiline = true)
                        BillField("结果或阶段结论", result, { result = it.take(400) }, enabled, multiline = true)
                        Button(
                            enabled = enabled && status.isNotBlank() && handler.isNotBlank() &&
                                basis.isNotBlank() && note.isNotBlank() && result.isNotBlank(),
                            modifier = Modifier.fillMaxWidth(),
                            onClick = {
                                check(JSONObject().put("status", status).put("handlerId", handler.toLong())
                                    .put("basis", basis.trim()).put("note", note.trim()).put("result", result.trim()))
                            },
                        ) { Text("保存核查记录") }
                    }
                    PortalCard {
                        Text("核查历史", style = MaterialTheme.typography.titleMedium)
                        if (checks.isEmpty()) Text("暂无核查记录。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        checks.forEachIndexed { idx, ch ->
                            if (idx > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                            Text("${statuses.label(ch.field("status"))} · ${timestamp(ch.field("recordedAt"))}",
                                style = MaterialTheme.typography.titleSmall)
                            PortalInfoRow("负责人", ch.field("handler"))
                            PortalInfoRow("登记人", ch.field("recorder"))
                            PortalInfoRow("核查依据", ch.field("basis"))
                            PortalInfoRow("处理记录", ch.field("note"))
                            PortalInfoRow("结论", ch.field("result"))
                        }
                    }
                }
            }
        }
    }
}
