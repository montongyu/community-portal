package com.community.portal.android

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.LocalTime
import java.util.UUID

private enum class PetPage { List, Publish, Detail }
private enum class PetListSection(val label: String) { Requests("照护需求"), Visits("到场核验") }
private enum class PetTab(val label: String) {
    Care("照护与约定"), Applications("申请与沟通"), Visit("回执与验收"), Changes("改约与历史")
}

private data class PetAction(val title: String, val path: String, val label: String? = null,
    val decision: String? = null)

private fun JSONObject.rows(key: String) = optJSONArray(key)?.entries().orEmpty()
private fun options(data: JSONObject, key: String, label: String = "label") =
    data.rows(key).map { it.field("id") to it.field(label) }
private fun petTime(value: String) = value.replace('T', ' ').take(16)
private fun newToken() = UUID.randomUUID().toString()

@Composable
internal fun PetScreen(api: AccountApi, onBack: () -> Unit, onExpired: () -> Unit,
    initialTaskId: Long? = null, initialPublish: Boolean = false) {
    val scope = rememberCoroutineScope()
    val scroll = rememberLazyListState()
    var page by remember {
        mutableStateOf(
            when {
                initialTaskId != null -> PetPage.Detail
                initialPublish -> PetPage.Publish
                else -> PetPage.List
            },
        )
    }
    var tab by remember { mutableStateOf(PetTab.Care) }
    var listSection by remember { mutableStateOf(PetListSection.Requests) }
    var visitTaskId by remember { mutableStateOf<Long?>(null) }
    var pageNumber by remember { mutableIntStateOf(1) }
    var taskId by remember { mutableLongStateOf(initialTaskId ?: 0L) }
    var revision by remember { mutableIntStateOf(0) }
    var browse by remember { mutableStateOf<JSONObject?>(null) }
    var choices by remember { mutableStateOf<JSONObject?>(null) }
    var detail by remember { mutableStateOf<JSONObject?>(null) }
    val draft = remember { mutableStateMapOf("petType" to "CAT", "start" to "09:00",
        "end" to "11:00", "durationMinutes" to "30", "feeBasis" to "VISIT") }
    var items by remember { mutableStateOf(emptySet<String>()) }
    val messages = remember { mutableStateMapOf<Long, String>() }
    val messageRetry = remember { mutableStateMapOf<Long, String>() }
    var publishRetry by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var notice by remember { mutableStateOf("") }
    var action by remember { mutableStateOf<PetAction?>(null) }
    var actionNote by remember { mutableStateOf("") }
    var newStart by remember { mutableStateOf(PortalDateTimeInput()) }
    var newEnd by remember { mutableStateOf(PortalDateTimeInput()) }
    var changeReason by remember { mutableStateOf("") }
    var verifyNote by remember { mutableStateOf("") }

    fun problem(failure: Exception): String {
        if (failure is CancellationException) throw failure
        if (failure is ApiError && failure.code == "SESSION_EXPIRED") onExpired()
        return if (failure is ApiError) failure.message.orEmpty() else "暂时无法连接服务器，请重试。"
    }

    fun navigate(target: PetPage) {
        page = target
        error = ""
        notice = ""
    }

    fun back() {
        if (saving) return
        if (initialTaskId != null || initialPublish) onBack()
        else if (page != PetPage.List) navigate(PetPage.List)
        else if (publishRetry != null) navigate(PetPage.Publish)
        else onBack()
    }

    fun openTask(id: Long) {
        if (id != taskId) {
            messages.clear()
            messageRetry.clear()
            newStart = PortalDateTimeInput(); newEnd = PortalDateTimeInput(); changeReason = ""
        }
        taskId = id
        detail = null
        tab = PetTab.Care
        navigate(PetPage.Detail)
    }

    fun prompt(value: PetAction) {
        actionNote = ""
        error = ""
        action = value
    }

    fun post(path: String, body: JSONObject = JSONObject(), failed: (Exception) -> Unit = {},
        done: (JSONObject) -> Unit = { revision++ }) {
        if (saving) return
        saving = true
        error = ""
        notice = ""
        scope.launch {
            try {
                done(api.send(path, "POST", body))
            } catch (failure: Exception) {
                error = problem(failure)
                failed(failure)
            } finally {
                saving = false
            }
        }
    }

    BackHandler { back() }

    LaunchedEffect(page, taskId, pageNumber, revision) {
        loading = true
        try {
            when (page) {
                PetPage.List -> browse = api.get("/pets?page=$pageNumber")
                PetPage.Detail -> detail = api.get("/pets/$taskId")
                PetPage.Publish -> {
                    val data = api.get("/pets/options")
                    choices = data
                    if (publishRetry == null) {
                        val owned = data.rows("pets").map { it.field("id") }
                        if (draft["petId"] !in owned) draft["petId"] = owned.firstOrNull().orEmpty()
                        draft.putIfAbsent("date", LocalDate.parse(data.field("today")).plusDays(1).toString())
                        draft.putIfAbsent("contact", data.field("phone"))
                    }
                }
            }
        } catch (failure: Exception) {
            error = problem(failure)
            if (failure is ApiError && failure.status in listOf(403, 404)) {
                when (page) {
                    PetPage.List -> browse = null
                    PetPage.Publish -> choices = null
                    PetPage.Detail -> detail = null
                }
            }
        } finally { loading = false }
    }

    fun publish() {
        if (draft["petId"].orEmpty().isBlank() || draft["durationMinutes"]?.toIntOrNull() == null ||
            draft["fee"]?.toBigDecimalOrNull() == null || items.isEmpty()) {
            error = "请选择宠物和照护项目，并填写有效时长和服务报酬。"
            return
        }
        val body = try {
            val start = LocalTime.parse(draft["start"].orEmpty())
            val end = LocalTime.parse(draft["end"].orEmpty())
            if (!end.isAfter(start)) {
                error = "可到访结束时间须晚于开始时间。"
                return
            }
            JSONObject(draft as Map<*, *>).put("petId", draft.getValue("petId").toLong())
                .put("durationMinutes", draft.getValue("durationMinutes").toInt())
                .put("date", LocalDate.parse(draft["date"].orEmpty()).toString())
                .put("start", start.toString())
                .put("end", end.toString())
                .put("items", JSONArray(items.sorted()))
        } catch (_: java.time.DateTimeException) {
            error = "请选择照护日期和可到访时段。"
            return
        }
        val token = publishRetry ?: newToken()
        post("/pets", JSONObject().put("requestId", token).put("form", body), failed = { failure ->
            if (failure !is ApiError || failure.status >= 500) {
                publishRetry = token
                error = "提交结果未知。请先刷新照护列表，或使用这份原申请重试。"
            }
        }) { result ->
            val id = result.getLong("id")
            publishRetry = null
            draft.keys.retainAll(setOf("petType", "start", "end", "durationMinutes", "feeBasis"))
            items = emptySet()
            if (result.getBoolean("canView")) openTask(id) else navigate(PetPage.List)
            notice = "需求 #$id 已发布。"
        }
    }

    val petBusy = loading || saving
    visitTaskId?.let { targetTaskId ->
        CareVisitTrailScreen(
            api = api,
            taskId = targetTaskId,
            carer = false,
            onBack = { visitTaskId = null; revision++ },
            onExpired = onExpired,
        )
        return
    }
    val petTitle = when (page) {
        PetPage.List -> "宠物照护"
        PetPage.Publish -> "发布照护需求"
        PetPage.Detail -> "照护详情"
    }
    val petBack = if (initialTaskId != null || initialPublish) "返回" else if (page == PetPage.List) {
        if (publishRetry != null) "原申请" else "工作台"
    } else "照护列表"
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize().imePadding()) {
            PortalTopBar(
                title = petTitle,
                backLabel = petBack,
                onBack = ::back,
                busy = petBusy,
                actionLabel = "刷新",
                onAction = { error = ""; revision++ },
            )
            Column(Modifier.weight(1f).padding(horizontal = 16.dp).navigationBarsPadding()) {
                if (notice.isNotBlank()) PortalBanner(notice, isError = false, modifier = Modifier.padding(top = 10.dp))
                if (error.isNotBlank()) PortalBanner(error, isError = true, modifier = Modifier.padding(top = 10.dp))
                when (page) {
                PetPage.List -> LazyColumn(state = scroll, contentPadding = PaddingValues(vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    item {
                        PortalSegmentedTabs(
                            options = PetListSection.entries.map { it to it.label },
                            selected = listSection,
                            onSelect = { listSection = it },
                            enabled = !saving,
                        )
                    }
                    if (listSection == PetListSection.Visits) {
                        item {
                            PortalTabContent(listSection) { _ ->
                                CareVisitListContent(
                                    api = api,
                                    carer = false,
                                    refreshTick = revision,
                                    onOpenTask = { visitTaskId = it },
                                    onExpired = onExpired,
                                )
                            }
                        }
                    } else {
                        item {
                            Button(
                                onClick = { navigate(PetPage.Publish) },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(if (publishRetry == null) "＋ 发布单次宠物照护" else "打开原申请")
                            }
                        }
                        val tasks = browse?.rows("entries").orEmpty()
                        if (!loading && browse != null && tasks.isEmpty()) item { PortalEmptyCard("暂无可查看的照护需求。") }
                        items(tasks, key = { it.getLong("id") }) { task ->
                            PortalCard(onClick = { openTask(task.getLong("id")) }) { Summary(task) }
                        }
                        val current = browse?.optInt("page", 1) ?: 1
                        val last = browse?.optInt("lastPage", 1) ?: 1
                        if (last > 1) item {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                TextButton(onClick = { pageNumber = current - 1; scope.launch { scroll.scrollToItem(0) } },
                                    enabled = !loading && current > 1) { Text("上一页") }
                                Text("$current / $last", Modifier.padding(top = 12.dp))
                                TextButton(onClick = { pageNumber = current + 1; scope.launch { scroll.scrollToItem(0) } },
                                    enabled = !loading && current < last) { Text("下一页") }
                            }
                        }
                    }
                }
                PetPage.Publish -> choices?.let {
                    PublishForm(
                        data = it,
                        draft = draft,
                        chosen = items,
                        select = { next -> items = next },
                        enabled = !saving && !loading,
                        retry = publishRetry != null,
                        verifyNote = verifyNote,
                        onVerifyNote = { value -> verifyNote = value },
                        onApplyVerification = {
                            post("/pets/verification-request", JSONObject().put("note", verifyNote.trim())) { updated ->
                                choices = updated
                                verifyNote = ""
                                notice = "住户核验申请已提交，请等待社区管理员审核。"
                            }
                        },
                        submit = ::publish,
                    )
                }
                PetPage.Detail -> detail?.let { model ->
                    Row(
                        Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("照护任务 #$taskId", style = MaterialTheme.typography.titleLarge)
                        val st = model.getJSONObject("task").field("status")
                        StatusPill(st, statusTone(st))
                    }
                    PortalSegmentedTabs(
                        options = PetTab.entries.map { it to it.label },
                        selected = tab,
                        onSelect = { tab = it },
                        enabled = !saving,
                        scrollable = true,
                    )
                    PortalTabContent(tab) { activeTab ->
                        LazyColumn(contentPadding = PaddingValues(vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            when (activeTab) {
                                PetTab.Care -> item { Care(model, !saving, ::prompt) }
                                PetTab.Applications -> {
                                    val entries = model.rows("applications")
                                    if (entries.isEmpty()) item { Text("暂无可查看的照护申请。") }
                                    items(entries, key = { it.getLong("id") }) { candidate ->
                                        val id = candidate.getLong("id")
                                        val retry = messageRetry[id]
                                        Application(
                                            row = candidate,
                                            note = messages[id].orEmpty(),
                                            enabled = !saving,
                                            retry = retry != null,
                                            change = { messages[id] = it },
                                            send = {
                                                val token = retry ?: newToken()
                                                post("/pets/$taskId/applications/$id/message",
                                                    JSONObject().put("requestId", token).put("note", messages[id].orEmpty()),
                                                    failed = { failure ->
                                                        if (failure !is ApiError || failure.status >= 500) messageRetry[id] = token
                                                    }) {
                                                    messages.remove(id)
                                                    messageRetry.remove(id)
                                                    revision++
                                                    notice = "沟通消息已发送。"
                                                }
                                            },
                                            select = { prompt(PetAction("同意照护申请", "/applications/$id/select")) },
                                            decline = { prompt(PetAction("拒绝照护申请", "/applications/$id/decline")) },
                                        )
                                    }
                                }
                                PetTab.Visit -> item { Visit(api, model, taskId, revision, !saving, onExpired, ::prompt) }
                                PetTab.Changes -> item {
                                    Changes(api, taskId, model, newStart, newEnd, changeReason, !saving,
                                        { newStart = it }, { newEnd = it }, { changeReason = it }, {
                                            val start = newStart.timestamp()
                                            val end = newEnd.timestamp()
                                            if (start != null && end != null && end.isAfter(start)) {
                                                val body = JSONObject().put("start", start.toString())
                                                    .put("end", end.toString()).put("reason", changeReason)
                                                post("/pets/$taskId/reschedule", body) {
                                                    newStart = PortalDateTimeInput()
                                                    newEnd = PortalDateTimeInput()
                                                    changeReason = ""
                                                    revision++
                                                    notice = "改约已提出，原约定继续有效。"
                                                }
                                            }
                                        }, ::prompt, onExpired)
                                }
                            }
                        }
                    }
                }
            }
            }
        }
    }

    action?.let { choice ->
        AlertDialog(onDismissRequest = { if (!saving) action = null }, title = { Text(choice.title) }, text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (choice.path == "/cancel") Text("确认后预约终止，临时入户权限关闭。")
                if (choice.path.endsWith("/select")) Text("请核对申请时段。同意后预约立即确认。")
                if (choice.path.endsWith("/decline")) Text("确定未同意该照护申请吗？拒绝后系统将发送站内通知给对方。")
                choice.label?.let { Field(it, actionNote, { actionNote = it }, !saving, 300, multiline = true) }
                if (error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error)
            }
        }, confirmButton = {
            Button(enabled = !saving && (choice.label == null || actionNote.isNotBlank()), onClick = {
                val body = JSONObject().put("note", actionNote)
                if (choice.path == "/cancel") body.put("confirmed", true)
                choice.decision?.let { body.put("decision", it) }
                post("/pets/$taskId" + choice.path, body) {
                    action = null
                    revision++
                    notice = when (choice.path) {
                        "/verify" -> "已验收。"
                        "/cancel" -> "已终止照护。"
                        else -> if (choice.path.endsWith("/decline")) "已拒绝该照护申请。" else "操作已保存。"
                    }
                    if (choice.path.endsWith("/select")) tab = PetTab.Care
                }
            }) { Text("确认办理") }
        }, dismissButton = { TextButton(enabled = !saving, onClick = { action = null; error = "" }) { Text("返回") } })
    }
}

@Composable
private fun PublishForm(
    data: JSONObject,
    draft: MutableMap<String, String>,
    chosen: Set<String>,
    select: (Set<String>) -> Unit,
    enabled: Boolean,
    retry: Boolean,
    verifyNote: String,
    onVerifyNote: (String) -> Unit,
    onApplyVerification: () -> Unit,
    submit: () -> Unit,
) {
    val editing = enabled && !retry
    val verified = data.optBoolean("verified", false)
    val verificationRequest = data.optJSONObject("verificationRequest")
    val reqStatus = verificationRequest?.field("status").orEmpty()
    LazyColumn(contentPadding = PaddingValues(vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { Text("发布单次宠物照护", style = MaterialTheme.typography.headlineSmall) }
        if (!verified) {
            item {
                PortalCard {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("住户资料核验", style = MaterialTheme.typography.titleMedium)
                        when (reqStatus) {
                            "PENDING" -> StatusPill("核验审核中", PortalTone.Warning)
                            "REJECTED" -> StatusPill("核验未通过", PortalTone.Danger)
                            else -> StatusPill("未核验", PortalTone.Neutral)
                        }
                    }
                    Text(
                        "发布照护需求前，须先由社区管理员根据您的住户资料完成核验。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (reqStatus == "PENDING" && verificationRequest != null) {
                        if (verificationRequest.field("submittedAt").isNotBlank()) {
                            PortalInfoRow("提交时间", verificationRequest.field("submittedAt"))
                        }
                        if (verificationRequest.field("note").isNotBlank()) {
                            PortalInfoRow("补充说明", verificationRequest.field("note"))
                        }
                        Text(
                            "审核通过后会通过站内消息通知您，也可稍后点击右上角「刷新」直接发布。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    } else {
                        if (reqStatus == "REJECTED" && verificationRequest != null &&
                            verificationRequest.field("reviewNote").isNotBlank()
                        ) {
                            PortalBanner("上次核验未通过：${verificationRequest.field("reviewNote")}", isError = true)
                        }
                        Field(
                            label = "住户资料补充说明（选填，如楼栋门牌、联系方式等）",
                            value = verifyNote,
                            change = onVerifyNote,
                            enabled = enabled,
                            max = 500,
                            multiline = true,
                        )
                        Button(
                            onClick = onApplyVerification,
                            enabled = enabled,
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text("申请社区管理员核验") }
                    }
                }
            }
        }
        if (data.rows("pets").isEmpty()) item {
            Text("暂无可代办的宠物。请在「个人信息 → 家庭档案与授权」添加宠物或取得代办权限，再返回刷新。")
        }
        if (!verified || data.rows("pets").isEmpty()) return@LazyColumn
        item { ChoiceMenu("家庭宠物", draft["petId"].orEmpty(), options(data, "pets", "name"), editing) { draft["petId"] = it } }
        item { ChoiceMenu("宠物类型", draft["petType"].orEmpty(), options(data, "kinds"), editing) { draft["petType"] = it } }
        item { PortalDateChoice("照护日期", draft["date"].orEmpty(), editing) { draft["date"] = it } }
        item { PortalTimeChoice("可到访开始", draft["start"].orEmpty(), editing) { draft["start"] = it } }
        item { PortalTimeChoice("可到访结束", draft["end"].orEmpty(), editing) { draft["end"] = it } }
        item { Field("预计时长（分钟）", draft["durationMinutes"].orEmpty(), { draft["durationMinutes"] = it }, editing, 3) }
        item { Text("基础照护清单") }
        items(options(data, "items")) { (id, label) ->
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
                .toggleable(id in chosen, enabled = editing, role = Role.Checkbox,
                    onValueChange = { select(if (it) chosen + id else chosen - id) }),
                verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = id in chosen, enabled = editing, onCheckedChange = null,
                    modifier = Modifier.padding(horizontal = 12.dp))
                Text(label)
            }
        }
        item { Field("服务报酬（元）", draft["fee"].orEmpty(), { draft["fee"] = it }, editing, 11, KeyboardType.Decimal) }
        item { ChoiceMenu("计费方式", draft["feeBasis"].orEmpty(), options(data, "fees"), editing) { draft["feeBasis"] = it } }
        for ((id, label, max) in listOf(Triple("careCard", "照护卡", 1200), Triple("address", "精确地址", 250),
            Triple("contact", "联系方式", 100), Triple("handover", "交接说明", 500))) {
            item { Field(label, draft[id].orEmpty(), { draft[id] = it }, editing, max, multiline = id in setOf("careCard", "handover")) }
        }
        item {
            Text("门锁密码请在线下单独交接。")
            Button(enabled = enabled, onClick = submit) { Text(if (retry) "使用原申请重试" else "发布照护需求") }
        }
    }
}

@Composable
private fun Summary(task: JSONObject) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("照护 #${task.getLong("id")} · " + task.field("kind"), style = MaterialTheme.typography.titleMedium)
        StatusPill(task.field("status"), statusTone(task.field("status")))
    }
    Text(
        petTime(task.field("start")) + " 至 " + petTime(task.field("end")),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(task.field("services").ifBlank { task.field("duration") + " 分钟" }, style = MaterialTheme.typography.bodySmall)
        Text(
            "¥" + task.field("fee") + " / " + task.field("feeBasis"),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
        )
    }
}

@Composable
private fun Care(data: JSONObject, enabled: Boolean, action: (PetAction) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Summary(data.getJSONObject("task"))
        Text(data.field("phase"), style = MaterialTheme.typography.titleMedium)
        PetText("", data.field("explanation"))
        data.optJSONObject("next")?.let { Text(it.field("owner") + " · " + it.field("next")) }
        data.rows("pending").forEach { Text(it.field("owner") + " · " + it.field("next")) }
        PetText("宠物", data.field("petName"))
        PetText("档案备注", data.field("petNotes"))
        data.optJSONObject("agreement")?.let { agreement ->
            Text("照护约定第 " + agreement.field("version") + " 版", style = MaterialTheme.typography.titleMedium)
            Text(petTime(agreement.field("start")) + " 至 " + petTime(agreement.field("end")))
            PetText("照护卡", agreement.field("card"))
            PetText("清单", agreement.field("checklist"))
            Text("服务报酬 ¥" + agreement.field("fee") + " · " + agreement.field("feeBasis"))
            if (agreement.optBoolean("historicalConfirmation")) Text("历史记录：照护者曾确认此约定。")
        }
        data.optJSONObject("access")?.let {
            Text(it.field("title"), style = MaterialTheme.typography.titleMedium)
            PetText("精确地址", it.field("address"))
            PetText("联系方式", it.field("contact"))
            PetText("交接说明", it.field("handover"))
        }
        if (data.optBoolean("recurring")) Text("此任务来自周期计划，改约与取消请在网页原周期计划办理。")
        if (data.optBoolean("canTerminate")) {
            OutlinedButton(enabled = enabled, onClick = { action(PetAction("取消或终止照护", "/cancel", "取消原因")) }) {
                Text("取消或终止照护")
            }
        }
    }
}

@Composable
private fun Application(
    row: JSONObject,
    note: String,
    enabled: Boolean,
    retry: Boolean,
    change: (String) -> Unit,
    send: () -> Unit,
    select: () -> Unit,
    decline: () -> Unit,
) {
    OutlinedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(row.field("name") + "的申请", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                if (row.optBoolean("selected")) StatusPill("已选定", PortalTone.Success)
                else if (row.optBoolean("declined")) StatusPill("已未同意", PortalTone.Neutral)
            }
            Text(petTime(row.field("start")) + " 至 " + petTime(row.field("end")))
            PetText("申请说明", row.field("note"))
            PetText("照护经验", row.field("experience"))
            if (row.field("meeting").isNotBlank()) {
                Text("历史会面记录 · " + row.field("meeting") + " · " + petTime(row.field("meetingStart")))
                PetText("会面备注", row.field("meetingNote"))
                Text("雇主登记 " + (if (row.optBoolean("ownerMet")) "有" else "无") +
                    " · 照护者登记 " + if (row.optBoolean("carerMet")) "有" else "无")
            }
            Text("任务内沟通")
            row.rows("messages").forEach { Entry(it) }
            if (row.optBoolean("canMessage")) {
                Field("沟通内容", note, change, enabled && !retry, 600, multiline = true)
                Text("住址及门锁信息请使用专用交接流程。")
                OutlinedButton(enabled = enabled && note.isNotBlank(), onClick = send) {
                    Text(if (retry) "重试原沟通" else "发送沟通消息")
                }
            }
            PetText("", row.field("selectionBlock"))
            if (row.optBoolean("canDecline") || row.optBoolean("canSelect")) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (row.optBoolean("canDecline")) {
                        OutlinedButton(enabled = enabled, onClick = decline) { Text("拒绝申请") }
                    }
                    if (row.optBoolean("canSelect")) {
                        Button(enabled = enabled, onClick = select) { Text("同意照护申请") }
                    }
                }
            }
        }
    }
}

@Composable
private fun Visit(api: AccountApi, data: JSONObject, id: Long, refresh: Int, enabled: Boolean,
    onExpired: () -> Unit, action: (PetAction) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("照护清单与回执", style = MaterialTheme.typography.titleMedium)
        data.rows("checklist").forEach {
            Text(it.field("label") + if (it.isNull("doneAt")) " · 待完成" else " · 已完成 " + petTime(it.field("doneAt")))
        }
        val arrival = data.rows("history").lastOrNull { it.field("note").contains("登记到达") }
        arrival?.let { PetText("到达登记", petTime(it.field("at"))) }
        PetText("离开回执", data.field("receipt"))
        if (data.optBoolean("hasPhoto")) ReceiptPhoto(api, id, refresh, onExpired)
        val keys = data.getJSONObject("keyProgress")
        if (data.rows("keys").isNotEmpty() || keys.optBoolean("canReceive") || keys.optBoolean("canReturn")) {
            Text("实体钥匙交接", style = MaterialTheme.typography.titleMedium)
            data.rows("keys").forEach { Text(it.field("name") + " · " + it.field("label") + " · " + petTime(it.field("at"))) }
            if (keys.optBoolean("pending")) Text("钥匙交接待核对，双方确认归还后可验收。")
            if (keys.optBoolean("canReceive")) OutlinedButton(enabled = enabled,
                onClick = { action(PetAction("确认领取钥匙", "/keys/RECEIVE")) }) { Text("确认领取钥匙") }
            if (keys.optBoolean("canReturn")) OutlinedButton(enabled = enabled,
                onClick = { action(PetAction("确认归还钥匙", "/keys/RETURN")) }) { Text("确认归还钥匙") }
        }
        if (data.optBoolean("canVerify")) Button(enabled = enabled,
            onClick = { action(PetAction("验收照护", "/verify", "验收说明")) }) { Text("验收照护") }
    }
}

@Composable
private fun ReceiptPhoto(api: AccountApi, id: Long, refresh: Int, onExpired: () -> Unit) {
    var bitmap by remember(id) { mutableStateOf<Bitmap?>(null) }
    var failed by remember(id) { mutableStateOf(false) }
    LaunchedEffect(id, refresh) {
        bitmap = null
        failed = false
        try {
            bitmap = api.petPhoto(id)
            failed = bitmap == null
        } catch (failure: CancellationException) {
            throw failure
        } catch (failure: Exception) {
            failed = true
            if (failure is ApiError && failure.code == "SESSION_EXPIRED") onExpired()
        }
    }
    Text("照护照片")
    bitmap?.let { Image(it.asImageBitmap(), "照护回执照片", Modifier.fillMaxWidth().heightIn(max = 230.dp),
        contentScale = ContentScale.Fit) }
    if (failed) Text("照片暂时不可用，请刷新。")
}

@Composable
private fun Changes(api: AccountApi, taskId: Long, data: JSONObject, start: PortalDateTimeInput,
    end: PortalDateTimeInput, reason: String, enabled: Boolean, startChanged: (PortalDateTimeInput) -> Unit,
    endChanged: (PortalDateTimeInput) -> Unit, reasonChanged: (String) -> Unit,
    propose: () -> Unit, action: (PetAction) -> Unit, onExpired: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("单次照护改约", style = MaterialTheme.typography.titleMedium)
        if (data.optBoolean("canPropose")) {
            PortalDateTimeChoice("新到访开始", start, enabled, startChanged)
            PortalDateTimeChoice("新窗口结束", end, enabled, endChanged)
            val startsAt = start.timestamp()
            val endsAt = end.timestamp()
            val validInterval = startsAt != null && endsAt != null && endsAt.isAfter(startsAt)
            if (startsAt != null && endsAt != null && !validInterval) {
                Text("结束时间须晚于开始时间。", color = MaterialTheme.colorScheme.error)
            }
            Field("改约原因", reason, reasonChanged, enabled, 300, multiline = true)
            Button(enabled = enabled && validInterval && reason.isNotBlank(), onClick = propose) { Text("提出单次改约") }
        }
        val rows = data.rows("changes")
        if (rows.isEmpty() && !data.optBoolean("canPropose")) Text("暂无可办理的改约。")
        rows.forEach { row ->
            val id = row.getLong("id")
            OutlinedCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("改约 #$id · " + row.field("status"))
                    Text("原约定 · " + petTime(row.field("oldStart")) + " 至 " + petTime(row.field("oldEnd")))
                    Text("拟议时段 · " + petTime(row.field("start")) + " 至 " + petTime(row.field("end")))
                    Text(row.field("proposer") + " · " + row.field("reason"))
                    PetText(row.field("responder"), row.field("note"))
                    val path = "/reschedule/$id"
                    if (row.optBoolean("canDecide")) {
                        Button(enabled = enabled, onClick = { action(PetAction("确认新时段", path, "处理说明", "ACCEPTED")) }) { Text("确认新时段") }
                        OutlinedButton(enabled = enabled, onClick = { action(PetAction("拒绝改约", path, "处理说明", "REJECTED")) }) { Text("拒绝改约") }
                    }
                    if (row.optBoolean("canWithdraw")) {
                        OutlinedButton(enabled = enabled, onClick = { action(PetAction("撤回改约", path, "处理说明", "WITHDRAWN")) }) { Text("撤回改约") }
                    }
                }
            }
        }
        Text("办理历史", style = MaterialTheme.typography.titleMedium)
        data.rows("history").forEach { Entry(it) }
        PetExtraSection(api, taskId, isResident = true, onExpired = onExpired)
    }
}

@Composable
private fun Entry(row: JSONObject) {
    Text(row.field("name") + " · " + petTime(row.field("at")), style = MaterialTheme.typography.bodySmall)
    Text(row.field("note"))
}

@Composable
private fun PetText(label: String, value: String) {
    if (value.isNotBlank()) Text(if (label.isEmpty()) value else "$label · $value")
}

@Composable
private fun Field(label: String, value: String, change: (String) -> Unit, enabled: Boolean,
    max: Int, keyboard: KeyboardType = KeyboardType.Text, multiline: Boolean = false) {
    OutlinedTextField(value, { if (it.length <= max) change(it) }, Modifier.fillMaxWidth(),
        label = { Text(label) }, enabled = enabled, singleLine = !multiline, minLines = if (multiline) 2 else 1,
        keyboardOptions = KeyboardOptions(keyboardType = keyboard))
}
