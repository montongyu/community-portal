package com.community.portal.android

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

private enum class HomePage { List, Detail, Archive, Handoffs }

private sealed interface HomeForm {
    data object Create : HomeForm
    data object Invite : HomeForm
    data class Document(val item: JSONObject?) : HomeForm
    data object Grant : HomeForm
    data class Confirm(val text: String, val path: String, val data: JSONObject = JSONObject()) : HomeForm
    data class Complete(val id: Long) : HomeForm
}

@Composable
internal fun HouseholdScreen(api: AccountApi, onBack: () -> Unit, onExpired: () -> Unit) {
    val scope = rememberCoroutineScope()
    val stack = remember { mutableStateListOf(HomePage.List) }
    val page = stack.last()
    val listScroll = rememberScrollState()
    val detailScroll = rememberScrollState()
    var overview by remember { mutableStateOf<JSONObject?>(null) }
    var detail by remember { mutableStateOf<JSONObject?>(null) }
    var archive by remember { mutableStateOf<JSONObject?>(null) }
    var handoffs by remember { mutableStateOf<JSONObject?>(null) }
    var homeId by remember { mutableLongStateOf(0L) }
    var refresh by remember { mutableIntStateOf(0) }
    var fetching by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf("") }
    var info by remember { mutableStateOf("") }
    var form by remember { mutableStateOf<HomeForm?>(null) }
    var formError by remember { mutableStateOf("") }
    var showUtility by remember { mutableStateOf(false) }
    var blocking by remember { mutableStateOf<List<JSONObject>?>(null) }
    val busy = saving || fetching
    val prefix = "/households"
    val home = "$prefix/$homeId"

    fun error(e: Exception): String {
        if (e is CancellationException) throw e
        if (e is ApiError) {
            if (e.code == "SESSION_EXPIRED") onExpired()
            return e.message.orEmpty()
        }
        return "暂时无法确认操作结果，请刷新后重试。"
    }

    fun go(next: HomePage) {
        failure = ""
        info = ""
        stack.add(next)
    }

    fun start(id: Long) {
        if (id != homeId) detail = null
        homeId = id
        go(HomePage.Detail)
    }

    fun reset() {
        stack.clear()
        stack.add(HomePage.List)
        detail = null
        archive = null
        handoffs = null
        homeId = 0L
    }

    fun back() {
        if (saving) return
        if (form != null) {
            form = null
            formError = ""
        } else if (stack.size == 1) {
            onBack()
        } else {
            failure = ""
            info = ""
            stack.removeAt(stack.lastIndex)
        }
    }

    fun edit(next: HomeForm) {
        formError = ""
        form = next
    }

    fun perform(dialog: Boolean = false, task: suspend () -> Unit) {
        if (busy) return
        if (dialog) formError = "" else failure = ""
        saving = true
        scope.launch {
            try {
                task()
            } catch (e: Exception) {
                val message = error(e)
                if (dialog) formError = message else failure = message
                if (e is ApiError && e.status in listOf(403, 404, 409)) refresh++
            } finally {
                saving = false
            }
        }
    }

    fun post(path: String, data: JSONObject, message: String) = perform(true) {
        api.send(path, "POST", data)
        form = null
        info = message
        refresh++
    }

    fun openPath(path: String) {
        if (path == "/resident/households/$homeId/handoffs") go(HomePage.Handoffs)
        else runCatching { api.openFamilyBusiness(path) }.onFailure {
            failure = "无法打开网页，请从原服务入口查看。"
        }
    }

    LaunchedEffect(page, homeId, refresh, showUtility) {
        if (showUtility) return@LaunchedEffect
        fetching = true
        try {
            when (page) {
                HomePage.List -> overview = api.get(prefix)
                HomePage.Detail -> detail = api.get(home)
                HomePage.Archive -> {
                    archive = api.get("$home/archive")
                    blocking = null
                }
                HomePage.Handoffs -> handoffs = api.get("$home/handoffs")
            }
        } catch (e: Exception) {
            failure = error(e)
            if (e is ApiError && e.status in listOf(403, 404)) {
                when (page) {
                    HomePage.List -> overview = null
                    HomePage.Detail -> detail = null
                    HomePage.Archive -> archive = null
                    HomePage.Handoffs -> handoffs = null
                }
            }
        } finally {
            fetching = false
        }
    }

    if (showUtility) {
        BillScreen(api, onBack = { showUtility = false }, onExpired = onExpired, initialLinks = true)
        return
    }

    BackHandler { back() }
    val homeTitle = when (page) {
        HomePage.List -> "家庭档案与授权"
        HomePage.Detail -> "家庭详情"
        HomePage.Archive -> "归档家庭"
        HomePage.Handoffs -> "撤权交接"
    }
    Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().imePadding()) {
            PortalTopBar(
                title = homeTitle,
                backLabel = if (page == HomePage.List) "个人信息" else "返回",
                onBack = ::back,
                busy = busy,
                actionLabel = "刷新",
                onAction = { failure = ""; refresh++ },
            )
            PortalPageTransition(page, modifier = Modifier.weight(1f)) { activePage ->
                val scroll = when (activePage) {
                    HomePage.List -> listScroll
                    HomePage.Detail -> detailScroll
                    else -> rememberScrollState()
                }
                Column(
                    Modifier.fillMaxSize()
                        .verticalScroll(scroll)
                        .padding(horizontal = 16.dp, vertical = 14.dp)
                        .navigationBarsPadding(),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (failure.isNotBlank()) PortalBanner(failure, isError = true)
                    if (info.isNotBlank()) PortalBanner(info, isError = false)
                    when (activePage) {
                    HomePage.List -> {
                        overview?.let { view ->
                            val homes = view.rows("entries")
                            val assigned = view.optBoolean("assigned")
                            if (homes.isEmpty()) {
                                PortalEmptyCard(if (assigned) "家庭归属待核对，请联系社区。" else "尚无家庭，可新建或等待邀请。")
                            } else {
                                Text("我的家庭", style = MaterialTheme.typography.titleMedium)
                            }
                            if (homes.size > 1) PortalBanner("历史家庭归属存在冲突，请联系社区核对。", isError = true)
                            homes.forEach { entry ->
                                val isOwner = entry.optBoolean("owner")
                                PortalCard(onClick = { if (!busy) start(entry.getLong("id")) }) {
                                    Row(
                                        Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                                    ) {
                                        Text(entry.field("name"), style = MaterialTheme.typography.titleMedium)
                                        StatusPill(if (isOwner) "负责人" else "家庭成员", if (isOwner) PortalTone.Primary else PortalTone.Neutral)
                                    }
                                    Text("点击管理成员、档案与业务授权", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                            if (!assigned) Button(onClick = { edit(HomeForm.Create) }, enabled = !busy, modifier = Modifier.fillMaxWidth()) { Text("＋ 创建家庭") }
                            Text("家庭邀请", style = MaterialTheme.typography.titleMedium)
                            val incoming = view.rows("invitations")
                            if (incoming.isEmpty()) PortalEmptyCard("暂无待处理邀请。")
                            incoming.forEach { item -> HomeCard {
                                Text(item.field("householdName") + " · " + item.field("relationship"))
                                Text("邀请人 · " + item.field("inviterName"))
                                if (assigned) Text("您已有家庭归属，可以拒绝此邀请。")
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Button(enabled = !busy && !assigned, onClick = {
                                        perform {
                                            val result = api.send("$prefix/invitations/${item.getLong("id")}/respond",
                                                "POST", fields("decision" to "ACCEPTED"))
                                            start(result.getLong("id"))
                                            info = "已接受邀请。家庭业务权限可单独授予。"
                                        }
                                    }) { Text("接受邀请") }
                                    OutlinedButton(enabled = !busy, onClick = {
                                        perform {
                                            api.send("$prefix/invitations/${item.getLong("id")}/respond",
                                                "POST", fields("decision" to "DECLINED"))
                                            info = "已拒绝邀请。"
                                            refresh++
                                        }
                                    }) { Text("拒绝邀请") }
                                }
                            } }
                        }
                    }
                    HomePage.Detail -> detail?.let { view ->
                        val household = view.getJSONObject("home")
                        val owner = household.optBoolean("owner")
                        PortalCard {
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                            ) {
                                Text(household.field("name"), style = MaterialTheme.typography.titleLarge)
                                StatusPill(if (owner) "负责人" else "家庭成员", if (owner) PortalTone.Primary else PortalTone.Neutral)
                            }
                            PortalInfoRow("家庭负责人", household.field("ownerName"))
                            if (owner) {
                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedButton(onClick = { edit(HomeForm.Invite) }, enabled = !busy, modifier = Modifier.weight(1f)) { Text("邀请成员") }
                                    OutlinedButton(onClick = { edit(HomeForm.Document(null)) }, enabled = !busy, modifier = Modifier.weight(1f)) { Text("添加宠物") }
                                }
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedButton(onClick = { edit(HomeForm.Grant) }, enabled = !busy && view.rows("members").isNotEmpty(), modifier = Modifier.weight(1f)) { Text("授予权限") }
                                    OutlinedButton(onClick = { go(HomePage.Handoffs) }, enabled = !busy, modifier = Modifier.weight(1f)) { Text("撤权交接") }
                                }
                            }
                        }
                        HomeTitle("家庭成员")
                        view.rows("members").forEach { m -> HomeCard {
                            Text(m.field("displayName") + " · " + m.field("relationship"))
                            if (m.field("username").isNotBlank()) Text(m.field("username"))
                            if (owner) HomeButton("移除成员", !busy) {
                                perform {
                                    val path = "$home/members/${m.getLong("accountId")}/remove"
                                    val preview = api.get(path)
                                    edit(HomeForm.Confirm("确认移除 " + preview.field("displayName") +
                                        "？家庭业务授权会被撤销。", path, fields("membershipVersion" to preview.getLong("membershipVersion"))))
                                }
                            }
                        } }
                        if (owner && view.rows("outgoing").isNotEmpty()) {
                            HomeTitle("已发出的待处理邀请")
                            view.rows("outgoing").forEach { invite -> HomeCard {
                                Text(invite.field("displayName") + "（" + invite.field("username") + "） · " + invite.field("relationship"))
                                HomeButton("取消邀请", !busy) {
                                    edit(HomeForm.Confirm("取消这份邀请？", "$home/invitations/${invite.getLong("id")}/cancel"))
                                }
                            } }
                        }
                        HomeTitle("就餐与宠物档案")
                        if (view.rows("items").isEmpty()) Text("暂无可查看的档案。")
                        view.rows("items").forEach { row -> HomeCard {
                            val item = row.getJSONObject("item")
                            Text(item.field("name") + " · " + row.field("kindLabel"))
                            for ((k, title) in itemFields) {
                                if (k != "name" && item.field(k).isNotBlank()) Text(title + " · " + item.field(k))
                            }
                            if (row.optBoolean("editable")) HomeButton("编辑档案", !busy) { edit(HomeForm.Document(item)) }
                        } }
                        HomeTitle("关联水电户号")
                        if (view.rows("utilities").isEmpty()) Text("暂无可查看的户号。")
                        view.rows("utilities").forEach { u ->
                            Text((if (u.field("kind") == "WATER") "水费" else "电费") + " · " + u.field("accountNumber"))
                            Text(u.field("address"))
                        }
                        if (owner) HomeButton("户号关联申请与历史", !busy) { showUtility = true }
                        HomeTitle("业务授权")
                        if (view.rows("grants").isEmpty()) Text("暂无业务授权。家庭成员身份不自动授予业务权限。")
                        view.rows("grants").forEach { g -> HomeCard {
                            Text(g.field("grantee") + " · " + g.field("target"))
                            Text(g.field("area") + " · " + g.field("action"))
                            val revoked = g.field("revokedAt").isNotBlank()
                            Text(g.field("grantor") + " 授权 · " + if (revoked) "已撤销" else "生效中")
                            if (revoked) Text(g.field("revoker") + " 撤销 · " + homeTime(g.field("revokedAt")))
                            if (owner && !revoked) HomeButton("撤销这项授权", !busy) {
                                edit(HomeForm.Confirm("撤销「" + g.field("action") + "」？其他授权按原规则保留。",
                                    "$home/grants/${g.getLong("id")}/revoke"))
                            }
                        } }
                        if (owner && view.rows("removals").isNotEmpty()) {
                            HomeTitle("成员移除记录")
                            view.rows("removals").forEach { r ->
                                Text(r.field("displayName") + " · " + r.field("removedBy") + " 移除 · " + homeTime(r.field("removedAt")))
                            }
                        }
                        if (owner) HomeButton("删除家庭", !busy) { archive = null; go(HomePage.Archive) }
                    }
                    HomePage.Archive -> archive?.let { view ->
                        HomeTitle("删除家庭")
                        Text(view.getJSONObject("home").field("name"))
                        Text("归档后释放成员归属、关闭待处理邀请并撤销授权。原单和审计记录保留。")
                        Text("现有成员 " + view.rows("members").size + " · 生效授权 " + view.rows("activeGrants").size +
                            " · 待处理邀请 " + view.rows("invitations").size)
                        view.rows("members").forEach { Text(it.field("displayName") + " · " + it.field("relationship")) }
                        view.rows("activeGrants").forEach { Text(it.field("grantee") + " · " + it.field("action") + " · " + it.field("target")) }
                        val blockers = blocking ?: view.rows("blockers")
                        if (blockers.isNotEmpty()) HomeTitle("请先处理在办事项")
                        blockers.forEach { row -> HomeCard {
                            Text(row.field("label"))
                            HomeButton("查看处理入口", !busy) { openPath(row.field("path")) }
                        } }
                        if (view.rows("followUps").isNotEmpty()) HomeTitle("归档后仍须跟进")
                        view.rows("followUps").forEach { row ->
                            HomeButton(row.field("label"), !busy) { openPath(row.field("path")) }
                        }
                        Button(enabled = !busy && blockers.isEmpty(), onClick = {
                            edit(HomeForm.Confirm("确认归档此家庭？该操作会关闭现有家庭关系。", "$home/archive",
                                fields("confirmed" to true)))
                        }) { Text("确认删除家庭") }
                    }
                    HomePage.Handoffs -> {
                        HomeTitle("撤权交接")
                        handoffs?.let { view ->
                            if (view.rows("entries").isEmpty()) Text("暂无撤权交接。")
                            view.rows("entries").forEach { h -> HomeCard {
                                Text("交接 #" + h.field("id") + " · " + h.field("kind") + " #" + h.field("originalId"))
                                Text(h.field("todo"))
                                Text("原处理人 · " + h.field("previous") + " · 接收人 · " + h.field("receiver"))
                                Text("撤销权限 · " + h.field("revokedAction") + " · " + homeTime(h.field("createdAt")))
                                HomeButton("在网页查看原业务", !busy) { openPath(h.field("path")) }
                                if (h.field("claimant").isNotBlank()) Text(h.field("claimant") + " 接手 · " + homeTime(h.field("claimedAt")))
                                if (h.field("completedAt").isNotBlank()) {
                                    Text(h.field("finisher") + " 完成 · " + homeTime(h.field("completedAt")))
                                    Text(h.field("result"))
                                }
                                if (h.optBoolean("canClaim")) HomeButton("接手交接", !busy) {
                                    perform {
                                        api.send("$home/handoffs/${h.getLong("id")}", "POST", fields("complete" to false))
                                        info = "已接手交接。"; refresh++
                                    }
                                }
                                if (h.optBoolean("canComplete")) HomeButton("登记交接完成", !busy) { edit(HomeForm.Complete(h.getLong("id"))) }
                            } }
                        }
                    }
                }
            }
        }
    }
    }

    form?.let { draft ->
        key(draft) {
            HouseholdDialog(draft, detail, saving || fetching, formError, onDismiss = {
                if (!saving) { form = null; formError = "" }
            }) { values ->
                when (draft) {
                    HomeForm.Create -> perform(true) {
                        val result = api.send(prefix, "POST", values)
                        form = null
                        start(result.getLong("id"))
                        info = "已创建家庭。"
                    }
                    HomeForm.Invite -> post("$home/invitations", values, "邀请已发送。")
                    is HomeForm.Document -> {
                        val query = draft.item?.let { "?itemId=" + it.getLong("id") }.orEmpty()
                        post("$home/items$query", values, "档案已保存。")
                    }
                    HomeForm.Grant -> perform(true) {
                        val list = values.optJSONArray("grants")
                        val count = list?.length() ?: 0
                        for (i in 0 until count) {
                            api.send("$home/grants", "POST", list!!.getJSONObject(i))
                        }
                        form = null
                        info = "已授予 $count 项业务权限。"
                        refresh++
                    }
                    is HomeForm.Complete -> post("$home/handoffs/${draft.id}", values, "已登记交接完成。")
                    is HomeForm.Confirm -> {
                        if (draft.path.endsWith("/archive")) perform(true) {
                            val result = api.send(draft.path, "POST", draft.data)
                            form = null
                            if (result.optBoolean("archived")) {
                                reset()
                                info = "家庭已归档。"
                            } else {
                                blocking = result.rows("blockers")
                                failure = "存在新的在办事项，请处理后再归档。"
                            }
                        } else post(draft.path, draft.data, "已处理。")
                    }
                }
            }
        }
    }
}

private val itemFields = listOf(
    "name" to "名称", "notes" to "说明", "preferences" to "饮食偏好",
    "restrictions" to "忌口", "address" to "地址", "contact" to "联系方式",
)

@Composable
private fun HouseholdDialog(form: HomeForm, detail: JSONObject?, busy: Boolean, failure: String,
    onDismiss: () -> Unit, onSave: (JSONObject) -> Unit) {
    val input = remember { mutableStateMapOf<String, String>() }
    val choices = remember(detail) { detail?.rows("permissions").orEmpty() }
    var member by remember { mutableStateOf("") }
    var area by remember(choices) {
        mutableStateOf(choices.firstOrNull()?.getJSONObject("area")?.field("id").orEmpty())
    }
    val selectedTargets = remember { mutableStateMapOf<String, Boolean>() }
    val selectedActions = remember { mutableStateMapOf<String, Boolean>() }

    val totalPossible = choices.sumOf { perm ->
        perm.rows("targets").size * perm.rows("actions").size
    }
    val selectedGrants = choices.flatMap { perm ->
        val areaId = perm.getJSONObject("area").field("id")
        val tgts = perm.rows("targets").filter { selectedTargets["$areaId:${it.field("id")}"] == true }
        val acts = perm.rows("actions").filter { selectedActions["$areaId:${it.field("id")}"] == true }
        tgts.flatMap { t ->
            acts.map { a ->
                JSONObject()
                    .put("accountId", member.toLongOrNull())
                    .put("area", areaId)
                    .put("targetId", t.field("id").toLongOrNull())
                    .put("action", a.field("id"))
            }
        }
    }

    val title = when (form) {
        HomeForm.Create -> "创建家庭"
        HomeForm.Invite -> "邀请家庭成员"
        is HomeForm.Document -> if (form.item == null) "添加宠物" else "编辑档案"
        HomeForm.Grant -> "授予业务权限"
        is HomeForm.Confirm -> "确认操作"
        is HomeForm.Complete -> "登记交接完成"
    }
    val fields = when (form) {
        HomeForm.Create -> listOf("name" to "家庭名称")
        HomeForm.Invite -> listOf("username" to "本社区居民账号", "relationship" to "关系")
        is HomeForm.Document -> itemFields
        is HomeForm.Complete -> listOf("result" to "交接完成结果")
        else -> emptyList()
    }
    AlertDialog(onDismissRequest = onDismiss, title = { Text(title) }, text = {
        Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (form is HomeForm.Confirm) Text(form.text)
            for ((name, label) in fields) {
                val initial = (form as? HomeForm.Document)?.item?.field(name).orEmpty()
                OutlinedTextField(input[name] ?: initial, { input[name] = it }, Modifier.fillMaxWidth(),
                    enabled = !busy, singleLine = name != "result", label = { Text(label) })
            }
            if (form == HomeForm.Grant) {
                val current = choices.firstOrNull { it.getJSONObject("area").field("id") == area }
                ChoiceMenu("家庭成员", member, detail?.rows("members").orEmpty().map {
                    it.field("accountId") to it.field("displayName")
                }, !busy) { member = it }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedButton(
                        onClick = {
                            choices.forEach { perm ->
                                val areaId = perm.getJSONObject("area").field("id")
                                perm.rows("targets").forEach { selectedTargets["$areaId:${it.field("id")}"] = true }
                                perm.rows("actions").forEach { selectedActions["$areaId:${it.field("id")}"] = true }
                            }
                        },
                        enabled = !busy && totalPossible > 0,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                    ) {
                        Text(
                            if (totalPossible > 0 && selectedGrants.size == totalPossible) "已全部全选 (${selectedGrants.size})"
                            else "一键全选全部 ($totalPossible)",
                            style = MaterialTheme.typography.labelMedium,
                        )
                    }
                    TextButton(
                        onClick = {
                            selectedTargets.clear()
                            selectedActions.clear()
                        },
                        enabled = !busy && (selectedTargets.isNotEmpty() || selectedActions.isNotEmpty()),
                    ) { Text("清空全部") }
                }

                ChoiceMenu(
                    "查看/设置服务",
                    area,
                    choices.map { it.getJSONObject("area") }.map { it.field("id") to it.field("label") },
                    !busy,
                ) { area = it }

                current?.let { perm ->
                    val currentTargets = perm.rows("targets")
                    val currentActions = perm.rows("actions")
                    val allTargetsChecked = currentTargets.isNotEmpty() &&
                        currentTargets.all { selectedTargets["$area:${it.field("id")}"] == true }
                    val allActionsChecked = currentActions.isNotEmpty() &&
                        currentActions.all { selectedActions["$area:${it.field("id")}"] == true }

                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    ) {
                        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text("对象（可多选）", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                                TextButton(
                                    onClick = {
                                        val nextVal = !allTargetsChecked
                                        currentTargets.forEach { t ->
                                            val key = "$area:${t.field("id")}"
                                            if (nextVal) selectedTargets[key] = true else selectedTargets.remove(key)
                                        }
                                    },
                                    enabled = !busy && currentTargets.isNotEmpty(),
                                ) { Text(if (allTargetsChecked) "取消全选" else "全选对象") }
                            }
                            if (currentTargets.isEmpty()) {
                                Text("该服务暂无可授权对象。", style = MaterialTheme.typography.bodySmall)
                            } else {
                                currentTargets.forEach { t ->
                                    val tid = t.field("id")
                                    val key = "$area:$tid"
                                    val checked = selectedTargets[key] == true
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable(enabled = !busy) {
                                                if (checked) selectedTargets.remove(key) else selectedTargets[key] = true
                                            }
                                            .padding(vertical = 2.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Checkbox(
                                            checked = checked,
                                            enabled = !busy,
                                            onCheckedChange = { next ->
                                                if (next) selectedTargets[key] = true else selectedTargets.remove(key)
                                            },
                                        )
                                        Text(t.field("label"), style = MaterialTheme.typography.bodyMedium)
                                    }
                                }
                            }
                        }
                    }

                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    ) {
                        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text("权限（可多选）", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                                TextButton(
                                    onClick = {
                                        val nextVal = !allActionsChecked
                                        currentActions.forEach { a ->
                                            val key = "$area:${a.field("id")}"
                                            if (nextVal) selectedActions[key] = true else selectedActions.remove(key)
                                        }
                                    },
                                    enabled = !busy && currentActions.isNotEmpty(),
                                ) { Text(if (allActionsChecked) "取消全选" else "全选权限") }
                            }
                            currentActions.forEach { a ->
                                val aid = a.field("id")
                                val key = "$area:$aid"
                                val checked = selectedActions[key] == true
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable(enabled = !busy) {
                                            if (checked) selectedActions.remove(key) else selectedActions[key] = true
                                        }
                                        .padding(vertical = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Checkbox(
                                        checked = checked,
                                        enabled = !busy,
                                        onCheckedChange = { next ->
                                            if (next) selectedActions[key] = true else selectedActions.remove(key)
                                        },
                                    )
                                    Text(a.field("label"), style = MaterialTheme.typography.bodyMedium)
                                }
                            }
                        }
                    }
                }
            }
            if (failure.isNotBlank()) Text(failure, color = MaterialTheme.colorScheme.error)
        }
    }, confirmButton = {
        val grantReady = form != HomeForm.Grant || (member.isNotBlank() && selectedGrants.isNotEmpty())
        Button(enabled = !busy && grantReady, onClick = {
            val values = JSONObject()
            fields.forEach { (name, _) ->
                values.put(name, input[name] ?: (form as? HomeForm.Document)?.item?.field(name).orEmpty())
            }
            when (form) {
                is HomeForm.Document -> values.put("kind", form.item?.field("kind") ?: "PET")
                is HomeForm.Complete -> values.put("complete", true)
                HomeForm.Grant -> {
                    val array = JSONArray()
                    selectedGrants.forEach { array.put(it) }
                    values.put("grants", array)
                }
                else -> Unit
            }
            onSave(values)
        }) {
            Text(
                when (form) {
                    HomeForm.Invite -> "发送邀请"
                    HomeForm.Grant -> "确认授予 (${selectedGrants.size})"
                    else -> "确认"
                },
            )
        }
    }, dismissButton = { TextButton(onClick = onDismiss, enabled = !busy) { Text("取消") } })
}

private fun JSONObject.rows(key: String) = optJSONArray(key)?.entries().orEmpty()
private fun homeTime(text: String) = text.replace('T', ' ').take(16)
private fun fields(vararg entries: Pair<String, Any>) = JSONObject().apply { entries.forEach { put(it.first, it.second) } }

@Composable
private fun HomeTitle(text: String) = Text(text, style = MaterialTheme.typography.titleLarge)

@Composable
private fun HomeButton(label: String, enabled: Boolean, onClick: () -> Unit) {
    OutlinedButton(onClick = onClick, enabled = enabled) { Text(label) }
}

@Composable
private fun HomeCard(content: @Composable ColumnScope.() -> Unit) {
    PortalCard(content = content)
}
