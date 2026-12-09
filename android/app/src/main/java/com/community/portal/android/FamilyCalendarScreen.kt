package com.community.portal.android

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.time.LocalDate
import java.time.YearMonth

private enum class CalendarCategory { MEAL, PET, REPAIR, BILL, MEMO }

private data class CalendarTarget(val category: CalendarCategory, val id: Long) {
    companion object {
        fun from(row: JSONObject): CalendarTarget? {
            val destination = row.optJSONObject("destination") ?: return null
            val category = CalendarCategory.entries.firstOrNull { it.name == destination.field("category") }
                ?: return null
            val id = destination.optLong("id", 0)
            return if (id > 0) CalendarTarget(category, id) else null
        }
    }
}

private data class CalendarFilter(val category: String = "", val subject: String = "", val status: String = "") {
    fun query(month: String, date: String): String = Uri.Builder().path("/calendar").apply {
        listOf("month" to month, "date" to date, "category" to category, "subject" to subject, "status" to status)
            .filter { it.second.isNotBlank() }.forEach { (key, value) -> appendQueryParameter(key, value) }
    }.build().toString()

    fun afterSave() = CalendarFilter(
        category.takeIf { it == CalendarCategory.MEMO.name }.orEmpty(),
        subject.takeIf { it == "self" }.orEmpty(),
    )
}

private enum class MemoMode { Read, Edit, Delete }

private data class MemoDraft(
    val id: Long? = null, val date: String, val title: String = "", val body: String = "", val mode: MemoMode,
) {
    fun json() = JSONObject().put("date", date.trim()).put("title", title).put("body", body)
}

@Composable
internal fun FamilyCalendarScreen(api: AccountApi, onBack: () -> Unit, onExpired: () -> Unit) {
    val scope = rememberCoroutineScope()
    val scroll = rememberScrollState()
    var month by remember { mutableStateOf("") }
    var selected by remember { mutableStateOf("") }
    var view by remember { mutableStateOf<JSONObject?>(null) }
    var applied by remember { mutableStateOf(CalendarFilter()) }
    var filterDraft by remember { mutableStateOf(CalendarFilter()) }
    var monthDraft by remember { mutableStateOf("") }
    var showFilters by remember { mutableStateOf(false) }
    var reload by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var notice by remember { mutableStateOf("") }
    var memo by remember { mutableStateOf<MemoDraft?>(null) }
    var memoError by remember { mutableStateOf("") }
    var createUncertain by remember { mutableStateOf(false) }
    var business by remember { mutableStateOf<CalendarTarget?>(null) }

    fun problem(failure: Exception, fallback: String): String {
        if (failure is CancellationException) throw failure
        if (failure is ApiError && failure.code == "SESSION_EXPIRED") onExpired()
        return if (failure is ApiError) failure.message.orEmpty() else fallback
    }

    fun requestMonth(value: String, date: String = "") {
        if (month != value) view = null
        month = value
        selected = date
        error = ""
        notice = ""
        reload++
    }

    LaunchedEffect(reload) {
        loading = true
        try {
            val new = api.get(applied.query(month, selected))
            view = new
            month = new.field("month")
            monthDraft = month
            selected = new.field("date")
        } catch (failure: Exception) {
            view = null
            error = problem(failure, "暂时无法加载家庭日历，请刷新重试。")
        } finally {
            loading = false
        }
    }

    fun closeMemo() {
        if (saving) return
        if (createUncertain) reload++
        memo = null
        memoError = ""
        createUncertain = false
    }

    fun openEntry(target: CalendarTarget) {
        if (saving || loading) return
        error = ""
        if (target.category != CalendarCategory.MEMO) {
            business = target
            return
        }
        saving = true
        scope.launch {
            try {
                val record = api.get("/calendar/memos/${target.id}")
                memoError = ""
                memo = MemoDraft(record.getLong("id"), record.field("date"), record.field("title"),
                    record.field("body"), MemoMode.Read)
            } catch (failure: Exception) {
                error = problem(failure, "暂时无法读取备忘录，请刷新重试。")
                if (failure is ApiError && failure.status in listOf(403, 404)) reload++
            } finally {
                saving = false
            }
        }
    }

    fun saveMemo(draft: MemoDraft) {
        if (saving || createUncertain) return
        val deleting = draft.mode == MemoMode.Delete
        if (!deleting && runCatching { LocalDate.parse(draft.date.trim()).year in 1..9999 }.getOrDefault(false).not()) {
            memoError = "请选择有效的备忘录日期。"
            return
        }
        saving = true
        memoError = ""
        scope.launch {
            try {
                val path = if (draft.id == null) "/calendar/memos" else "/calendar/memos/${draft.id}"
                val method = if (deleting) "DELETE" else if (draft.id == null) "POST" else "PUT"
                val result = api.send(path, method, if (deleting) JSONObject() else draft.json())
                val date = LocalDate.parse(result.field("date"))
                if (!deleting) {
                    applied = applied.afterSave()
                    filterDraft = applied
                }
                requestMonth(YearMonth.from(date).toString(), date.toString())
                notice = if (deleting) "备忘录已删除。" else "备忘录已保存。"
                memo = null
            } catch (failure: Exception) {
                if (draft.id == null && (failure !is ApiError || failure.status >= 500)) {
                    createUncertain = true
                }
                val explanation = problem(failure, "暂时无法确认操作结果。")
                memoError = if (createUncertain) "无法确认是否已保存。请关闭表单，刷新日历核对后再添加。" else explanation
                if (failure is ApiError && failure.status in listOf(403, 404)) reload++
            } finally {
                saving = false
            }
        }
    }

    val active = business
    if (active != null) {
        val returnToCalendar: () -> Unit = { business = null; reload++ }
        key(active) {
            when (active.category) {
                CalendarCategory.MEAL -> MealScreen(api, returnToCalendar, onExpired, initialOrderId = active.id)
                CalendarCategory.PET -> PetScreen(api, returnToCalendar, onExpired, initialTaskId = active.id)
                CalendarCategory.REPAIR -> RepairScreen(api, false, returnToCalendar, onExpired, initialOrderId = active.id)
                CalendarCategory.BILL -> BillScreen(api, returnToCalendar, onExpired, initialBillId = active.id)
                CalendarCategory.MEMO -> Unit
            }
        }
        return
    }

    BackHandler {
        if (memo != null) closeMemo() else if (!saving) onBack()
    }

    val busy = saving || loading
    Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().imePadding()) {
            PortalTopBar(
                title = "家庭日历",
                backLabel = "工作台",
                onBack = onBack,
                busy = busy,
                actionLabel = "刷新",
                onAction = { error = ""; reload++ },
            )
            Column(
                Modifier.weight(1f)
                    .verticalScroll(scroll)
                    .padding(horizontal = 16.dp, vertical = 14.dp)
                    .navigationBarsPadding(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val headerText = view?.let {
                        val ym = YearMonth.parse(it.field("month"))
                        "${ym.year} 年 ${ym.monthValue} 月"
                    } ?: "家庭日历"
                    Column(Modifier.weight(1f).padding(end = 8.dp)) {
                        Text(headerText, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        view?.let {
                            Text(
                                "本月共 ${it.optInt("count")} 项安排",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    Button(
                        enabled = selected.isNotBlank() && !busy,
                        shape = RoundedCornerShape(12.dp),
                        onClick = {
                            memoError = ""
                            memo = MemoDraft(date = selected, mode = MemoMode.Edit)
                        },
                    ) { Text("＋ 备忘录") }
                }
                if (error.isNotBlank()) PortalBanner(error, isError = true)
                if (notice.isNotBlank()) PortalBanner(notice, isError = false)
                view?.let { current ->
                    val prev = current.field("previous")
                    val next = current.field("next")
                    val thisMonth = current.field("today").take(7)
                    val categoryOptions = current.rows("categories").map { it.field("id") to it.field("label") }
                    val subjectOptions = current.rows("subjects").map { it.field("key") to it.field("label") }
                    val statuses = current.getJSONArray("statuses").let { a -> List(a.length()) { a.getString(it) } }
                    val appliedLabels = listOfNotNull(
                        categoryOptions.firstOrNull { it.first == applied.category }?.second,
                        subjectOptions.firstOrNull { it.first == applied.subject }?.second,
                        applied.status.takeIf { it in statuses },
                    )

                    PortalCard {
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            OutlinedButton(
                                enabled = !busy && prev.isNotBlank(),
                                shape = RoundedCornerShape(10.dp),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                onClick = { requestMonth(prev) },
                            ) { Text("‹ 上月") }
                            TextButton(enabled = !busy, onClick = { requestMonth(thisMonth) }) {
                                Text("回到本月", fontWeight = FontWeight.SemiBold)
                            }
                            OutlinedButton(
                                enabled = !busy && next.isNotBlank(),
                                shape = RoundedCornerShape(10.dp),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                onClick = { requestMonth(next) },
                            ) { Text("下月 ›") }
                        }
                        PortalFadeContent(current.field("month")) { _ ->
                            MonthGrid(current.rows("days"), selected, current.field("today"), !busy) {
                                selected = it
                                notice = ""
                            }
                        }
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (!showFilters && applied != CalendarFilter()) {
                                StatusPill(
                                    if (appliedLabels.isEmpty()) "筛选已应用" else appliedLabels.joinToString(" · "),
                                    PortalTone.Primary,
                                )
                            } else {
                                Spacer(Modifier.width(1.dp))
                            }
                            TextButton(onClick = { showFilters = !showFilters }, enabled = !busy) {
                                Text(if (showFilters) "收起筛选" else "年月与筛选")
                            }
                        }
                    }

                    PortalExpandable(showFilters) {
                        PortalCard {
                            Text("年月与筛选", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                            PortalMonthChoice("年月", monthDraft, !busy) { monthDraft = it }
                            ChoiceMenu("类别", filterDraft.category, listOf("" to "全部类别") + categoryOptions, !busy) {
                                filterDraft = filterDraft.copy(category = it)
                            }
                            ChoiceMenu("对象", filterDraft.subject, listOf("" to "全部对象") + subjectOptions, !busy) {
                                filterDraft = filterDraft.copy(subject = it)
                            }
                            ChoiceMenu("当前状态", filterDraft.status, listOf("" to "全部状态") + statuses.map { it to it }, !busy) {
                                filterDraft = filterDraft.copy(status = it)
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(enabled = !busy, shape = RoundedCornerShape(10.dp), onClick = {
                                    val yearMonth = runCatching { YearMonth.parse(monthDraft.trim()) }.getOrNull()
                                    if (yearMonth == null || yearMonth.year !in 1..9999) error = "请选择有效年月。"
                                    else {
                                        applied = filterDraft
                                        showFilters = false
                                        requestMonth(yearMonth.toString(), selected)
                                    }
                                }) { Text("应用筛选") }
                                OutlinedButton(enabled = !busy, shape = RoundedCornerShape(10.dp), onClick = {
                                    applied = CalendarFilter()
                                    filterDraft = applied
                                    requestMonth(month, selected)
                                }) { Text("清除筛选") }
                            }
                        }
                    }

                    AnimatedContent(
                        targetState = selected,
                        transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(120)) },
                        label = "calendar-agenda",
                    ) { activeDate ->
                        val day = current.rows("days").firstOrNull { it.field("date") == activeDate }
                        val agenda = day?.rows("entries").orEmpty()
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            if (activeDate.isNotBlank()) {
                                val date = LocalDate.parse(activeDate)
                                Text(
                                    "${date.monthValue} 月 ${date.dayOfMonth} 日议程",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                            if (agenda.isEmpty()) {
                                PortalEmptyCard("这天没有符合条件的事项。")
                            }
                            agenda.forEach { row ->
                                val target = CalendarTarget.from(row)
                                val label = categoryOptions.firstOrNull { it.first == target?.category?.name }?.second.orEmpty()
                                val tone = when (target?.category) {
                                    CalendarCategory.MEAL -> PortalTone.Warning
                                    CalendarCategory.PET -> PortalTone.Success
                                    CalendarCategory.BILL -> PortalTone.Danger
                                    CalendarCategory.MEMO -> PortalTone.Neutral
                                    else -> PortalTone.Primary
                                }
                                PortalCard(onClick = if (target != null && !busy) { { openEntry(target) } } else null) {
                                    Row(
                                        Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            row.field("timeLabel"),
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                        if (label.isNotBlank()) StatusPill(label, tone)
                                    }
                                    Text(
                                        row.field("title"),
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                    if (target?.category != CalendarCategory.MEMO) {
                                        val subject = row.getJSONObject("subject").field("label")
                                        val statusLabel = row.field("status")
                                        if (subject.isNotBlank() || statusLabel.isNotBlank()) {
                                            Row(
                                                Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                            ) {
                                                if (subject.isNotBlank()) {
                                                    Text(
                                                        subject,
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                        modifier = Modifier.weight(1f),
                                                    )
                                                }
                                                if (statusLabel.isNotBlank()) {
                                                    StatusPill(statusLabel, statusTone(statusLabel))
                                                }
                                            }
                                        }
                                        if (row.field("nextStep").isNotBlank()) {
                                            Text(row.field("nextStep"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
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

    memo?.let { draft ->
        MemoDialog(draft, saving, createUncertain, memoError, change = { memo = it }, close = ::closeMemo,
            save = { saveMemo(draft) })
    }
}

@Composable
private fun MonthGrid(days: List<JSONObject>, selected: String, today: String, enabled: Boolean,
    select: (String) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth()) {
            listOf("一", "二", "三", "四", "五", "六", "日").forEach { day ->
                Box(Modifier.weight(1f).heightIn(min = 32.dp), contentAlignment = Alignment.Center) {
                    Text("周$day", style = MaterialTheme.typography.labelMedium, maxLines = 1)
                }
            }
        }
        for (week in days.chunked(7)) {
            Row(Modifier.fillMaxWidth()) {
                for (day in week) {
                    val cell = Modifier.weight(1f).heightIn(min = 48.dp).padding(1.dp)
                    if (!day.optBoolean("inMonth")) {
                        Box(cell)
                        continue
                    }
                    val date = day.field("date")
                    val count = day.rows("entries").size
                    val isSelected = date == selected
                    val isToday = date == today
                    val shape = RoundedCornerShape(12.dp)
                    val targetFill = when {
                        isSelected -> colors.primary
                        isToday -> colors.primaryContainer.copy(alpha = 0.55f)
                        else -> colors.surface
                    }
                    val fill by animateColorAsState(targetFill, tween(180), label = "day-fill")
                    val textColor by animateColorAsState(if (isSelected) colors.onPrimary else colors.onSurface, tween(180), label = "day-text")
                    val line = when {
                        isToday -> colors.primary
                        isSelected -> colors.primary
                        else -> colors.outlineVariant.copy(alpha = 0.55f)
                    }
                    Column(
                        cell.clip(shape).background(fill, shape).border(if (isToday) 1.5.dp else 1.dp, line, shape)
                            .selectable(isSelected, enabled = enabled, role = Role.Button, onClick = { select(date) })
                            .semantics { contentDescription = "$date，$count 项" + if (isToday) "，今天" else "" },
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Text(
                            LocalDate.parse(date).dayOfMonth.toString(),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = if (isSelected || isToday) FontWeight.Bold else FontWeight.Medium,
                            color = textColor,
                        )
                        if (count > 0) {
                            Box(
                                Modifier
                                    .padding(top = 2.dp)
                                    .clip(CircleShape)
                                    .background(if (isSelected) colors.onPrimary.copy(alpha = 0.22f) else colors.primaryContainer)
                                    .padding(horizontal = 5.dp, vertical = 1.dp),
                            ) {
                                Text(
                                    count.toString(),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (isSelected) colors.onPrimary else colors.onPrimaryContainer,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MemoDialog(draft: MemoDraft, saving: Boolean, uncertain: Boolean, error: String,
    change: (MemoDraft) -> Unit, close: () -> Unit, save: () -> Unit) {
    val title = when (draft.mode) {
        MemoMode.Read -> "备忘录详情"
        MemoMode.Edit -> if (draft.id == null) "添加备忘录" else "编辑备忘录"
        MemoMode.Delete -> "删除备忘录"
    }
    AlertDialog(onDismissRequest = close, title = { Text(title) }, text = {
        Column(Modifier.heightIn(max = 400.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            when (draft.mode) {
                MemoMode.Read -> {
                    StatusPill("全天 · ${draft.date}", PortalTone.Neutral)
                    Text(draft.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    if (draft.body.isNotBlank()) Text(draft.body, style = MaterialTheme.typography.bodyMedium)
                    OutlinedButton(
                        enabled = !saving,
                        onClick = { change(draft.copy(mode = MemoMode.Delete)) },
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.45f)),
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("删除备忘录") }
                }
                MemoMode.Edit -> {
                    PortalDateChoice("备忘录日期", draft.date, !saving && !uncertain) { change(draft.copy(date = it)) }
                    OutlinedTextField(draft.title, { change(draft.copy(title = it)) }, Modifier.fillMaxWidth(),
                        label = { Text("标题") }, enabled = !saving && !uncertain, singleLine = true)
                    OutlinedTextField(draft.body, { change(draft.copy(body = it)) }, Modifier.fillMaxWidth(),
                        label = { Text("内容（选填）") }, enabled = !saving && !uncertain, minLines = 2, maxLines = 6)
                }
                MemoMode.Delete -> Text("确认删除 ${draft.date} 的「${draft.title}」吗？")
            }
            if (error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error)
        }
    }, confirmButton = {
        when (draft.mode) {
            MemoMode.Read -> Button(enabled = !saving, onClick = { change(draft.copy(mode = MemoMode.Edit)) }) { Text("编辑备忘录") }
            MemoMode.Edit -> Button(enabled = !saving && !uncertain, onClick = save) { Text("保存备忘录") }
            MemoMode.Delete -> Button(
                enabled = !saving,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError,
                ),
                onClick = save,
            ) { Text("确认删除") }
        }
    }, dismissButton = {
        TextButton(enabled = !saving, onClick = {
            if (draft.mode == MemoMode.Delete) change(draft.copy(mode = MemoMode.Read)) else close()
        }) { Text(if (draft.mode == MemoMode.Read) "关闭" else "取消") }
    })
}

private fun JSONObject.rows(key: String): List<JSONObject> = optJSONArray(key)?.entries().orEmpty()
