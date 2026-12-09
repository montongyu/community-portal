package com.community.portal.android

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.time.YearMonth

@Composable
internal fun AdminCommunityMapScreen(
    api: AccountApi,
    onBack: () -> Unit,
    onExpired: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val scroll = rememberScrollState()
    var windowDays by rememberSaveable { mutableIntStateOf(14) }
    var snapshot by remember { mutableStateOf<JSONObject?>(null) }
    var zoneDetail by remember { mutableStateOf<JSONObject?>(null) }
    var loadingZone by remember { mutableStateOf(false) }
    var reload by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }

    fun problem(failure: Exception, fallback: String = "暂时无法加载楼栋服务分布。"): String {
        if (failure is CancellationException) throw failure
        if (failure is ApiError && failure.code == "SESSION_EXPIRED") onExpired()
        return if (failure is ApiError) failure.message.orEmpty() else fallback
    }

    BackHandler {
        if (zoneDetail != null) zoneDetail = null else onBack()
    }

    LaunchedEffect(windowDays, reload) {
        loading = true
        error = ""
        try {
            snapshot = api.get("/admin/community-map?days=$windowDays")
        } catch (failure: Exception) {
            error = problem(failure)
        } finally {
            loading = false
        }
    }

    Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            PortalTopBar(
                title = "楼栋服务分布",
                backLabel = "工作台",
                onBack = onBack,
                busy = loading,
                actionLabel = "刷新",
                onAction = { error = ""; reload++ },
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

                PortalSegmentedTabs(
                    options = listOf(7 to "近 7 天", 14 to "近 14 天", 30 to "近 30 天"),
                    selected = windowDays,
                    onSelect = { windowDays = it },
                    enabled = !loading,
                )

                PortalTabContent(windowDays) { _ ->
                    val data = snapshot
                    if (data == null) {
                        if (!loading) PortalEmptyCard("暂无楼栋服务分布数据。")
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            PortalCard {
                                Row(
                                    Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text("各业务总览", style = MaterialTheme.typography.titleMedium)
                                    StatusPill("共 ${data.optInt("total", 0)} 件", PortalTone.Primary)
                                }
                                val metrics = data.optJSONArray("metrics")?.entries().orEmpty()
                                metrics.forEach { bar ->
                                    val count = bar.optInt("count", 0)
                                    val percent = bar.optInt("percent", 0).coerceIn(0, 100)
                                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Row(
                                            Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                        ) {
                                            Text(bar.field("label"), style = MaterialTheme.typography.bodySmall)
                                            Text("$count", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                                        }
                                        Box(
                                            Modifier
                                                .fillMaxWidth()
                                                .height(8.dp)
                                                .clip(RoundedCornerShape(999.dp))
                                                .background(MaterialTheme.colorScheme.surfaceVariant),
                                        ) {
                                            if (percent > 0) {
                                                Box(
                                                    Modifier
                                                        .fillMaxWidth(percent / 100f)
                                                        .fillMaxHeight()
                                                        .clip(RoundedCornerShape(999.dp))
                                                        .background(MaterialTheme.colorScheme.primary),
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            Text("楼栋热力分区（点击查看近 $windowDays 天明细）", style = MaterialTheme.typography.titleMedium)
                            val zones = data.optJSONArray("zones")?.entries().orEmpty()
                            if (zones.isEmpty()) {
                                PortalEmptyCard("统计窗口内暂无楼栋工单分布。")
                            } else {
                                zones.chunked(2).forEach { pair ->
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                        pair.forEach { zone ->
                                            val heat = zone.field("heat")
                                            val tone = when (heat) {
                                                "peak" -> PortalTone.Danger
                                                "high" -> PortalTone.Warning
                                                "medium" -> PortalTone.Primary
                                                "low" -> PortalTone.Success
                                                else -> PortalTone.Neutral
                                            }
                                            PortalCard(
                                                modifier = Modifier.weight(1f),
                                                onClick = {
                                                    if (!loadingZone) {
                                                        val code = zone.field("code")
                                                        loadingZone = true
                                                        scope.launch {
                                                            try {
                                                                zoneDetail = api.get("/admin/community-map/zones/$code?days=$windowDays")
                                                            } catch (failure: Exception) {
                                                                error = problem(failure)
                                                            } finally {
                                                                loadingZone = false
                                                            }
                                                        }
                                                    }
                                                },
                                            ) {
                                                Row(
                                                    Modifier.fillMaxWidth(),
                                                    horizontalArrangement = Arrangement.SpaceBetween,
                                                    verticalAlignment = Alignment.CenterVertically,
                                                ) {
                                                    Text(
                                                        zone.field("label"),
                                                        style = MaterialTheme.typography.titleSmall,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                        modifier = Modifier.weight(1f),
                                                    )
                                                    StatusPill("${zone.optInt("total", 0)}", tone)
                                                }
                                                Text(
                                                    "修 ${zone.optInt("repair")} · 餐 ${zone.optInt("meal")} · 护 ${zone.optInt("care")} · 异 ${zone.optInt("incident")}",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                )
                                            }
                                        }
                                        if (pair.size == 1) Spacer(Modifier.weight(1f))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    zoneDetail?.let { detail ->
        val events = detail.optJSONArray("events")?.entries().orEmpty()
        AlertDialog(
            onDismissRequest = { zoneDetail = null },
            shape = RoundedCornerShape(18.dp),
            title = { Text("${detail.field("zoneLabel")} · 近期服务明细") },
            text = {
                Column(
                    Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (events.isEmpty()) {
                        Text("近 $windowDays 天暂无服务记录。", style = MaterialTheme.typography.bodySmall)
                    } else {
                        events.forEachIndexed { idx, ev ->
                            if (idx > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text("${ev.field("kindLabel")} #${ev.optLong("refId")}", style = MaterialTheme.typography.labelLarge)
                                    Text(ev.field("happenedAt"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { zoneDetail = null }) { Text("关闭") }
            },
        )
    }
}

@Composable
internal fun AdminMutualGiftsScreen(
    api: AccountApi,
    onBack: () -> Unit,
    onExpired: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val scroll = rememberScrollState()
    var period by rememberSaveable { mutableStateOf(YearMonth.now().toString()) }
    var board by remember { mutableStateOf<JSONObject?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var notice by remember { mutableStateOf("") }

    fun problem(failure: Exception, fallback: String = "暂时无法加载互助礼品数据。"): String {
        if (failure is CancellationException) throw failure
        if (failure is ApiError && failure.code == "SESSION_EXPIRED") onExpired()
        return if (failure is ApiError) failure.message.orEmpty() else fallback
    }

    fun shiftMonth(delta: Long) {
        runCatching { YearMonth.parse(period).plusMonths(delta).toString() }.getOrNull()?.let {
            period = it
        }
    }

    BackHandler { if (!saving) onBack() }

    LaunchedEffect(period, reload) {
        loading = true
        error = ""
        try {
            board = api.get("/admin/mutual?period=$period")
        } catch (failure: Exception) {
            error = problem(failure)
        } finally {
            loading = false
        }
    }

    fun issueAwards() {
        if (saving) return
        saving = true
        error = ""
        notice = ""
        scope.launch {
            try {
                val res = api.send(
                    "/admin/mutual/gifts/issue",
                    "POST",
                    JSONObject().put("period", period).put("topN", 5).put("prize", "社区生活小礼品"),
                )
                board = res
                val count = res.optInt("awardedCount", 0)
                notice = if (count > 0) "已固定 $period 前 $count 名排行并发送礼品领取提醒。" else "该月份排行已固定并发送过提醒。"
            } catch (failure: Exception) {
                error = problem(failure)
            } finally {
                saving = false
            }
        }
    }

    fun toggleClaimed(awardId: Long) {
        if (saving) return
        saving = true
        error = ""
        notice = ""
        scope.launch {
            try {
                board = api.send("/admin/mutual/gifts/$awardId/toggle?period=$period", "POST")
                notice = "礼品领取状态已更新。"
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
                title = "互助礼品发放",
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

                val data = board
                val rows = data?.optJSONArray("rows")?.entries().orEmpty()
                val published = data?.optJSONObject("published")
                val locked = data?.optBoolean("locked", published != null) ?: false

                PortalCard {
                    Text("统计月份", style = MaterialTheme.typography.titleMedium)
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        OutlinedButton(onClick = { shiftMonth(-1) }, enabled = !busy) { Text("上一月") }
                        Text(period, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        OutlinedButton(onClick = { shiftMonth(1) }, enabled = !busy) { Text("下一月") }
                    }
                    if (!locked) {
                        Button(
                            onClick = ::issueAwards,
                            enabled = !busy && rows.isNotEmpty(),
                            modifier = Modifier.fillMaxWidth().height(46.dp),
                        ) {
                            PortalVectorIcon(PortalIconKind.Gift, MaterialTheme.colorScheme.onPrimary, size = 16.dp)
                            Spacer(Modifier.width(6.dp))
                            Text("向前五名发送礼品领取提醒")
                        }
                    } else {
                        OutlinedButton(
                            onClick = {},
                            enabled = false,
                            modifier = Modifier.fillMaxWidth().height(44.dp),
                        ) {
                            Text("已向前五名发送领取提醒")
                        }
                    }
                }

                if (data != null) {
                    PortalCard {
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("$period 当月排行（${rows.size} 人）", style = MaterialTheme.typography.titleMedium)
                            StatusPill(
                                text = if (locked) "已固定前 ${published?.optInt("topN", 5) ?: 5} 名" else "月末自动固定",
                                tone = if (locked) PortalTone.Success else PortalTone.Neutral,
                            )
                        }
                        if (locked && published != null) {
                            Text(
                                "已于 ${published.field("createdAt")} 锁定前 ${published.optInt("topN", 5)} 名并发送提醒，点击右侧按钮可切换领取状态。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        } else {
                            Text(
                                "每月月末系统将自动固定前五名并发送领取提醒，管理员也可点击上方按钮提前固定；未进入前五名显示 -。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (rows.isEmpty()) {
                            PortalEmptyCard("该月份暂无已确认的互助记录。")
                        } else {
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                            rows.forEachIndexed { idx, row ->
                                if (idx > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                val hasAward = !row.isNull("awardId") && row.optLong("awardId", 0L) > 0L
                                val awardId = row.optLong("awardId", 0L)
                                val claimed = row.optBoolean("claimed", false)
                                Row(
                                    Modifier.fillMaxWidth().padding(vertical = 6.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            "${row.optInt("rank")} · ${row.field("name")}",
                                            style = MaterialTheme.typography.titleSmall,
                                        )
                                        Text(
                                            "${String.format(java.util.Locale.ROOT, "%.1f", row.optDouble("hours", 0.0))} 小时",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    if (hasAward) {
                                        val pillTone = if (claimed) PortalTone.Success else PortalTone.Warning
                                        val claimedAt = row.field("claimedAt")
                                        val shortTime = if (claimedAt.length >= 16) claimedAt.substring(5, 16) else claimedAt
                                        Surface(
                                            onClick = { toggleClaimed(awardId) },
                                            enabled = !busy,
                                            shape = RoundedCornerShape(999.dp),
                                            color = pillTone.backgroundColor(),
                                            border = androidx.compose.foundation.BorderStroke(1.dp, pillTone.contentColor().copy(alpha = 0.4f)),
                                        ) {
                                            Text(
                                                text = if (claimed) "已领取 $shortTime" else "待领取",
                                                color = pillTone.contentColor(),
                                                style = MaterialTheme.typography.labelMedium,
                                                fontWeight = FontWeight.SemiBold,
                                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                            )
                                        }
                                    } else {
                                        Text(
                                            "-",
                                            style = MaterialTheme.typography.titleSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.padding(horizontal = 12.dp),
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
