package com.community.portal.android

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth

private enum class BillPage { List, Detail, Pay, Issue, Links, LinkDetail, LinkForm }

private data class BillFilter(
    val kind: String = "", val account: String = "", val month: String = "", val state: String = "",
) {
    fun path(page: Int): String = listOf(
        "kind" to kind, "accountId" to account, "month" to month, "status" to state, "page" to page.toString(),
    ).filter { it.second.isNotBlank() }.joinToString("&", "/bills?") { it.first + "=" + it.second }
}

@Composable
internal fun BillScreen(api: AccountApi, onBack: () -> Unit, onExpired: () -> Unit, initialLinks: Boolean = false,
    initialBillId: Long? = null, initialIssueId: Long? = null, returnToIncidentId: Long? = null,
    initialLinkId: Long? = null) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val pages = remember {
        mutableStateListOf(when {
            initialLinkId != null -> BillPage.LinkDetail
            initialBillId != null -> BillPage.Detail
            initialLinks -> BillPage.Links
            else -> BillPage.List
        })
    }
    val page = pages.last()
    val listScroll = rememberScrollState()
    var options by remember { mutableStateOf<JSONObject?>(null) }
    var data by remember { mutableStateOf<JSONObject?>(null) }
    var links by remember { mutableStateOf<JSONObject?>(null) }
    var link by remember { mutableStateOf<JSONObject?>(null) }
    var detail by remember { mutableStateOf<JSONObject?>(null) }
    var id by remember { mutableLongStateOf(initialBillId ?: 0L) }
    var linkId by remember { mutableLongStateOf(initialLinkId ?: 0L) }
    var listPage by remember { mutableIntStateOf(1) }
    var refresh by remember { mutableIntStateOf(0) }
    var filter by remember { mutableStateOf(BillFilter()) }
    var applied by remember { mutableStateOf(BillFilter()) }
    var showFilters by remember { mutableStateOf(false) }
    var working by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf("") }
    var done by remember { mutableStateOf("") }
    var version by remember { mutableIntStateOf(0) }
    var previousFeedback by remember { mutableLongStateOf(0) }
    var stale by remember { mutableStateOf(false) }
    var paidDate by remember { mutableStateOf("") }
    var paidTime by remember { mutableStateOf("") }
    var amount by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    var picture by remember { mutableStateOf<RepairPicture?>(null) }
    var picking by remember { mutableStateOf(false) }
    var shownReceipt by remember { mutableStateOf<Bitmap?>(null) }
    var household by remember { mutableStateOf("") }
    var kind by remember { mutableStateOf("") }
    var number by remember { mutableStateOf("") }
    var address by remember { mutableStateOf("") }
    var linkNote by remember { mutableStateOf("") }
    var previousLink by remember { mutableStateOf<Long?>(null) }
    var incidentId by remember { mutableLongStateOf(0L) }
    val detailScroll = key(id) { rememberScrollState() }
    val historyState = rememberSaveableStateHolder()
    val busy = loading || working || picking

    if (incidentId > 0L) {
        val returnToBill: () -> Unit = { incidentId = 0L; refresh++ }
        IncidentScreen(api, returnToBill, onExpired, initialIncidentId = incidentId, onOpenSourceBill = returnToBill)
        return
    }

    fun error(problem: Exception, uncertain: Boolean = false): String {
        if (problem is CancellationException) throw problem
        if (problem is ApiError) {
            if (problem.code == "SESSION_EXPIRED") onExpired()
            return problem.message.orEmpty()
        }
        return if (uncertain) "无法确认提交结果。请先刷新记录再重试。"
        else "暂时无法连接，请重试。"
    }

    fun visit(next: BillPage) {
        failure = ""
        done = ""
        pages.add(next)
    }

    fun back() {
        if (working || picking) return
        if (pages.size == 1) onBack() else {
            pages.removeAt(pages.lastIndex)
            failure = ""
            done = ""
        }
    }

    fun perform(action: suspend () -> Unit) {
        if (busy) return
        failure = ""
        done = ""
        working = true
        scope.launch {
            try {
                action()
            } catch (problem: Exception) {
                failure = error(problem, page in listOf(BillPage.Pay, BillPage.Issue, BillPage.LinkForm))
                if (problem is ApiError && problem.status in listOf(403, 404) &&
                    page in listOf(BillPage.Pay, BillPage.Issue, BillPage.Detail)) {
                    detail = null
                    shownReceipt = null
                }
                if (problem is ApiError && problem.status == 409 &&
                    page in listOf(BillPage.Pay, BillPage.Issue)) {
                    stale = true
                }
            } finally {
                working = false
            }
        }
    }

    fun beginFeedback(payment: Boolean) {
        val loaded = detail ?: return
        val bill = loaded.getJSONObject("current").getJSONObject("bill")
        version = bill.getInt("versionNo")
        previousFeedback = loaded.getLong("previousFeedback")
        val timestamp = LocalDateTime.parse(loaded.getString("localTime"))
        paidDate = timestamp.toLocalDate().toString()
        paidTime = timestamp.toLocalTime().toString()
        amount = bill.money("amountDue")
        note = ""
        stale = false
        picture = null
        visit(if (payment) BillPage.Pay else BillPage.Issue)
    }

    fun beginLink(original: JSONObject? = null) {
        val homes = links?.getJSONArray("households")?.entries().orEmpty()
        household = original?.field("householdId") ?: homes.singleOrNull()?.field("id").orEmpty()
        kind = original?.field("kind").orEmpty()
        number = original?.field("accountNumber").orEmpty()
        address = original?.field("address").orEmpty()
        linkNote = original?.field("note").orEmpty()
        previousLink = original?.getLong("id")
        visit(BillPage.LinkForm)
    }

    BackHandler { back() }
    LaunchedEffect(page, listPage, applied, refresh) {
        if (page in listOf(BillPage.Pay, BillPage.Issue, BillPage.LinkForm)) return@LaunchedEffect
        loading = true
        try {
            when (page) {
                BillPage.List -> {
                    options = api.get("/bills/options")
                    data = api.get(applied.path(listPage))
                }
                BillPage.Detail -> detail = api.get("/bills/$id")
                BillPage.Links -> links = api.get("/bills/link-requests")
                BillPage.LinkDetail -> link = api.get("/bills/link-requests/$linkId")
                else -> Unit
            }
        } catch (problem: Exception) {
            failure = error(problem)
            if (problem is ApiError && problem.status in listOf(403, 404)) {
                when (page) {
                    BillPage.List -> data = null
                    BillPage.Detail -> detail = null
                    BillPage.Links -> links = null
                    BillPage.LinkDetail -> link = null
                    else -> Unit
                }
            }
        } finally {
            loading = false
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            picking = true
            failure = ""
            scope.launch {
                try {
                    picture = loadPicture(context, uri)
                } catch (problem: Exception) {
                    if (problem is CancellationException) throw problem
                    failure = if (problem is java.io.IOException) problem.message.orEmpty() else "无法读取选中的凭证。"
                } finally {
                    picking = false
                }
            }
        }
    }

    val billTitle = when (page) {
        BillPage.List -> "水电账单"
        BillPage.Detail -> "账单详情"
        BillPage.Pay -> "提交缴费反馈"
        BillPage.Issue -> "反馈账单问题"
        BillPage.Links -> "户号关联"
        BillPage.LinkDetail -> "关联详情"
        BillPage.LinkForm -> "申请关联户号"
    }
    val billBack = when {
        page == BillPage.Detail && initialBillId != null -> "返回"
        page == BillPage.List -> "工作台"
        else -> "返回"
    }
    Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().imePadding()) {
            PortalTopBar(
                title = billTitle,
                backLabel = billBack,
                onBack = ::back,
                busy = busy,
                actionLabel = if (page !in listOf(BillPage.Pay, BillPage.Issue, BillPage.LinkForm)) "刷新" else null,
                onAction = if (page !in listOf(BillPage.Pay, BillPage.Issue, BillPage.LinkForm)) {
                    { failure = ""; refresh++ }
                } else null,
            )
            val isRootTab = page == BillPage.List || page == BillPage.Links
            val pageKey = if (isRootTab) "ROOT_TABS" else page.name
            PortalPageTransition(pageKey, modifier = Modifier.weight(1f), forward = !isRootTab) { activeKey ->
                if (activeKey == "ROOT_TABS") {
                    Column(Modifier.fillMaxSize()) {
                        if (!initialLinks && initialBillId == null) {
                            PortalSegmentedTabs(
                                options = listOf(BillPage.List to "水电账单", BillPage.Links to "户号关联"),
                                selected = page,
                                onSelect = { next ->
                                    if (next != page) {
                                        failure = ""
                                        pages[pages.lastIndex] = next
                                    }
                                },
                                enabled = !busy,
                                modifier = Modifier
                                    .padding(horizontal = 16.dp)
                                    .padding(top = 14.dp, bottom = 2.dp),
                            )
                        }
                        PortalTabContent(page, modifier = Modifier.weight(1f).fillMaxWidth()) { activeTab ->
                            val tabScroll = if (activeTab == BillPage.List) listScroll else rememberScrollState()
                            Column(
                                Modifier.fillMaxSize()
                                    .verticalScroll(tabScroll)
                                    .padding(horizontal = 16.dp, vertical = 12.dp)
                                    .navigationBarsPadding(),
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                if (failure.isNotBlank()) PortalBanner(failure, isError = true)
                                if (done.isNotBlank()) PortalBanner(done, isError = false)
                                if (activeTab == BillPage.List) {
                                    options?.let { opts ->
                                        val activeCount = listOf(applied.kind, applied.account, applied.month, applied.state).count { it.isNotBlank() }
                                        PortalCard {
                                            Row(
                                                Modifier
                                                    .fillMaxWidth()
                                                    .clip(RoundedCornerShape(8.dp))
                                                    .clickable(enabled = !busy) { showFilters = !showFilters }
                                                    .padding(vertical = 2.dp),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically,
                                            ) {
                                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                                    Text("筛选条件", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                                    if (activeCount > 0) StatusPill("已选 $activeCount 项", PortalTone.Primary)
                                                }
                                                Text(
                                                    if (showFilters) "收起" else "展开",
                                                    style = MaterialTheme.typography.labelLarge,
                                                    color = MaterialTheme.colorScheme.primary,
                                                )
                                            }
                                            PortalExpandable(showFilters) {
                                                Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                                    ChoiceMenu("账单类型", filter.kind, listOf("" to "全部") + opts.options("kinds"), !busy) {
                                                        filter = filter.copy(kind = it, account = "")
                                                    }
                                                    val accounts = opts.getJSONArray("accounts").entries()
                                                        .filter { filter.kind.isBlank() || it.field("kind") == filter.kind }
                                                        .map { it.field("id") to it.field("accountNumber") }
                                                    ChoiceMenu("户号", filter.account, listOf("" to "全部") + accounts, !busy) {
                                                        filter = filter.copy(account = it)
                                                    }
                                                    PortalMonthChoice("账期月份", filter.month, !busy, clearable = true) { filter = filter.copy(month = it) }
                                                    ChoiceMenu("状态", filter.state, listOf("" to "全部") + opts.options("statuses"), !busy) {
                                                        filter = filter.copy(state = it)
                                                    }
                                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                        Button(
                                                            onClick = {
                                                                val month = filter.month.trim()
                                                                if (month.isNotEmpty() && runCatching { YearMonth.parse(month) }.isFailure) {
                                                                    failure = "请选择有效的账期月份。"
                                                                } else {
                                                                    failure = ""
                                                                    val next = filter.copy(month = month)
                                                                    if (next != applied || listPage != 1) data = null
                                                                    applied = next
                                                                    listPage = 1
                                                                    showFilters = false
                                                                    refresh++
                                                                }
                                                            },
                                                            enabled = !busy,
                                                            modifier = Modifier.weight(1f),
                                                            shape = RoundedCornerShape(10.dp),
                                                        ) { Text("筛选账单") }
                                                        OutlinedButton(
                                                            onClick = {
                                                                filter = BillFilter(); applied = filter; listPage = 1; failure = ""; showFilters = false; refresh++
                                                            },
                                                            enabled = !busy,
                                                            modifier = Modifier.weight(1f),
                                                            shape = RoundedCornerShape(10.dp),
                                                        ) { Text("清除筛选") }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                    Text("请在原有渠道缴费，以下账单供核对使用", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    val rows = data?.optJSONArray("entries")?.entries().orEmpty()
                                    PortalFadeContent(applied to listPage) { _ ->
                                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                            if (data != null && rows.isEmpty()) PortalEmptyCard("暂无符合条件的账单。")
                                            rows.forEach { row ->
                                                val bill = row.getJSONObject("bill")
                                                PortalCard(onClick = { id = bill.getLong("id"); detail = null; visit(BillPage.Detail) }) {
                                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                                        Text("账单 #" + bill.field("id") + " · " + row.field("kindLabel"),
                                                            style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f).padding(end = 8.dp))
                                                        StatusPill(row.field("statusLabel"), statusTone(row.field("statusLabel")))
                                                    }
                                                    PortalInfoRow("户号", bill.field("accountNumber"))
                                                    PortalInfoRow("应缴金额", "¥" + bill.money("amountDue"))
                                                    Text(bill.field("periodStart") + " 至 " + bill.field("periodEnd"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                                    if (row.optBoolean("overdue")) StatusPill("已过截止日期 · 待确认", PortalTone.Danger)
                                                }
                                            }
                                        }
                                    }
                                    if ((data?.optInt("lastPage") ?: 0) > 1) {
                                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                            TextButton(enabled = !busy && listPage > 1, onClick = { listPage-- }) { Text("上一页") }
                                            Text("$listPage / ${data?.optInt("lastPage") ?: 1}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                            TextButton(enabled = !busy && listPage < (data?.optInt("lastPage") ?: 0),
                                                onClick = { listPage++ }) { Text("下一页") }
                                        }
                                    }
                                } else {
                                    links?.let { overview ->
                                        if (overview.getJSONArray("households").length() > 0) {
                                            Button(
                                                onClick = { beginLink() },
                                                modifier = Modifier.fillMaxWidth().height(46.dp),
                                                shape = RoundedCornerShape(12.dp),
                                            ) { Text("＋ 申请关联水电户号") }
                                        } else {
                                            Text("仅家庭负责人可申请关联水电户号。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                        val entries = overview.getJSONArray("entries").entries()
                                        if (entries.isEmpty()) {
                                            PortalEmptyCard("暂无水电户号关联申请记录。")
                                        } else {
                                            entries.forEach { entry ->
                                                PortalCard(onClick = {
                                                    linkId = entry.getLong("id"); link = null; visit(BillPage.LinkDetail)
                                                }) {
                                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                                        Text(
                                                            "申请 #" + entry.field("id") + " · " + entry.field("accountNumber"),
                                                            style = MaterialTheme.typography.titleMedium,
                                                            modifier = Modifier.weight(1f).padding(end = 8.dp),
                                                        )
                                                        StatusPill(entry.field("statusLabel"), statusTone(entry.field("statusLabel")))
                                                    }
                                                    PortalInfoRow("户号类型", entry.field("kindLabel"))
                                                    PortalInfoRow("提交时间", billTime(entry.field("submittedAt")))
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                } else {
                    val scroll = if (activeKey == BillPage.Detail.name) detailScroll else rememberScrollState()
                    Column(
                        Modifier.fillMaxSize()
                            .verticalScroll(scroll)
                            .padding(horizontal = 16.dp, vertical = 14.dp)
                            .navigationBarsPadding(),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        if (failure.isNotBlank()) PortalBanner(failure, isError = true)
                        if (done.isNotBlank()) PortalBanner(done, isError = false)
                        when (activeKey) {
                        BillPage.Detail.name -> detail?.let { current ->
                        historyState.SaveableStateProvider(id) {
                            BillDetail(current, !busy, { beginFeedback(true) }, { beginFeedback(false) },
                                initialIssueId, { target ->
                                    if (target == returnToIncidentId) onBack() else incidentId = target
                                }) { feedback ->
                                perform {
                                    shownReceipt = api.billReceipt(id, feedback)
                                    if (shownReceipt == null) failure = "无法显示凭证图片。"
                                }
                            }
                        }
                    }
                    BillPage.Pay.name, BillPage.Issue.name -> {
                        val payment = activeKey == BillPage.Pay.name
                        PortalCard {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Text(if (payment) "缴费反馈" else "反馈账单信息有误", style = MaterialTheme.typography.titleLarge)
                                StatusPill("账单 #$id · v$version", PortalTone.Neutral)
                            }
                            if (payment) {
                                PortalDateChoice("原渠道缴费日期", paidDate, !busy) { paidDate = it }
                                PortalTimeChoice("原渠道缴费时间", paidTime, !busy) { paidTime = it }
                                BillField("实际缴费金额", amount, { amount = it }, !busy, keyboard = KeyboardType.Decimal)
                                OutlinedButton(
                                    enabled = !busy,
                                    modifier = Modifier.fillMaxWidth(),
                                    onClick = {
                                        picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                                    },
                                ) { Text(if (picture == null) "选择缴费凭证（可选）" else "更换缴费凭证") }
                                Text("JPG 或 PNG，最大 5 MB。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                picture?.let {
                                    Image(it.preview.asImageBitmap(), "缴费凭证预览", Modifier.fillMaxWidth().heightIn(max = 210.dp).clip(RoundedCornerShape(10.dp)))
                                    TextButton(enabled = !busy, onClick = { picture = null }) { Text("移除凭证") }
                                }
                            }
                            BillField(if (payment) "缴费说明（可选）" else "问题说明", note, { note = it }, !busy, multiline = true)
                            if (stale) {
                                OutlinedButton(
                                    enabled = !busy,
                                    modifier = Modifier.fillMaxWidth(),
                                    onClick = {
                                        perform {
                                            val latest = api.get("/bills/$id")
                                            detail = latest
                                            val b = latest.getJSONObject("current").getJSONObject("bill")
                                            version = b.getInt("versionNo")
                                            previousFeedback = latest.getLong("previousFeedback")
                                            stale = !(if (payment) latest.optBoolean("canPay") else latest.optBoolean("canFeedback"))
                                            done = "当前第 $version 版，应缴 ¥" + b.money("amountDue") + "。请核对之后再提交。"
                                            if (stale) failure = "当前账单暂不能继续提交，请返回详情查看。"
                                        }
                                    },
                                ) { Text("查看并重新核对当前账单") }
                            }
                            Button(
                                enabled = !busy && !stale && detail != null,
                                modifier = Modifier.fillMaxWidth().height(46.dp),
                                shape = RoundedCornerShape(12.dp),
                                onClick = {
                                    val timestamp = if (payment) runCatching {
                                        LocalDate.parse(paidDate.trim()).atTime(java.time.LocalTime.parse(paidTime.trim())).toString()
                                    }.getOrNull() else null
                                    if (payment && timestamp == null) failure = "请按提示填写缴费日期和时间。"
                                    else perform {
                                        if (payment) api.submitBillPayment(id, mapOf(
                                            "version" to version.toString(), "previousFeedback" to previousFeedback.toString(),
                                            "paidAt" to requireNotNull(timestamp), "amount" to amount.trim(), "note" to note,
                                        ), picture?.bytes)
                                        else api.send("/bills/$id/issues", "POST", JSONObject().put("version", version).put("note", note))
                                        pages.removeAt(pages.lastIndex)
                                        done = if (payment) "缴费反馈已提交，等待社区核对。" else "账单问题说明已提交。"
                                        detail = null
                                        picture = null
                                    }
                                },
                            ) { Text(if (payment) "提交缴费反馈" else "提交问题说明") }
                        }
                    }
                    BillPage.LinkDetail.name -> link?.let { entry ->
                        PortalCard {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Text("关联申请 #" + entry.field("id"), style = MaterialTheme.typography.titleLarge)
                                StatusPill(entry.field("statusLabel"), statusTone(entry.field("statusLabel")))
                            }
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                            PortalInfoRow("户号类型", entry.field("kindLabel"))
                            PortalInfoRow("水电户号", entry.field("accountNumber"))
                            PortalInfoRow("所属家庭", entry.field("householdName"))
                            PortalInfoRow("服务地址", entry.field("address"))
                            PortalInfoRow("提交时间", billTime(entry.field("submittedAt")))
                            if (entry.field("note").isNotBlank()) PortalInfoRow("申请说明", entry.field("note"))
                            if (entry.field("reviewedAt").isNotBlank()) {
                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                PortalInfoRow("审核人", entry.field("reviewer"))
                                PortalInfoRow("审核时间", billTime(entry.field("reviewedAt")))
                                if (entry.field("reviewNote").isNotBlank()) PortalInfoRow("审核意见", entry.field("reviewNote"))
                            }
                            if (entry.field("status") == "PENDING") {
                                Text("社区审核通过后，户号关联才生效。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            if (entry.field("status") == "REJECTED" && !entry.optBoolean("revised") &&
                                links?.getJSONArray("households")?.entries().orEmpty().any { it.field("id") == entry.field("householdId") }) {
                                OutlinedButton(
                                    onClick = { beginLink(entry) },
                                    modifier = Modifier.fillMaxWidth(),
                                ) { Text("修改后重新申请") }
                            }
                        }
                    }
                    BillPage.LinkForm.name -> {
                        PortalCard {
                            Text("申请关联水电户号", style = MaterialTheme.typography.titleMedium)
                            val homes = links?.getJSONArray("households")?.entries().orEmpty().map { it.field("id") to it.field("name") }
                            ChoiceMenu("家庭", household, homes, !busy && previousLink == null) { household = it }
                            ChoiceMenu("户号类型", kind, listOf("WATER" to "水费", "ELECTRICITY" to "电费"), !busy) { kind = it }
                            BillField("水电户号", number, { number = it }, !busy)
                            BillField("服务地址", address, { address = it }, !busy)
                            BillField("申请说明（可选）", linkNote, { linkNote = it }, !busy, multiline = true)
                            Button(
                                enabled = !busy,
                                modifier = Modifier.fillMaxWidth().height(46.dp),
                                shape = RoundedCornerShape(12.dp),
                                onClick = {
                                    perform {
                                        val result = api.send("/bills/link-requests", "POST", JSONObject()
                                            .put("household", household.toLongOrNull()).put("kind", kind.ifBlank { null })
                                            .put("number", number).put("address", address).put("note", linkNote).put("previous", previousLink))
                                        linkId = result.getLong("id")
                                        link = null
                                        pages.removeAt(pages.lastIndex)
                                        if (pages.last() != BillPage.LinkDetail) visit(BillPage.LinkDetail) else refresh++
                                        done = "关联申请已提交。"
                                    }
                                },
                            ) { Text("提交关联申请") }
                        }
                    }
                    }
                }
            }
        }
    }
    }
    shownReceipt?.let { image -> BillReceiptDialog(image) { shownReceipt = null } }
}

@Composable
internal fun BillReceiptDialog(image: Bitmap, close: () -> Unit) {
    AlertDialog(onDismissRequest = close, title = { Text("缴费凭证") },
        text = { Image(image.asImageBitmap(), "已上传的缴费凭证", Modifier.fillMaxWidth().heightIn(max = 380.dp)) },
        confirmButton = { TextButton(onClick = close) { Text("关闭") } })
}

@Composable
private fun BillDetail(detail: JSONObject, enabled: Boolean, pay: () -> Unit, issue: () -> Unit,
    sourceIssueId: Long?, openIncident: (Long) -> Unit, receipt: (Long) -> Unit) {
    val current = detail.getJSONObject("current")
    val bill = current.getJSONObject("bill")
    val versionNo = bill.getInt("versionNo")
    BillCard {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("账单 #" + bill.field("id") + " · " + current.field("kindLabel"), style = MaterialTheme.typography.titleLarge)
            StatusPill(current.field("statusLabel"), statusTone(current.field("statusLabel")))
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("第 $versionNo 版", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("¥" + bill.money("amountDue"), style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.primary)
        }
        if (current.optBoolean("overdue")) StatusPill("已过截止日期 · 缴费情况待确认", PortalTone.Danger)
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        PortalInfoRow("户号", bill.field("accountNumber"))
        PortalInfoRow("服务地址", bill.field("address"))
        PortalInfoRow("账期", bill.field("periodStart") + " 至 " + bill.field("periodEnd"))
        PortalInfoRow("截止日期", bill.field("dueDate").ifBlank { "未提供" })
        PortalInfoRow("状态更新", billTime(bill.field("updatedAt")).ifBlank { "未提供" })
    }
    Text("请在原有渠道缴费。社区工作人员依据资料登记核对结论。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    if (detail.optBoolean("canPay") || detail.optBoolean("canFeedback")) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (detail.optBoolean("canPay")) Button(onClick = pay, enabled = enabled, modifier = Modifier.weight(1f)) {
                Text(if (bill.field("status") == "RETURNED") "补充缴费反馈" else "我已缴费")
            }
            if (detail.optBoolean("canFeedback")) OutlinedButton(onClick = issue, enabled = enabled, modifier = Modifier.weight(1f)) {
                Text("反馈信息有误")
            }
        }
    } else {
        Text("当前账号仅可查看此账单。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    BillHistory(bill.getLong("id"), versionNo, detail.getJSONArray("history").entries(), enabled, receipt,
        openIncident = openIncident, sourceIssueId = sourceIssueId)
}

@Composable
internal fun BillHistory(billId: Long, versionNo: Int, versions: List<JSONObject>, enabled: Boolean,
    receipt: (Long) -> Unit, openIncident: (Long) -> Unit, transferIssue: ((Long) -> Unit)? = null,
    sourceIssueId: Long? = null) {
    BillTitle("账单时间线")
    versions.forEach { history ->
        val version = history.getJSONObject("version")
        val number = version.getInt("versionNo")
        val issues = history.getJSONArray("issues").entries()
        val containsSource = sourceIssueId != null && issues.any { it.getLong("id") == sourceIssueId }
        var expanded by rememberSaveable(billId, number, sourceIssueId) {
            mutableStateOf(containsSource || number == versionNo)
        }
        BillCard {
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .clickable { expanded = !expanded }
                    .padding(vertical = 2.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("第 $number 版 · ¥${version.money("amountDue")}", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(if (expanded) "收起" else "展开", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            }
            PortalExpandable(expanded) {
                Column(Modifier.padding(top = 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    PortalInfoRow("截止日期", version.field("dueDate").ifBlank { "未提供" })
                    PortalInfoRow("资料来源", version.field("source"))
                    PortalInfoRow("录入人", "${version.field("recorder")}（${billTime(version.field("recordedAt"))}）")
                    if (version.field("correctionReason").isNotBlank()) PortalInfoRow("更正原因", version.field("correctionReason"))
                    val feedback = history.getJSONArray("feedback").entries()
                    if (feedback.isEmpty()) {
                        Text("本版暂无缴费反馈。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    feedback.forEach { p ->
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        val decision = p.field("decision").ifBlank { if (number == versionNo) "待核对" else "更正前归档" }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("缴费反馈 #" + p.field("id") + " · ¥" + p.money("amount"), style = MaterialTheme.typography.titleSmall)
                            StatusPill(decision, statusTone(decision))
                        }
                        PortalInfoRow("提交人", "${p.field("submitter")}（${billTime(p.field("submittedAt"))}）")
                        PortalInfoRow("原渠道缴费", billTime(p.field("paidAt")))
                        if (p.field("note").isNotBlank()) PortalInfoRow("缴费说明", p.field("note"))
                        if (p.field("basis").isNotBlank()) PortalInfoRow("核对依据", p.field("basis"))
                        if (p.field("reviewer").isNotBlank()) PortalInfoRow("核对人", "${p.field("reviewer")}（${billTime(p.field("reviewedAt"))}）")
                        if (p.optBoolean("hasReceipt")) {
                            TextButton(onClick = { receipt(p.getLong("id")) }, enabled = enabled, contentPadding = PaddingValues(0.dp)) {
                                Text("查看缴费凭证 #" + p.field("id"))
                            }
                        }
                    }
                    issues.forEach { item ->
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        BillIssueDetails(item, number, enabled, item.getLong("id") == sourceIssueId,
                            openIncident, transferIssue)
                    }
                }
            }
        }
    }
}

@Composable
private fun BillIssueDetails(item: JSONObject, version: Int, enabled: Boolean, source: Boolean,
    openIncident: (Long) -> Unit, transferIssue: ((Long) -> Unit)?) {
    val issueId = item.getLong("id")
    val requester = remember(issueId) { BringIntoViewRequester() }
    if (source) LaunchedEffect(issueId) {
        withFrameNanos { }
        requester.bringIntoView()
    }
    val resolution = item.optJSONObject("resolution")
    val incidentId = resolution?.optLong("id") ?: item.optLong("incidentId", 0L)
    Column(Modifier.fillMaxWidth().bringIntoViewRequester(requester),
        verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("信息反馈 #$issueId · 账单第 $version 版", style = MaterialTheme.typography.titleSmall)
        PortalInfoRow("反馈人", "${item.field("reporter")}（${billTime(item.field("reportedAt"))}）")
        Text(item.field("note"), style = MaterialTheme.typography.bodyMedium)
        when {
            incidentId > 0L -> {
                if (resolution != null) {
                    PortalInfoRow("处理状态", resolution.field("status"))
                    if (resolution.field("result").isNotBlank()) Text(resolution.field("result"))
                }
                OutlinedButton(enabled = enabled, onClick = { openIncident(incidentId) }) {
                    Text("查看处理 #$incidentId")
                }
            }
            transferIssue != null -> OutlinedButton(enabled = enabled, onClick = { transferIssue(issueId) }) {
                Text("将反馈转入异常中心")
            }
            else -> Text("暂无可查看的社区处理结果。")
        }
    }
}

@Composable
private fun BillTitle(text: String) = Text(text, style = MaterialTheme.typography.headlineSmall)

@Composable
private fun BillCard(content: @Composable ColumnScope.() -> Unit) {
    PortalCard(content = content)
}

@Composable
internal fun BillField(label: String, value: String, change: (String) -> Unit, enabled: Boolean,
    multiline: Boolean = false, keyboard: KeyboardType = KeyboardType.Text) {
    OutlinedTextField(value, change, Modifier.fillMaxWidth(), enabled = enabled, label = { Text(label) },
        singleLine = !multiline, minLines = if (multiline) 2 else 1, keyboardOptions = KeyboardOptions(keyboardType = keyboard))
}

private fun JSONObject.options(key: String) = getJSONArray(key).entries().map { it.field("id") to it.field("label") }
private fun billTime(text: String) = text.replace('T', ' ').take(16)

internal fun JSONObject.money(key: String): String =
    field(key).toBigDecimalOrNull()?.setScale(2, java.math.RoundingMode.UNNECESSARY)?.toPlainString().orEmpty()
