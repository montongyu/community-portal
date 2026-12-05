package com.community.portal.android

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.json.JSONObject

private enum class MutualTab(val label: String) {
    Publish("发布互助需求"),
    Open("待认领的互助"),
    Claimed("已认领的互助"),
    Gifts("月度互助礼品"),
}

@Composable
internal fun MutualScreen(
    api: AccountApi,
    onBack: () -> Unit,
    onExpired: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val scroll = rememberScrollState()
    var activeTab by rememberSaveable { mutableStateOf(MutualTab.Publish) }
    var board by remember { mutableStateOf<JSONObject?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var notice by remember { mutableStateOf("") }

    var title by rememberSaveable { mutableStateOf("") }
    var description by rememberSaveable { mutableStateOf("") }
    var contactName by rememberSaveable { mutableStateOf("") }
    var contactPhone by rememberSaveable { mutableStateOf("") }
    var defaultsLoaded by rememberSaveable { mutableStateOf(false) }
    var category by rememberSaveable { mutableStateOf("ERRAND") }
    var hours by rememberSaveable { mutableStateOf("0.5") }
    var location by rememberSaveable { mutableStateOf("") }
    var neededBefore by rememberSaveable { mutableStateOf("") }
    var unclaimConfirmTask by remember { mutableStateOf<JSONObject?>(null) }

    fun problem(failure: Exception, fallback: String = "暂时无法连接服务器，请重试。"): String {
        if (failure is CancellationException) throw failure
        if (failure is ApiError && failure.code == "SESSION_EXPIRED") onExpired()
        return if (failure is ApiError) failure.message.orEmpty() else fallback
    }

    BackHandler(onBack = onBack)

    LaunchedEffect(reload) {
        loading = true
        error = ""
        try {
            val loaded = api.get("/mutual")
            board = loaded
            if (!defaultsLoaded) {
                loaded.optJSONObject("contactDefaults")?.let { defaults ->
                    if (contactName.isBlank()) contactName = defaults.field("contactName")
                    if (contactPhone.isBlank()) contactPhone = defaults.field("contactPhone")
                    if (location.isBlank()) location = defaults.field("location")
                }
                loaded.optJSONArray("categories")?.entries()?.firstOrNull()?.let { first ->
                    if (category.isBlank()) category = first.field("id")
                }
                defaultsLoaded = true
            }
        } catch (failure: Exception) {
            error = problem(failure, "暂时无法加载邻里互助数据，请刷新重试。")
        } finally {
            loading = false
        }
    }

    fun submitPublish() {
        if (saving) return
        val parsedHours = hours.trim().toBigDecimalOrNull()
        if (title.isBlank() || description.isBlank() || contactName.isBlank() || contactPhone.isBlank() || parsedHours == null) {
            error = "请填写需要帮忙的事、具体说明、联系人和预计时长。"
            return
        }
        saving = true
        error = ""
        notice = ""
        scope.launch {
            try {
                val payload = JSONObject()
                    .put("title", title.trim())
                    .put("description", description.trim())
                    .put("category", category)
                    .put("hours", parsedHours)
                    .put("contactName", contactName.trim())
                    .put("contactPhone", contactPhone.trim())
                    .put("location", location.trim())
                    .put("neededBefore", neededBefore.trim())
                board = api.send("/mutual", "POST", payload)
                title = ""
                description = ""
                neededBefore = ""
                notice = "已发布互助需求。"
            } catch (failure: Exception) {
                error = problem(failure)
            } finally {
                saving = false
            }
        }
    }

    fun performTaskAction(path: String, successNotice: String, nextTab: MutualTab? = null) {
        if (saving) return
        saving = true
        error = ""
        notice = ""
        scope.launch {
            try {
                board = api.send(path, "POST")
                notice = successNotice
                if (nextTab != null) activeTab = nextTab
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
                title = "邻里互助时间银行",
                backLabel = "工作台",
                onBack = { if (!saving) onBack() },
                busy = busy,
                actionLabel = "刷新",
                onAction = { error = ""; notice = ""; reload++ },
            )
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(scroll)
                    .padding(horizontal = 16.dp, vertical = 14.dp)
                    .navigationBarsPadding(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (error.isNotBlank()) PortalBanner(error, isError = true)
                if (notice.isNotBlank()) PortalBanner(notice, isError = false)

                board?.let { data ->
                    PortalCard {
                        Text(
                            "本栏目仅累积个人帮助邻居获得的互助时长，帮助邻居累积的时长将计入当月社区互助礼品排名。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            PortalMetricTile(
                                label = "时长余额",
                                value = "${data.optDouble("balance", 0.0).let { String.format(java.util.Locale.ROOT, "%.1f", it) }} 小时",
                                modifier = Modifier.weight(1f),
                                accent = true,
                            )
                            PortalMetricTile(
                                label = "累计帮忙时长",
                                value = "${data.optDouble("earnedHours", 0.0).let { String.format(java.util.Locale.ROOT, "%.1f", it) }} 小时",
                                modifier = Modifier.weight(1f),
                            )
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            PortalMetricTile(
                                label = "完成互助",
                                value = "${data.optInt("completedCount", 0)} 次",
                                modifier = Modifier.weight(1f),
                            )
                            PortalMetricTile(
                                label = "信用分",
                                value = "${data.optInt("score", 60)} 分",
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }

                PortalSegmentedTabs(
                    options = MutualTab.entries.map { it to it.label },
                    selected = activeTab,
                    onSelect = { activeTab = it; error = ""; notice = "" },
                    enabled = !saving,
                    scrollable = true,
                )

                PortalTabContent(activeTab) { tab ->
                    val data = board
                    if (data == null) {
                        if (!loading) PortalEmptyCard("正在准备邻里互助数据。")
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            when (tab) {
                                MutualTab.Publish -> {
                                    PortalCard {
                                        Text("发布互助需求", style = MaterialTheme.typography.titleMedium)
                                        OutlinedTextField(
                                            value = title,
                                            onValueChange = { if (it.length <= 100) title = it },
                                            label = { Text("需要帮忙的事") },
                                            placeholder = { Text("例如：周三上午帮忙取一次快递") },
                                            singleLine = true,
                                            enabled = !busy,
                                            modifier = Modifier.fillMaxWidth(),
                                        )
                                        OutlinedTextField(
                                            value = description,
                                            onValueChange = { if (it.length <= 1000) description = it },
                                            label = { Text("具体说明") },
                                            placeholder = { Text("写清地点、时间和注意事项，方便邻居判断是否顺手") },
                                            minLines = 2,
                                            enabled = !busy,
                                            modifier = Modifier.fillMaxWidth(),
                                        )
                                        Text(
                                            "发布人联系信息（必填，方便帮忙邻居对接）",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            OutlinedTextField(
                                                value = contactName,
                                                onValueChange = { if (it.length <= 60) contactName = it },
                                                label = { Text("联系人姓名") },
                                                singleLine = true,
                                                enabled = !busy,
                                                modifier = Modifier.weight(1f),
                                            )
                                            OutlinedTextField(
                                                value = contactPhone,
                                                onValueChange = { if (it.length <= 40) contactPhone = it },
                                                label = { Text("联系电话") },
                                                singleLine = true,
                                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                                                enabled = !busy,
                                                modifier = Modifier.weight(1f),
                                            )
                                        }
                                        val categoryChoices = data.optJSONArray("categories")?.entries().orEmpty()
                                            .map { it.field("id") to it.field("label") }
                                        if (categoryChoices.isNotEmpty()) {
                                            ChoiceMenu("互助类别", category, categoryChoices, !busy) { category = it }
                                        }
                                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            OutlinedTextField(
                                                value = hours,
                                                onValueChange = { if (it.length <= 6) hours = it },
                                                label = { Text("预计时长（小时）") },
                                                singleLine = true,
                                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                                enabled = !busy,
                                                modifier = Modifier.weight(1f),
                                            )
                                            OutlinedTextField(
                                                value = location,
                                                onValueChange = { if (it.length <= 160) location = it },
                                                label = { Text("地点") },
                                                singleLine = true,
                                                enabled = !busy,
                                                modifier = Modifier.weight(1f),
                                            )
                                        }
                                        PortalDateChoice("希望在此之前完成", neededBefore, !busy) {
                                            neededBefore = it
                                        }
                                        Button(
                                            onClick = ::submitPublish,
                                            enabled = !busy,
                                            shape = RoundedCornerShape(12.dp),
                                            modifier = Modifier.fillMaxWidth().height(46.dp),
                                        ) { Text("发布到邻里互助") }
                                    }

                                    val mine = data.optJSONArray("mine")?.entries().orEmpty()
                                    if (mine.isNotEmpty()) {
                                        Text("我发布的互助", style = MaterialTheme.typography.titleMedium)
                                        mine.forEach { task ->
                                            val taskId = task.optLong("id")
                                            val status = task.field("status")
                                            PortalCard {
                                                Row(
                                                    Modifier.fillMaxWidth(),
                                                    horizontalArrangement = Arrangement.SpaceBetween,
                                                    verticalAlignment = Alignment.CenterVertically,
                                                ) {
                                                    Text(task.field("title"), style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                                                    StatusPill(task.field("statusLabel"), statusTone(task.field("statusLabel")))
                                                }
                                                MutualTaskMetaRow(task)
                                                if (status == "DONE") {
                                                    Button(
                                                        onClick = { performTaskAction("/mutual/$taskId/confirm", "已确认完成并记入对方互助时长。") },
                                                        enabled = !busy,
                                                        modifier = Modifier.fillMaxWidth(),
                                                    ) { Text("确认完成并记入对方时长") }
                                                } else if (status == "OPEN") {
                                                    OutlinedButton(
                                                        onClick = { performTaskAction("/mutual/$taskId/cancel", "已撤销发布的互助需求。") },
                                                        enabled = !busy,
                                                        modifier = Modifier.fillMaxWidth(),
                                                    ) { Text("撤销发布") }
                                                }
                                            }
                                        }
                                    }
                                }

                                MutualTab.Open -> {
                                    val open = data.optJSONArray("open")?.entries().orEmpty()
                                    if (open.isEmpty()) {
                                        PortalEmptyCard("当前没有待认领的互助需求。")
                                    } else {
                                        open.forEach { task ->
                                            val taskId = task.optLong("id")
                                            PortalCard {
                                                Row(
                                                    Modifier.fillMaxWidth(),
                                                    horizontalArrangement = Arrangement.SpaceBetween,
                                                    verticalAlignment = Alignment.CenterVertically,
                                                ) {
                                                    Text(task.field("title"), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                                                    StatusPill(
                                                        "${String.format(java.util.Locale.ROOT, "%.1f", task.optDouble("hours", 0.0))} 小时",
                                                        PortalTone.Primary,
                                                    )
                                                }
                                                MutualTaskMetaRow(task)
                                                if (task.field("description").isNotBlank()) {
                                                    Text(task.field("description"), style = MaterialTheme.typography.bodyMedium)
                                                }
                                                if (!task.optBoolean("mine", false)) {
                                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                                        Button(
                                                            onClick = {
                                                                performTaskAction(
                                                                    "/mutual/$taskId/claim",
                                                                    "已认领互助，请在完成后点击标记。",
                                                                    nextTab = MutualTab.Claimed,
                                                                )
                                                            },
                                                            enabled = !busy,
                                                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                                                        ) {
                                                            PortalVectorIcon(PortalIconKind.Heart, MaterialTheme.colorScheme.onPrimary, size = 15.dp)
                                                            Spacer(Modifier.width(6.dp))
                                                            Text("我来帮忙")
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }

                                MutualTab.Claimed -> {
                                    val claimed = data.optJSONArray("claimed")?.entries().orEmpty()
                                    if (claimed.isEmpty()) {
                                        PortalEmptyCard("你还没有认领过互助任务，可在「待认领的互助」挑一件顺手的帮忙。")
                                    } else {
                                        claimed.forEach { task ->
                                            val taskId = task.optLong("id")
                                            val status = task.field("status")
                                            PortalCard {
                                                Row(
                                                    Modifier.fillMaxWidth(),
                                                    horizontalArrangement = Arrangement.SpaceBetween,
                                                    verticalAlignment = Alignment.CenterVertically,
                                                ) {
                                                    Text(task.field("title"), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                                                    StatusPill(task.field("statusLabel"), statusTone(task.field("statusLabel")))
                                                }
                                                MutualTaskMetaRow(task)
                                                if (task.field("description").isNotBlank()) {
                                                    Text(
                                                        task.field("description"),
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    )
                                                }
                                                if (status == "CLAIMED" || status == "DONE") {
                                                    Row(
                                                        Modifier.fillMaxWidth(),
                                                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                                                        verticalAlignment = Alignment.CenterVertically,
                                                    ) {
                                                        OutlinedButton(
                                                            onClick = { unclaimConfirmTask = task },
                                                            enabled = !busy,
                                                            colors = ButtonDefaults.outlinedButtonColors(
                                                                contentColor = MaterialTheme.colorScheme.error,
                                                            ),
                                                        ) { Text("取消认领") }
                                                        if (status == "CLAIMED") {
                                                            Button(
                                                                onClick = { performTaskAction("/mutual/$taskId/finish", "已标记帮完，等待发布人确认。") },
                                                                enabled = !busy,
                                                            ) { Text("我已帮完，等待确认") }
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }

                                MutualTab.Gifts -> {
                                    val gifts = data.optJSONObject("gifts")
                                    if (gifts != null) {
                                        PortalCard {
                                            Text("月度互助礼品", style = MaterialTheme.typography.titleMedium)
                                            Text(
                                                "每月按当月帮助邻居累积时长排名，前 ${gifts.optInt("topN", 10)} 名可到社区管理处领取${gifts.field("prize")}。",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                                PortalMetricTile(
                                                    label = "${gifts.field("period")} 本月互助时长",
                                                    value = "${String.format(java.util.Locale.ROOT, "%.1f", gifts.optDouble("monthHours", 0.0))} 小时",
                                                    modifier = Modifier.weight(1f),
                                                    accent = true,
                                                )
                                                val rank = gifts.optInt("monthRank", 0)
                                                val total = gifts.optInt("rankedCount", 0)
                                                PortalMetricTile(
                                                    label = "本月社区排名",
                                                    value = if (rank > 0) "第 $rank / $total 位" else "暂未上榜",
                                                    modifier = Modifier.weight(1f),
                                                )
                                            }
                                            val awards = gifts.optJSONArray("awards")?.entries().orEmpty()
                                            if (awards.isNotEmpty()) {
                                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                                Text("我的获奖记录", style = MaterialTheme.typography.titleSmall)
                                                awards.forEach { award ->
                                                    val claimed = award.optBoolean("claimed", false)
                                                    Row(
                                                        Modifier.fillMaxWidth().padding(vertical = 4.dp),
                                                        horizontalArrangement = Arrangement.SpaceBetween,
                                                        verticalAlignment = Alignment.CenterVertically,
                                                    ) {
                                                        Column(Modifier.weight(1f)) {
                                                            Text(
                                                                "第 ${award.optInt("rankNo")} 名 · ${String.format(java.util.Locale.ROOT, "%.1f", award.optDouble("hours", 0.0))} 小时",
                                                                style = MaterialTheme.typography.titleSmall,
                                                            )
                                                            Text(
                                                                "${award.field("notifiedAt")} 通知",
                                                                style = MaterialTheme.typography.labelSmall,
                                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                            )
                                                        }
                                                        StatusPill(if (claimed) "已领取" else "待领取", if (claimed) PortalTone.Success else PortalTone.Warning)
                                                    }
                                                }
                                            }
                                        }
                                    }

                                    val entries = data.optJSONArray("entries")?.entries().orEmpty()
                                    PortalCard {
                                        Text("时长账本", style = MaterialTheme.typography.titleMedium)
                                        if (entries.isEmpty()) {
                                            Text("暂无时长记录。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        } else {
                                            entries.forEachIndexed { idx, entry ->
                                                if (idx > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                                val hrs = entry.optDouble("hours", 0.0)
                                                val prefix = if (hrs > 0) "+" else ""
                                                Row(
                                                    Modifier.fillMaxWidth().padding(vertical = 4.dp),
                                                    horizontalArrangement = Arrangement.SpaceBetween,
                                                    verticalAlignment = Alignment.CenterVertically,
                                                ) {
                                                    Column(Modifier.weight(1f)) {
                                                        Text(entry.field("note"), style = MaterialTheme.typography.bodyMedium)
                                                        Text(
                                                            entry.field("createdAt"),
                                                            style = MaterialTheme.typography.labelSmall,
                                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                        )
                                                    }
                                                    Text(
                                                        "$prefix${String.format(java.util.Locale.ROOT, "%.1f", hrs)} 小时",
                                                        style = MaterialTheme.typography.titleSmall,
                                                        fontWeight = FontWeight.SemiBold,
                                                        color = MaterialTheme.colorScheme.primary,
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
    }

    unclaimConfirmTask?.let { target ->
        val taskId = target.optLong("id")
        AlertDialog(
            onDismissRequest = { if (!saving) unclaimConfirmTask = null },
            shape = RoundedCornerShape(18.dp),
            title = { Text("确认取消认领") },
            text = { Text("确定要取消认领「${target.field("title")}」吗？取消后将重新回到待认领列表，方便其他邻居接手。") },
            confirmButton = {
                Button(
                    onClick = {
                        unclaimConfirmTask = null
                        performTaskAction(
                            "/mutual/$taskId/unclaim",
                            "已取消认领，该互助已重新开放给邻里。",
                            nextTab = MutualTab.Open,
                        )
                    },
                    enabled = !saving,
                ) { Text("确认取消认领") }
            },
            dismissButton = {
                TextButton(
                    onClick = { unclaimConfirmTask = null },
                    enabled = !saving,
                ) { Text("先保留") }
            },
        )
    }
}

@Composable
private fun MutualTaskMetaRow(task: JSONObject) {
    val author = task.field("authorName")
    val hours = String.format(java.util.Locale.ROOT, "%.1f 小时", task.optDouble("hours", 0.0))
    val contactName = task.field("contactName").ifBlank { author }
    val contactPhone = task.field("contactPhone")
    val contactText = if (contactPhone.isNotBlank()) "$contactName · $contactPhone" else contactName
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        PortalInfoRow("发布人", author)
        PortalInfoRow("联系对接", contactText)
        PortalInfoRow("服务时长", hours)
        PortalInfoRow("服务地点", task.field("location"))
        PortalInfoRow("期望截止", task.field("neededBefore"))
        PortalInfoRow("认领邻居", task.field("claimerName"))
    }
}
