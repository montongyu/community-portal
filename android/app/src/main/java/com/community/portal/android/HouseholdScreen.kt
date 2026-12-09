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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

private enum class HomePage { List, Detail, Archive, Handoffs }

private enum class DetailTab(val label: String) {
    Profiles("档案户号"),
    Members("家庭成员"),
    Grants("业务授权"),
}

private data class MobileGrantGroup(
    val grantee: String,
    val target: String,
    val area: String,
    val grantor: String,
    val actions: List<JSONObject>,
)

private sealed interface HomeForm {
    data object Create : HomeForm
    data object Invite : HomeForm
    data class Document(val item: JSONObject?) : HomeForm
    data object Grant : HomeForm
    data class Confirm(val text: String, val path: String, val data: JSONObject = JSONObject()) : HomeForm
    data class ConfirmBatch(val text: String, val paths: List<String>) : HomeForm
    data class Complete(val id: Long) : HomeForm
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun HouseholdScreen(api: AccountApi, onBack: () -> Unit, onExpired: () -> Unit) {
    val scope = rememberCoroutineScope()
    val stack = remember { mutableStateListOf(HomePage.List) }
    val page = stack.last()
    val listScroll = rememberScrollState()
    val detailScroll = rememberScrollState()
    var detailTab by rememberSaveable { mutableStateOf(DetailTab.Profiles) }
    var showRevokedGrants by remember { mutableStateOf(false) }
    var showRemovals by remember { mutableStateOf(false) }
    var grantMemberFilter by remember { mutableStateOf("") }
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
        if (id != homeId) {
            detail = null
            detailTab = DetailTab.Profiles
            showRevokedGrants = false
            showRemovals = false
            grantMemberFilter = ""
        }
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
                                val incoming = view.rows("invitations")

                                HomeSectionHeader("我的家庭", count = homes.size)
                                if (homes.size > 1) {
                                    PortalBanner("历史家庭归属存在冲突，请联系社区核对。", isError = true)
                                }
                                if (homes.isEmpty()) {
                                    PortalEmptyCard(
                                        if (assigned) "家庭归属待核对，请联系社区。"
                                        else "尚无家庭归属，可创建家庭或接受下方邀请。",
                                    )
                                } else {
                                    homes.forEach { entry ->
                                        val isOwner = entry.optBoolean("owner")
                                        PortalCard(onClick = { if (!busy) start(entry.getLong("id")) }) {
                                            Row(
                                                Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                            ) {
                                                Column(
                                                    Modifier.weight(1f),
                                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                                ) {
                                                    Row(
                                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                        verticalAlignment = Alignment.CenterVertically,
                                                    ) {
                                                        Text(
                                                            entry.field("name"),
                                                            style = MaterialTheme.typography.titleMedium,
                                                            fontWeight = FontWeight.SemiBold,
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis,
                                                        )
                                                        StatusPill(
                                                            if (isOwner) "负责人" else "家庭成员",
                                                            if (isOwner) PortalTone.Primary else PortalTone.Neutral,
                                                        )
                                                    }
                                                    Text(
                                                        "点击管理成员、档案与业务授权",
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    )
                                                }
                                                PortalVectorIcon(
                                                    icon = PortalIconKind.ChevronRight,
                                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    size = 18.dp,
                                                )
                                            }
                                        }
                                    }
                                }
                                if (!assigned) {
                                    Button(
                                        onClick = { edit(HomeForm.Create) },
                                        enabled = !busy,
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier.fillMaxWidth().height(46.dp),
                                    ) { Text("＋ 创建家庭") }
                                }

                                HomeSectionHeader(
                                    title = "家庭邀请",
                                    count = incoming.size,
                                    countTone = if (incoming.isNotEmpty()) PortalTone.Warning else PortalTone.Neutral,
                                )
                                if (incoming.isEmpty()) {
                                    PortalEmptyCard("暂无待处理的家庭邀请。")
                                } else {
                                    incoming.forEach { item ->
                                        PortalCard {
                                            Row(
                                                Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically,
                                            ) {
                                                Text(
                                                    item.field("householdName"),
                                                    style = MaterialTheme.typography.titleMedium,
                                                    fontWeight = FontWeight.SemiBold,
                                                    modifier = Modifier.weight(1f).padding(end = 8.dp),
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                                StatusPill(item.field("relationship"), PortalTone.Neutral)
                                            }
                                            PortalInfoRow("邀请人", item.field("inviterName"))
                                            if (assigned) {
                                                Text(
                                                    "您已有家庭归属，仅可拒绝此邀请。",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                )
                                            }
                                            Row(
                                                Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            ) {
                                                Button(
                                                    enabled = !busy && !assigned,
                                                    shape = RoundedCornerShape(12.dp),
                                                    modifier = Modifier.weight(1f),
                                                    onClick = {
                                                        perform {
                                                            val result = api.send(
                                                                "$prefix/invitations/${item.getLong("id")}/respond",
                                                                "POST",
                                                                fields("decision" to "ACCEPTED"),
                                                            )
                                                            start(result.getLong("id"))
                                                            info = "已接受邀请。家庭业务权限可单独授予。"
                                                        }
                                                    },
                                                ) { Text("接受邀请") }
                                                OutlinedButton(
                                                    enabled = !busy,
                                                    shape = RoundedCornerShape(12.dp),
                                                    modifier = Modifier.weight(1f),
                                                    onClick = {
                                                        perform {
                                                            api.send(
                                                                "$prefix/invitations/${item.getLong("id")}/respond",
                                                                "POST",
                                                                fields("decision" to "DECLINED"),
                                                            )
                                                            info = "已拒绝邀请。"
                                                            refresh++
                                                        }
                                                    },
                                                ) { Text("拒绝邀请") }
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        HomePage.Detail -> detail?.let { view ->
                            val household = view.getJSONObject("home")
                            val owner = household.optBoolean("owner")
                            val members = view.rows("members")
                            val outgoing = view.rows("outgoing")
                            val items = view.rows("items")
                            val utilities = view.rows("utilities")
                            val allGrants = view.rows("grants")
                            val removals = view.rows("removals")
                            val activeGrants = allGrants.filter { it.field("revokedAt").isBlank() }
                            val revokedGrants = allGrants.filter { it.field("revokedAt").isNotBlank() }

                            PortalHeroBannerCard {
                                Row(
                                    Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(Modifier.weight(1f).padding(end = 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text(
                                            household.field("name"),
                                            style = MaterialTheme.typography.titleLarge,
                                            fontWeight = FontWeight.Bold,
                                            color = Color.White,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            "家庭负责人：${household.field("ownerName")}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = Color.White.copy(alpha = 0.84f),
                                        )
                                    }
                                    Surface(
                                        shape = RoundedCornerShape(999.dp),
                                        color = Color.White.copy(alpha = 0.18f),
                                        border = BorderStroke(0.6.dp, Color.White.copy(alpha = 0.25f)),
                                    ) {
                                        Text(
                                            text = if (owner) "负责人" else "家庭成员",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            color = Color.White,
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                        )
                                    }
                                }
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    PortalHeroMetricTile("档案户号", "${items.size + utilities.size}", Modifier.weight(1f))
                                    PortalHeroMetricTile("家庭成员", "${members.size}", Modifier.weight(1f))
                                    PortalHeroMetricTile("生效授权", "${activeGrants.size}", Modifier.weight(1f))
                                }
                                if (owner) {
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Surface(
                                            onClick = { if (!busy) go(HomePage.Handoffs) },
                                            enabled = !busy,
                                            shape = RoundedCornerShape(12.dp),
                                            color = Color.White.copy(alpha = 0.18f),
                                            border = BorderStroke(0.6.dp, Color.White.copy(alpha = 0.26f)),
                                            modifier = Modifier.weight(1f),
                                        ) {
                                            Box(Modifier.padding(vertical = 9.dp), contentAlignment = Alignment.Center) {
                                                Text("撤权交接", color = Color.White, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                                            }
                                        }
                                        Surface(
                                            onClick = { if (!busy) { archive = null; go(HomePage.Archive) } },
                                            enabled = !busy,
                                            shape = RoundedCornerShape(12.dp),
                                            color = Color.White,
                                            modifier = Modifier.weight(1f),
                                        ) {
                                            Box(Modifier.padding(vertical = 9.dp), contentAlignment = Alignment.Center) {
                                                Text("删除家庭", color = Color(0xFFDC2626), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                                            }
                                        }
                                    }
                                }
                            }

                            PortalSegmentedTabs(
                                options = DetailTab.entries.map { it to it.label },
                                selected = detailTab,
                                onSelect = { detailTab = it },
                                enabled = !busy,
                            )

                            PortalTabContent(detailTab) { tab ->
                                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                    when (tab) {
                                        DetailTab.Profiles -> {
                                            HomeSectionHeader(
                                                title = "就餐与宠物档案",
                                                actionLabel = if (owner) "＋ 添加宠物" else null,
                                                onAction = { edit(HomeForm.Document(null)) },
                                                enabled = !busy,
                                            )
                                            if (items.isEmpty()) {
                                                PortalEmptyCard("暂无可查看的就餐与宠物档案。")
                                            } else {
                                                items.forEach { row ->
                                                    val item = row.getJSONObject("item")
                                                    val extraFields = itemFields.filter { (k, _) ->
                                                        k != "name" && item.field(k).isNotBlank()
                                                    }
                                                    PortalCard {
                                                        Row(
                                                            Modifier.fillMaxWidth(),
                                                            horizontalArrangement = Arrangement.SpaceBetween,
                                                            verticalAlignment = Alignment.CenterVertically,
                                                        ) {
                                                            Row(
                                                                Modifier.weight(1f),
                                                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                                verticalAlignment = Alignment.CenterVertically,
                                                            ) {
                                                                Text(
                                                                    item.field("name"),
                                                                    style = MaterialTheme.typography.titleMedium,
                                                                    fontWeight = FontWeight.SemiBold,
                                                                    maxLines = 1,
                                                                    overflow = TextOverflow.Ellipsis,
                                                                )
                                                                StatusPill(row.field("kindLabel"), PortalTone.Neutral)
                                                            }
                                                            if (row.optBoolean("editable")) {
                                                                TextButton(
                                                                    onClick = { edit(HomeForm.Document(item)) },
                                                                    enabled = !busy,
                                                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                                                ) { Text("编辑") }
                                                            }
                                                        }
                                                        if (extraFields.isEmpty()) {
                                                            Text(
                                                                "暂无补充说明",
                                                                style = MaterialTheme.typography.bodySmall,
                                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                            )
                                                        } else {
                                                            extraFields.forEach { (k, label) ->
                                                                PortalInfoRow(label, item.field(k))
                                                            }
                                                        }
                                                    }
                                                }
                                            }

                                            HomeSectionHeader(
                                                title = "关联水电户号",
                                                actionLabel = if (owner) "关联申请" else null,
                                                onAction = { showUtility = true },
                                                enabled = !busy,
                                            )
                                            if (utilities.isEmpty()) {
                                                PortalEmptyCard("暂无关联水电户号。")
                                            } else {
                                                PortalCard {
                                                    utilities.forEachIndexed { idx, u ->
                                                        if (idx > 0) {
                                                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                                        }
                                                        val kindLabel = if (u.field("kind") == "WATER") "水费" else "电费"
                                                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                                            Row(
                                                                Modifier.fillMaxWidth(),
                                                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                                verticalAlignment = Alignment.CenterVertically,
                                                            ) {
                                                                StatusPill(kindLabel, PortalTone.Primary)
                                                                Text(
                                                                    u.field("accountNumber"),
                                                                    style = MaterialTheme.typography.titleSmall,
                                                                    fontWeight = FontWeight.SemiBold,
                                                                )
                                                            }
                                                            Text(
                                                                u.field("address"),
                                                                style = MaterialTheme.typography.bodySmall,
                                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                            )
                                                        }
                                                    }
                                                }
                                            }
                                        }

                                        DetailTab.Members -> {
                                            Row(
                                                Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically,
                                            ) {
                                                Text(
                                                    "当前成员（${members.size}）",
                                                    style = MaterialTheme.typography.titleMedium,
                                                    fontWeight = FontWeight.SemiBold,
                                                )
                                                if (owner) {
                                                    OutlinedButton(
                                                        onClick = { edit(HomeForm.Invite) },
                                                        enabled = !busy,
                                                        shape = RoundedCornerShape(12.dp),
                                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                                    ) { Text("＋ 邀请成员") }
                                                }
                                            }
                                            if (members.isEmpty()) {
                                                PortalEmptyCard("除负责人外暂无其他家庭成员。")
                                            } else {
                                                PortalCard {
                                                    members.forEachIndexed { idx, m ->
                                                        if (idx > 0) {
                                                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                                        }
                                                        Row(
                                                            Modifier.fillMaxWidth(),
                                                            horizontalArrangement = Arrangement.SpaceBetween,
                                                            verticalAlignment = Alignment.CenterVertically,
                                                        ) {
                                                            Column(
                                                                Modifier.weight(1f).padding(end = 8.dp),
                                                                verticalArrangement = Arrangement.spacedBy(3.dp),
                                                            ) {
                                                                Row(
                                                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                                    verticalAlignment = Alignment.CenterVertically,
                                                                ) {
                                                                    Text(
                                                                        m.field("displayName"),
                                                                        style = MaterialTheme.typography.titleSmall,
                                                                        fontWeight = FontWeight.SemiBold,
                                                                    )
                                                                    StatusPill(m.field("relationship"), PortalTone.Neutral)
                                                                }
                                                                val username = m.field("username")
                                                                if (username.isNotBlank()) {
                                                                    Text(
                                                                        "@$username",
                                                                        style = MaterialTheme.typography.bodySmall,
                                                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                                    )
                                                                }
                                                            }
                                                            if (owner) {
                                                                TextButton(
                                                                    onClick = {
                                                                        perform {
                                                                            val path = "$home/members/${m.getLong("accountId")}/remove"
                                                                            val preview = api.get(path)
                                                                            edit(
                                                                                HomeForm.Confirm(
                                                                                    "确认移除 ${preview.field("displayName")}？移除后该成员的家庭业务授权将被撤销。",
                                                                                    path,
                                                                                    fields("membershipVersion" to preview.getLong("membershipVersion")),
                                                                                ),
                                                                            )
                                                                        }
                                                                    },
                                                                    enabled = !busy,
                                                                    colors = ButtonDefaults.textButtonColors(
                                                                        contentColor = MaterialTheme.colorScheme.error,
                                                                    ),
                                                                ) { Text("移除") }
                                                            }
                                                        }
                                                    }
                                                }
                                            }

                                            if (owner && outgoing.isNotEmpty()) {
                                                HomeSectionHeader("待处理邀请", count = outgoing.size, countTone = PortalTone.Warning)
                                                PortalCard {
                                                    outgoing.forEachIndexed { idx, invite ->
                                                        if (idx > 0) {
                                                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                                        }
                                                        Row(
                                                            Modifier.fillMaxWidth(),
                                                            horizontalArrangement = Arrangement.SpaceBetween,
                                                            verticalAlignment = Alignment.CenterVertically,
                                                        ) {
                                                            Column(
                                                                Modifier.weight(1f).padding(end = 8.dp),
                                                                verticalArrangement = Arrangement.spacedBy(2.dp),
                                                            ) {
                                                                Row(
                                                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                                    verticalAlignment = Alignment.CenterVertically,
                                                                ) {
                                                                    Text(
                                                                        invite.field("displayName"),
                                                                        style = MaterialTheme.typography.titleSmall,
                                                                        fontWeight = FontWeight.SemiBold,
                                                                    )
                                                                    StatusPill(invite.field("relationship"), PortalTone.Neutral)
                                                                }
                                                                Text(
                                                                    "@${invite.field("username")}",
                                                                    style = MaterialTheme.typography.bodySmall,
                                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                                )
                                                            }
                                                            TextButton(
                                                                onClick = {
                                                                    edit(
                                                                        HomeForm.Confirm(
                                                                            "确认取消发给 ${invite.field("displayName")} 的邀请？",
                                                                            "$home/invitations/${invite.getLong("id")}/cancel",
                                                                        ),
                                                                    )
                                                                },
                                                                enabled = !busy,
                                                            ) { Text("取消") }
                                                        }
                                                    }
                                                }
                                            }

                                            if (owner && removals.isNotEmpty()) {
                                                PortalCard {
                                                    Row(
                                                        Modifier
                                                            .fillMaxWidth()
                                                            .clip(RoundedCornerShape(8.dp))
                                                            .clickable { showRemovals = !showRemovals }
                                                            .padding(vertical = 2.dp),
                                                        horizontalArrangement = Arrangement.SpaceBetween,
                                                        verticalAlignment = Alignment.CenterVertically,
                                                    ) {
                                                        Text(
                                                            "历史移除记录（${removals.size}）",
                                                            style = MaterialTheme.typography.titleSmall,
                                                            fontWeight = FontWeight.SemiBold,
                                                        )
                                                        Text(
                                                            if (showRemovals) "收起" else "展开",
                                                            style = MaterialTheme.typography.labelLarge,
                                                            color = MaterialTheme.colorScheme.primary,
                                                        )
                                                    }
                                                    PortalExpandable(showRemovals) {
                                                        Column(
                                                            Modifier.padding(top = 6.dp),
                                                            verticalArrangement = Arrangement.spacedBy(8.dp),
                                                        ) {
                                                            removals.forEachIndexed { idx, r ->
                                                                if (idx > 0) {
                                                                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                                                }
                                                                Row(
                                                                    Modifier.fillMaxWidth(),
                                                                    horizontalArrangement = Arrangement.SpaceBetween,
                                                                    verticalAlignment = Alignment.CenterVertically,
                                                                ) {
                                                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                                                        Text(
                                                                            r.field("displayName"),
                                                                            style = MaterialTheme.typography.bodyMedium,
                                                                            fontWeight = FontWeight.Medium,
                                                                        )
                                                                        Text(
                                                                            "由 ${r.field("removedBy")} 移除",
                                                                            style = MaterialTheme.typography.bodySmall,
                                                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                                        )
                                                                    }
                                                                    Text(
                                                                        homeTime(r.field("removedAt")),
                                                                        style = MaterialTheme.typography.bodySmall,
                                                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                                    )
                                                                }
                                                            }
                                                        }
                                                    }
                                                }
                                            }
                                        }

                                        DetailTab.Grants -> {
                                            if (owner) {
                                                Button(
                                                    onClick = { edit(HomeForm.Grant) },
                                                    enabled = !busy && members.isNotEmpty(),
                                                    shape = RoundedCornerShape(12.dp),
                                                    modifier = Modifier.fillMaxWidth().height(46.dp),
                                                ) { Text("＋ 新增业务授权") }
                                                if (members.isEmpty()) {
                                                    Text(
                                                        "请先在「家庭成员」页签邀请并添加成员，再分配业务权限。",
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    )
                                                }
                                            }

                                            val groups = remember(activeGrants) {
                                                val grouped = linkedMapOf<Triple<String, String, String>, MutableList<JSONObject>>()
                                                activeGrants.forEach { g ->
                                                    val key = Triple(g.field("grantee"), g.field("target"), g.field("area"))
                                                    grouped.getOrPut(key) { mutableListOf() }.add(g)
                                                }
                                                grouped.map { (key, list) ->
                                                    MobileGrantGroup(
                                                        grantee = key.first,
                                                        target = key.second,
                                                        area = key.third,
                                                        grantor = list.first().field("grantor"),
                                                        actions = list,
                                                    )
                                                }
                                            }
                                            val distinctGrantees = remember(groups) {
                                                groups.map { it.grantee }.distinct()
                                            }
                                            val activeFilter = if (grantMemberFilter in distinctGrantees) grantMemberFilter else ""
                                            val filteredGroups = if (activeFilter.isBlank()) {
                                                groups
                                            } else {
                                                groups.filter { it.grantee == activeFilter }
                                            }

                                            if (distinctGrantees.size >= 2) {
                                                FlowRow(
                                                    Modifier.fillMaxWidth(),
                                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                                ) {
                                                    GrantFilterChip(
                                                        label = "全部 (${groups.size})",
                                                        selected = activeFilter.isBlank(),
                                                        onClick = { grantMemberFilter = "" },
                                                    )
                                                    distinctGrantees.forEach { grantee ->
                                                        GrantFilterChip(
                                                            label = grantee,
                                                            selected = activeFilter == grantee,
                                                            onClick = {
                                                                grantMemberFilter = if (activeFilter == grantee) "" else grantee
                                                            },
                                                        )
                                                    }
                                                }
                                            }

                                            if (filteredGroups.isEmpty()) {
                                                PortalEmptyCard("暂无生效中的业务授权。家庭成员身份不自动授予业务权限。")
                                            } else {
                                                filteredGroups.forEach { group ->
                                                    PortalCard {
                                                        Row(
                                                            Modifier.fillMaxWidth(),
                                                            horizontalArrangement = Arrangement.SpaceBetween,
                                                            verticalAlignment = Alignment.CenterVertically,
                                                        ) {
                                                            Text(
                                                                "${group.grantee} → ${group.target}",
                                                                style = MaterialTheme.typography.titleMedium,
                                                                fontWeight = FontWeight.SemiBold,
                                                                modifier = Modifier.weight(1f).padding(end = 8.dp),
                                                                maxLines = 2,
                                                                overflow = TextOverflow.Ellipsis,
                                                            )
                                                            StatusPill(group.area, PortalTone.Primary)
                                                        }
                                                        Text(
                                                            "由 ${group.grantor} 授权 · 共 ${group.actions.size} 项权限",
                                                            style = MaterialTheme.typography.bodySmall,
                                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                        )
                                                        FlowRow(
                                                            Modifier.fillMaxWidth(),
                                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                            verticalArrangement = Arrangement.spacedBy(8.dp),
                                                        ) {
                                                            group.actions.forEach { grantObj ->
                                                                val actionLabel = grantObj.field("action")
                                                                val grantId = grantObj.getLong("id")
                                                                Surface(
                                                                    shape = RoundedCornerShape(999.dp),
                                                                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f),
                                                                    border = BorderStroke(
                                                                        0.75.dp,
                                                                        MaterialTheme.colorScheme.primary.copy(alpha = 0.25f),
                                                                    ),
                                                                    modifier = Modifier
                                                                        .clip(RoundedCornerShape(999.dp))
                                                                        .let { base ->
                                                                            if (owner && !busy) {
                                                                                base.clickable {
                                                                                    edit(
                                                                                        HomeForm.Confirm(
                                                                                            "确认撤销「${group.grantee}」对「${group.target}」的「${group.area} · $actionLabel」权限？",
                                                                                            "$home/grants/$grantId/revoke",
                                                                                        ),
                                                                                    )
                                                                                }
                                                                            } else base
                                                                        },
                                                                ) {
                                                                    Text(
                                                                        text = if (owner) "$actionLabel ×" else actionLabel,
                                                                        style = MaterialTheme.typography.labelMedium,
                                                                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                                                                        fontWeight = FontWeight.Medium,
                                                                        modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
                                                                    )
                                                                }
                                                            }
                                                        }
                                                        if (owner && group.actions.size > 1) {
                                                            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
                                                                TextButton(
                                                                    onClick = {
                                                                        val paths = group.actions.map { "$home/grants/${it.getLong("id")}/revoke" }
                                                                        edit(
                                                                            HomeForm.ConfirmBatch(
                                                                                "确认一次性撤销「${group.grantee}」在「${group.target}（${group.area}）」下的全部 ${paths.size} 项权限？",
                                                                                paths,
                                                                            ),
                                                                        )
                                                                    },
                                                                    enabled = !busy,
                                                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                                                    colors = ButtonDefaults.textButtonColors(
                                                                        contentColor = MaterialTheme.colorScheme.error,
                                                                    ),
                                                                ) { Text("撤销该组全部 (${group.actions.size})") }
                                                            }
                                                        }
                                                    }
                                                }
                                            }

                                            if (revokedGrants.isNotEmpty()) {
                                                PortalCard {
                                                    Row(
                                                        Modifier
                                                            .fillMaxWidth()
                                                            .clip(RoundedCornerShape(8.dp))
                                                            .clickable { showRevokedGrants = !showRevokedGrants }
                                                            .padding(vertical = 2.dp),
                                                        horizontalArrangement = Arrangement.SpaceBetween,
                                                        verticalAlignment = Alignment.CenterVertically,
                                                    ) {
                                                        Text(
                                                            "已撤销记录（${revokedGrants.size}）",
                                                            style = MaterialTheme.typography.titleSmall,
                                                            fontWeight = FontWeight.SemiBold,
                                                        )
                                                        Text(
                                                            if (showRevokedGrants) "收起" else "展开",
                                                            style = MaterialTheme.typography.labelLarge,
                                                            color = MaterialTheme.colorScheme.primary,
                                                        )
                                                    }
                                                    PortalExpandable(showRevokedGrants) {
                                                        Column(
                                                            Modifier.padding(top = 6.dp),
                                                            verticalArrangement = Arrangement.spacedBy(8.dp),
                                                        ) {
                                                            revokedGrants.forEachIndexed { idx, g ->
                                                                if (idx > 0) {
                                                                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                                                }
                                                                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                                                    Row(
                                                                        Modifier.fillMaxWidth(),
                                                                        horizontalArrangement = Arrangement.SpaceBetween,
                                                                        verticalAlignment = Alignment.CenterVertically,
                                                                    ) {
                                                                        Text(
                                                                            "${g.field("grantee")} → ${g.field("target")}",
                                                                            style = MaterialTheme.typography.bodyMedium,
                                                                            fontWeight = FontWeight.Medium,
                                                                            modifier = Modifier.weight(1f).padding(end = 8.dp),
                                                                        )
                                                                        StatusPill("已撤销", PortalTone.Neutral)
                                                                    }
                                                                    Text(
                                                                        "${g.field("area")} · ${g.field("action")}",
                                                                        style = MaterialTheme.typography.bodySmall,
                                                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                                    )
                                                                    Text(
                                                                        "由 ${g.field("revoker")} 撤销于 ${homeTime(g.field("revokedAt"))}",
                                                                        style = MaterialTheme.typography.labelSmall,
                                                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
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
                        }

                        HomePage.Archive -> archive?.let { view ->
                            val blockers = blocking ?: view.rows("blockers")
                            val members = view.rows("members")
                            val activeGrants = view.rows("activeGrants")
                            val invitations = view.rows("invitations")
                            val followUps = view.rows("followUps")

                            PortalCard {
                                Text(
                                    view.getJSONObject("home").field("name"),
                                    style = MaterialTheme.typography.titleLarge,
                                )
                                Text(
                                    "归档后将释放成员归属、关闭待处理邀请并撤销全部业务授权；历史原单与审计记录将继续保留。",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    PortalMetricTile("现有成员", "${members.size}", Modifier.weight(1f))
                                    PortalMetricTile("生效授权", "${activeGrants.size}", Modifier.weight(1f))
                                    PortalMetricTile("待办邀请", "${invitations.size}", Modifier.weight(1f))
                                }
                            }

                            if (blockers.isNotEmpty()) {
                                HomeSectionHeader("请先处理以下在办事项", count = blockers.size, countTone = PortalTone.Danger)
                                blockers.forEach { row ->
                                    PortalCard {
                                        Text(row.field("label"), style = MaterialTheme.typography.bodyMedium)
                                        OutlinedButton(
                                            onClick = { openPath(row.field("path")) },
                                            enabled = !busy,
                                            shape = RoundedCornerShape(12.dp),
                                            modifier = Modifier.fillMaxWidth(),
                                        ) { Text("查看处理入口") }
                                    }
                                }
                            }

                            if (followUps.isNotEmpty()) {
                                HomeSectionHeader("归档后仍须跟进", count = followUps.size, countTone = PortalTone.Warning)
                                PortalCard {
                                    followUps.forEach { row ->
                                        OutlinedButton(
                                            onClick = { openPath(row.field("path")) },
                                            enabled = !busy,
                                            shape = RoundedCornerShape(12.dp),
                                            modifier = Modifier.fillMaxWidth(),
                                        ) { Text(row.field("label")) }
                                    }
                                }
                            }

                            Button(
                                enabled = !busy && blockers.isEmpty(),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth().height(48.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.error,
                                    contentColor = MaterialTheme.colorScheme.onError,
                                ),
                                onClick = {
                                    edit(
                                        HomeForm.Confirm(
                                            "确认归档并删除此家庭？该操作将关闭现有家庭关系。",
                                            "$home/archive",
                                            fields("confirmed" to true),
                                        ),
                                    )
                                },
                            ) { Text("确认删除家庭") }
                        }

                        HomePage.Handoffs -> {
                            handoffs?.let { view ->
                                val entries = view.rows("entries")
                                if (entries.isEmpty()) {
                                    PortalEmptyCard("暂无撤权待办交接记录。")
                                } else {
                                    entries.forEach { h ->
                                        val completed = h.field("completedAt").isNotBlank()
                                        val claimed = h.field("claimant").isNotBlank()
                                        val statusText = when {
                                            completed -> "已完成"
                                            claimed -> "处理中"
                                            else -> "待接手"
                                        }
                                        PortalCard {
                                            Row(
                                                Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically,
                                            ) {
                                                Text(
                                                    "${h.field("kind")} #${h.field("originalId")}",
                                                    style = MaterialTheme.typography.titleMedium,
                                                    fontWeight = FontWeight.SemiBold,
                                                    modifier = Modifier.weight(1f).padding(end = 8.dp),
                                                )
                                                StatusPill(statusText, statusTone(statusText))
                                            }
                                            if (h.field("todo").isNotBlank()) {
                                                Text(h.field("todo"), style = MaterialTheme.typography.bodyMedium)
                                            }
                                            PortalInfoRow("原处理人", h.field("previous"))
                                            PortalInfoRow("接收人", h.field("receiver"))
                                            PortalInfoRow("撤销权限", h.field("revokedAction"))
                                            PortalInfoRow("产生时间", homeTime(h.field("createdAt")))
                                            if (claimed) {
                                                PortalInfoRow("接手人", "${h.field("claimant")}（${homeTime(h.field("claimedAt"))}）")
                                            }
                                            if (completed) {
                                                PortalInfoRow("完成人", "${h.field("finisher")}（${homeTime(h.field("completedAt"))}）")
                                                PortalInfoRow("处理结果", h.field("result"))
                                            }
                                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                OutlinedButton(
                                                    onClick = { openPath(h.field("path")) },
                                                    enabled = !busy,
                                                    shape = RoundedCornerShape(12.dp),
                                                    modifier = Modifier.weight(1f),
                                                ) { Text("查看原业务") }
                                                if (h.optBoolean("canClaim")) {
                                                    Button(
                                                        onClick = {
                                                            perform {
                                                                api.send("$home/handoffs/${h.getLong("id")}", "POST", fields("complete" to false))
                                                                info = "已接手交接。"
                                                                refresh++
                                                            }
                                                        },
                                                        enabled = !busy,
                                                        shape = RoundedCornerShape(12.dp),
                                                        modifier = Modifier.weight(1f),
                                                    ) { Text("接手交接") }
                                                }
                                                if (h.optBoolean("canComplete")) {
                                                    Button(
                                                        onClick = { edit(HomeForm.Complete(h.getLong("id"))) },
                                                        enabled = !busy,
                                                        shape = RoundedCornerShape(12.dp),
                                                        modifier = Modifier.weight(1f),
                                                    ) { Text("登记完成") }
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
                    is HomeForm.ConfirmBatch -> perform(true) {
                        draft.paths.forEach { path ->
                            api.send(path, "POST", JSONObject())
                        }
                        form = null
                        info = "已撤销该组 ${draft.paths.size} 项授权。"
                        refresh++
                    }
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
    "name" to "名称",
    "notes" to "说明",
    "preferences" to "饮食偏好",
    "restrictions" to "忌口",
    "address" to "地址",
    "contact" to "联系方式",
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HouseholdDialog(
    form: HomeForm,
    detail: JSONObject?,
    busy: Boolean,
    failure: String,
    onDismiss: () -> Unit,
    onSave: (JSONObject) -> Unit,
) {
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
        is HomeForm.ConfirmBatch -> "批量撤销授权"
        is HomeForm.Complete -> "登记交接完成"
    }
    val fields = when (form) {
        HomeForm.Create -> listOf("name" to "家庭名称")
        HomeForm.Invite -> listOf("username" to "本社区居民账号", "relationship" to "关系")
        is HomeForm.Document -> itemFields
        is HomeForm.Complete -> listOf("result" to "交接完成结果")
        else -> emptyList()
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(
                Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                when (form) {
                    is HomeForm.Confirm -> Text(form.text)
                    is HomeForm.ConfirmBatch -> Text(form.text)
                    else -> Unit
                }
                for ((name, label) in fields) {
                    val initial = (form as? HomeForm.Document)?.item?.field(name).orEmpty()
                    OutlinedTextField(
                        input[name] ?: initial,
                        { input[name] = it },
                        Modifier.fillMaxWidth(),
                        enabled = !busy,
                        singleLine = name != "result",
                        label = { Text(label) },
                    )
                }
                if (form == HomeForm.Grant) {
                    val current = choices.firstOrNull { it.getJSONObject("area").field("id") == area }
                    ChoiceMenu(
                        "家庭成员",
                        member,
                        detail?.rows("members").orEmpty().map {
                            it.field("accountId") to it.field("displayName")
                        },
                        !busy,
                    ) { member = it }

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
                                if (totalPossible > 0 && selectedGrants.size == totalPossible) "已全选全部 (${selectedGrants.size})"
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
                        ) { Text("清空") }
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
                            Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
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
                                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                                    ) { Text(if (allTargetsChecked) "取消全选" else "全选对象") }
                                }
                                if (currentTargets.isEmpty()) {
                                    Text("该服务暂无可授权对象。", style = MaterialTheme.typography.bodySmall)
                                } else {
                                    FlowRow(
                                        Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        currentTargets.forEach { t ->
                                            val key = "$area:${t.field("id")}"
                                            val checked = selectedTargets[key] == true
                                            TogglePill(
                                                label = t.field("label"),
                                                selected = checked,
                                                enabled = !busy,
                                                onToggle = {
                                                    if (checked) selectedTargets.remove(key) else selectedTargets[key] = true
                                                },
                                            )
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
                            Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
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
                                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                                    ) { Text(if (allActionsChecked) "取消全选" else "全选权限") }
                                }
                                FlowRow(
                                    Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    currentActions.forEach { a ->
                                        val key = "$area:${a.field("id")}"
                                        val checked = selectedActions[key] == true
                                        TogglePill(
                                            label = a.field("label"),
                                            selected = checked,
                                            enabled = !busy,
                                            onToggle = {
                                                if (checked) selectedActions.remove(key) else selectedActions[key] = true
                                            },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                if (failure.isNotBlank()) Text(failure, color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = {
            val grantReady = form != HomeForm.Grant || (member.isNotBlank() && selectedGrants.isNotEmpty())
            val isDanger = form is HomeForm.ConfirmBatch || (form is HomeForm.Confirm && form.path.endsWith("/archive"))
            Button(
                enabled = !busy && grantReady,
                colors = if (isDanger) {
                    ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    )
                } else {
                    ButtonDefaults.buttonColors()
                },
                onClick = {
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
                },
            ) {
                Text(
                    when (form) {
                        HomeForm.Invite -> "发送邀请"
                        HomeForm.Grant -> "确认授予 (${selectedGrants.size})"
                        is HomeForm.ConfirmBatch -> "确认撤销"
                        else -> "确认"
                    },
                )
            }
        },
        dismissButton = { TextButton(onClick = onDismiss, enabled = !busy) { Text("取消") } },
    )
}

@Composable
private fun HomeSectionHeader(
    title: String,
    count: Int? = null,
    countTone: PortalTone = PortalTone.Neutral,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    enabled: Boolean = true,
) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            if (count != null) {
                StatusPill("$count", countTone)
            }
        }
        if (actionLabel != null && onAction != null) {
            TextButton(
                onClick = onAction,
                enabled = enabled,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
            ) { Text(actionLabel) }
        }
    }
}

@Composable
private fun GrantFilterChip(label: String, selected: Boolean, onClick: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            1.dp,
            if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
        ),
        modifier = Modifier.clip(RoundedCornerShape(999.dp)).clickable(onClick = onClick),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
        )
    }
}

@Composable
private fun TogglePill(
    label: String,
    selected: Boolean,
    enabled: Boolean,
    onToggle: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            1.dp,
            if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
        ),
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .clickable(enabled = enabled, onClick = onToggle),
    ) {
        Text(
            text = if (selected) "✓ $label" else label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(horizontal = 11.dp, vertical = 7.dp),
        )
    }
}

private fun JSONObject.rows(key: String) = optJSONArray(key)?.entries().orEmpty()
private fun homeTime(text: String) = text.replace('T', ' ').take(16)
private fun fields(vararg entries: Pair<String, Any>) = JSONObject().apply { entries.forEach { put(it.first, it.second) } }
