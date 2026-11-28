package com.community.portal.android

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val dateLabel = DateTimeFormatter.ofPattern("uuuu年M月d日", Locale.SIMPLIFIED_CHINESE)
private val monthLabel = DateTimeFormatter.ofPattern("uuuu年M月", Locale.SIMPLIFIED_CHINESE)
private val portalZone = ZoneId.of("Asia/Singapore")
private const val millisPerDay = 86_400_000L

internal fun portalToday(): LocalDate = LocalDate.now(portalZone)

private val hours = clockChoices(24)
private val minutes = clockChoices(60)

private fun clockChoices(count: Int) = List(count) { index ->
    val value = index.toString().padStart(2, '0')
    value to value
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PortalDateChoice(label: String, value: String, enabled: Boolean,
    earliest: LocalDate? = null, latest: LocalDate? = null, choose: (String) -> Unit) {
    var showing by rememberSaveable { mutableStateOf(false) }
    val date = remember(value) { runCatching { LocalDate.parse(value) }.getOrNull() }
    PortalSelectTrigger(label, date?.format(dateLabel), enabled, showing, { showing = true },
        placeholder = "打开日历选择") { ink -> PortalVectorIcon(PortalIconKind.Calendar, ink) }

    if (showing) {
        val first = earliest ?: LocalDate.of(1, 1, 1)
        val last = latest ?: LocalDate.of(9999, 12, 31)
        val selected = date?.takeIf { it in first..last }?.toEpochDay()?.times(millisPerDay)
        val picker = remember(first, last, selected) {
            DatePickerState(
                locale = Locale.SIMPLIFIED_CHINESE,
                initialSelectedDateMillis = selected,
                initialDisplayedMonthMillis = selected ?: portalToday().coerceIn(first, last).toEpochDay() * millisPerDay,
                yearRange = first.year..last.year,
                selectableDates = object : SelectableDates {
                    override fun isSelectableDate(utcTimeMillis: Long): Boolean =
                        LocalDate.ofEpochDay(utcTimeMillis / millisPerDay) in first..last
                },
            )
        }
        DatePickerDialog(
            onDismissRequest = { showing = false },
            confirmButton = {
                TextButton(enabled = picker.selectedDateMillis != null, onClick = {
                    picker.selectedDateMillis?.let { choose(LocalDate.ofEpochDay(it / millisPerDay).toString()) }
                    showing = false
                }) { Text("确定") }
            },
            dismissButton = { TextButton(onClick = { showing = false }) { Text("取消") } },
        ) {
            DatePicker(
                state = picker,
                title = {
                    Text("选择$label", Modifier.padding(start = 24.dp, top = 16.dp),
                        style = MaterialTheme.typography.titleSmall)
                },
                headline = {
                    val selectedDate = picker.selectedDateMillis?.let { LocalDate.ofEpochDay(it / millisPerDay) }
                    Text(selectedDate?.format(dateLabel) ?: "请选择日期", Modifier.padding(horizontal = 24.dp),
                        style = MaterialTheme.typography.headlineMedium)
                },
                showModeToggle = false,
            )
        }
    }
}

@Composable
internal fun PortalTimeChoice(label: String, value: String, enabled: Boolean, choose: (String) -> Unit) {
    val hour = value.substringBefore(':').takeIf { it.length == 2 }.orEmpty()
    val minute = value.substringAfter(':', "").substringBefore(':').takeIf { it.length == 2 }.orEmpty()
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ChoiceMenu("$label · 小时", hour, hours, enabled, Modifier.weight(1f)) {
            choose("$it:" + minute.ifBlank { "00" })
        }
        ChoiceMenu("$label · 分钟", minute, minutes, enabled, Modifier.weight(1f)) {
            choose(hour.ifBlank { "00" } + ":$it")
        }
    }
}

internal data class PortalDateTimeInput(val date: String = "", val time: String = "") {
    fun timestamp(): LocalDateTime? = runCatching { LocalDate.parse(date).atTime(LocalTime.parse(time)) }.getOrNull()
}

@Composable
internal fun PortalDateTimeChoice(label: String, value: PortalDateTimeInput, enabled: Boolean,
    choose: (PortalDateTimeInput) -> Unit) {
    PortalDateChoice("${label}日期", value.date, enabled) { choose(value.copy(date = it)) }
    PortalTimeChoice("${label}时间", value.time, enabled) { choose(value.copy(time = it)) }
}

@Composable
internal fun PortalMonthChoice(label: String, value: String, enabled: Boolean, clearable: Boolean = false,
    choose: (String) -> Unit) {
    var showing by rememberSaveable { mutableStateOf(false) }
    val month = remember(value) { runCatching { YearMonth.parse(value) }.getOrNull() }
    val current = month ?: YearMonth.from(portalToday())
    PortalSelectTrigger(label, month?.format(monthLabel), enabled, showing, { showing = true },
        placeholder = if (clearable) "全部月份" else "选择年月") { ink -> PortalVectorIcon(PortalIconKind.Calendar, ink) }

    if (showing) {
        var year by rememberSaveable(current) { mutableIntStateOf(current.year) }
        val colors = MaterialTheme.colorScheme
        val todayMonth = YearMonth.from(portalToday())
        AlertDialog(
            onDismissRequest = { showing = false },
            shape = RoundedCornerShape(18.dp),
            title = { Text("选择$label") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        OutlinedButton(
                            onClick = { if (year > 1) year-- },
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                        ) { Text("‹ 上一年") }
                        Text("$year 年", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        OutlinedButton(
                            onClick = { if (year < 9999) year++ },
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                        ) { Text("下一年 ›") }
                    }
                    for (row in 0..3) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            for (col in 1..3) {
                                val m = row * 3 + col
                                val selected = month?.year == year && month.monthValue == m
                                val isCurrent = todayMonth.year == year && todayMonth.monthValue == m
                                Surface(
                                    onClick = {
                                        choose(YearMonth.of(year, m).toString())
                                        showing = false
                                    },
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(10.dp),
                                    color = if (selected) colors.primaryContainer else colors.surface,
                                    border = BorderStroke(
                                        if (selected) 1.5.dp else 1.dp,
                                        if (selected || isCurrent) colors.primary else colors.outlineVariant,
                                    ),
                                ) {
                                    Box(
                                        modifier = Modifier.padding(vertical = 10.dp),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text(
                                            "$m 月",
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                            color = if (selected) colors.onPrimaryContainer else colors.onSurface,
                                        )
                                    }
                                }
                            }
                        }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        TextButton(onClick = {
                            choose(todayMonth.toString())
                            showing = false
                        }) { Text("本月") }
                        if (clearable && month != null) {
                            TextButton(onClick = { choose(""); showing = false }) { Text("清除月份") }
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { showing = false }) { Text("取消") } },
        )
    }
}
