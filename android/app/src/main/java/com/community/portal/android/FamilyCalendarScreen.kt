package com.community.portal.android

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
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
            memoError = "请选择有效的备忘录日期，格式为 YYYY-MM-DD。"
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
    Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding().padding(horizontal = 16.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            TextButton(onClick = onBack, enabled = !saving) { Text("返回工作台") }
            TextButton(onClick = { error = ""; reload++ }, enabled = !busy) { Text("刷新") }
        }
        HorizontalDivider()
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        Column(Modifier.weight(1f).verticalScroll(scroll).padding(vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically) {
                Text("家庭日历", style = MaterialTheme.typography.titleLarge)
                Button(enabled = selected.isNotBlank() && !busy, onClick = {
                    memoError = ""
                    memo = MemoDraft(date = selected, mode = MemoMode.Edit)
                }) { Text("添加备忘录") }
            }
            if (error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error)
            if (notice.isNotBlank()) Text(notice)
            view?.let { current ->
                val prev = current.field("previous")
                val next = current.field("next")
                val thisMonth = current.field("today").take(7)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    TextButton(enabled = !busy && prev.isNotBlank(), onClick = { requestMonth(prev) }) { Text("上一月") }
                    TextButton(enabled = !busy, onClick = { requestMonth(thisMonth) }) { Text("本月") }
                    TextButton(enabled = !busy && next.isNotBlank(), onClick = { requestMonth(next) }) { Text("下一月") }
                }
                OutlinedButton(onClick = { showFilters = !showFilters }, enabled = !busy) {
                    Text(if (showFilters) "收起年月与筛选" else "年月与筛选")
                }
                val categoryOptions = current.rows("categories").map { it.field("id") to it.field("label") }
                val subjectOptions = current.rows("subjects").map { it.field("key") to it.field("label") }
                val statuses = current.getJSONArray("statuses").let { a -> List(a.length()) { a.getString(it) } }
                val appliedLabels = listOfNotNull(
                    categoryOptions.firstOrNull { it.first == applied.category }?.second,
                    subjectOptions.firstOrNull { it.first == applied.subject }?.second,
                    applied.status.takeIf { it in statuses },
                )
                if (!showFilters && applied != CalendarFilter()) {
                    Text(if (appliedLabels.isEmpty()) "筛选已应用" else "当前筛选 · " + appliedLabels.joinToString(" · "))
                }
                if (showFilters) {
                    OutlinedTextField(monthDraft, { monthDraft = it }, Modifier.fillMaxWidth(), enabled = !busy,
                        label = { Text("年月 YYYY-MM") }, singleLine = true)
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
                        Button(enabled = !busy, onClick = {
                            val yearMonth = runCatching { YearMonth.parse(monthDraft.trim()) }.getOrNull()
                            if (yearMonth == null || yearMonth.year !in 1..9999) error = "请输入有效年月，格式为 YYYY-MM。"
                            else {
                                applied = filterDraft
                                showFilters = false
                                requestMonth(yearMonth.toString(), selected)
                            }
                        }) { Text("应用筛选") }
                        OutlinedButton(enabled = !busy, onClick = {
                            applied = CalendarFilter()
                            filterDraft = applied
                            requestMonth(month, selected)
                        }) { Text("清除筛选") }
                    }
                }
                val display = YearMonth.parse(current.field("month"))
                Text("${display.year} 年 ${display.monthValue} 月 · ${current.optInt("count")} 项",
                    style = MaterialTheme.typography.titleMedium)
                MonthGrid(current.rows("days"), selected, current.field("today"), !busy) {
                    selected = it
                    notice = ""
                }
                val day = current.rows("days").firstOrNull { it.field("date") == selected }
                val agenda = day?.rows("entries").orEmpty()
                if (selected.isNotBlank()) {
                    val date = LocalDate.parse(selected)
                    Text("${date.monthValue} 月 ${date.dayOfMonth} 日议程", style = MaterialTheme.typography.titleLarge)
                }
                if (agenda.isEmpty()) Text("这天没有符合条件的事项。")
                agenda.forEach { row ->
                    val target = CalendarTarget.from(row)
                    val label = categoryOptions.firstOrNull { it.first == target?.category?.name }?.second.orEmpty()
                    OutlinedCard(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            Text(row.field("timeLabel") + " · " + label, style = MaterialTheme.typography.labelMedium)
                            TextButton(onClick = { target?.let(::openEntry) }, enabled = target != null && !busy) {
                                Text(row.field("title"))
                            }
                            if (target?.category != CalendarCategory.MEMO) {
                                val subject = row.getJSONObject("subject").field("label")
                                Text(listOf(subject, row.field("status")).filter { it.isNotBlank() }.joinToString(" · "))
                                if (row.field("nextStep").isNotBlank()) Text(row.field("nextStep"))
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
                Box(Modifier.weight(1f).height(30.dp), contentAlignment = Alignment.Center) {
                    Text("周$day", style = MaterialTheme.typography.labelMedium, maxLines = 1)
                }
            }
        }
        for (week in days.chunked(7)) {
            Row(Modifier.fillMaxWidth()) {
                for (day in week) {
                    val cell = Modifier.weight(1f).height(46.dp).padding(1.dp)
                    if (!day.optBoolean("inMonth")) {
                        Box(cell)
                        continue
                    }
                    val date = day.field("date")
                    val count = day.rows("entries").size
                    val isSelected = date == selected
                    val isToday = date == today
                    val shape = MaterialTheme.shapes.small
                    val fill = if (isSelected) colors.primaryContainer else colors.surface
                    val line = if (isToday) colors.primary else colors.outlineVariant
                    Column(cell.background(fill, shape).border(if (isToday) 2.dp else 1.dp, line, shape)
                        .selectable(isSelected, enabled = enabled, role = Role.Button, onClick = { select(date) })
                        .semantics { contentDescription = "$date，$count 项" + if (isToday) "，今天" else "" },
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center) {
                        Text(LocalDate.parse(date).dayOfMonth.toString(), style = MaterialTheme.typography.labelLarge)
                        if (count > 0) Text(count.toString(), style = MaterialTheme.typography.labelSmall,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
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
                    Text(draft.date + " · 全天")
                    Text(draft.title, style = MaterialTheme.typography.titleMedium)
                    if (draft.body.isNotBlank()) Text(draft.body)
                }
                MemoMode.Edit -> {
                    OutlinedTextField(draft.date, { change(draft.copy(date = it)) }, Modifier.fillMaxWidth(),
                        label = { Text("日期 YYYY-MM-DD") }, enabled = !saving && !uncertain, singleLine = true)
                    OutlinedTextField(draft.title, { change(draft.copy(title = it)) }, Modifier.fillMaxWidth(),
                        label = { Text("标题") }, enabled = !saving && !uncertain, singleLine = true)
                    OutlinedTextField(draft.body, { change(draft.copy(body = it)) }, Modifier.fillMaxWidth(),
                        label = { Text("内容（选填）") }, enabled = !saving && !uncertain, minLines = 2, maxLines = 6)
                }
                MemoMode.Delete -> Text("删除 ${draft.date} 的「${draft.title}」？")
            }
            if (error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error)
        }
    }, confirmButton = {
        when (draft.mode) {
            MemoMode.Read -> Button(enabled = !saving, onClick = { change(draft.copy(mode = MemoMode.Edit)) }) { Text("编辑备忘录") }
            MemoMode.Edit -> Button(enabled = !saving && !uncertain, onClick = save) { Text("保存备忘录") }
            MemoMode.Delete -> Button(enabled = !saving, onClick = save) { Text("确认删除") }
        }
    }, dismissButton = {
        if (draft.mode == MemoMode.Read) {
            TextButton(enabled = !saving, onClick = { change(draft.copy(mode = MemoMode.Delete)) }) { Text("删除备忘录") }
        }
        TextButton(enabled = !saving, onClick = {
            if (draft.id != null && draft.mode != MemoMode.Read) change(draft.copy(mode = MemoMode.Read)) else close()
        }) { Text(if (draft.mode == MemoMode.Read) "关闭" else "取消") }
    })
}

private fun JSONObject.rows(key: String): List<JSONObject> = optJSONArray(key)?.entries().orEmpty()
