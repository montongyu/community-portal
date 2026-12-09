package com.community.portal.android

import android.Manifest
import android.os.Build
import android.speech.tts.TextToSpeech
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.math.BigDecimal
import java.util.Locale

private enum class HealthTab(val label: String) {
    Today("今日用药"),
    Plan("用药计划"),
    Vitals("血压与血糖"),
    History("体征记录"),
}

@Composable
internal fun HealthScreen(
    api: AccountApi,
    onBack: () -> Unit,
    onExpired: () -> Unit,
    initialTab: String = "today",
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val scroll = rememberScrollState()
    val elderMode = LocalElderMode.current

    var activeTab by rememberSaveable(initialTab) {
        mutableStateOf(
            when (initialTab.lowercase(Locale.ROOT)) {
                "plan" -> HealthTab.Plan
                "vitals" -> HealthTab.Vitals
                "history" -> HealthTab.History
                else -> HealthTab.Today
            },
        )
    }
    var board by remember { mutableStateOf<JSONObject?>(null) }
    var selectedMemberId by rememberSaveable { mutableStateOf<Long?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var notice by remember { mutableStateOf("") }
    var pendingDeletePlan by remember { mutableStateOf<Pair<Long, String>?>(null) }
    var showReminderSettings by remember { mutableStateOf(false) }
    var showAddPlan by rememberSaveable { mutableStateOf(false) }

    // Medication plan form state
    var medicineName by rememberSaveable { mutableStateOf("") }
    var dosage by rememberSaveable { mutableStateOf("") }
    var mealTiming by rememberSaveable { mutableStateOf("AFTER_MEAL") }
    var remindTime by rememberSaveable { mutableStateOf("08:00") }
    var endDate by rememberSaveable { mutableStateOf("") }
    var planNote by rememberSaveable { mutableStateOf("") }

    // Vitals form & history filter state
    var historyFilter by rememberSaveable { mutableStateOf("ALL") }
    var systolicText by rememberSaveable { mutableStateOf("") }
    var diastolicText by rememberSaveable { mutableStateOf("") }
    var heartRateText by rememberSaveable { mutableStateOf("") }
    var bpNote by rememberSaveable { mutableStateOf("") }
    var glucoseMmolText by rememberSaveable { mutableStateOf("") }
    var glucoseTiming by rememberSaveable { mutableStateOf("FASTING") }
    var glucoseNote by rememberSaveable { mutableStateOf("") }

    // TTS & local reminder permission state
    var ttsReady by remember { mutableStateOf(false) }
    val tts = remember(context) {
        var instance: TextToSpeech? = null
        instance = TextToSpeech(context) { status ->
            if (status == TextToSpeech.SUCCESS) {
                val res = instance?.setLanguage(Locale.SIMPLIFIED_CHINESE)
                if (res != TextToSpeech.LANG_MISSING_DATA && res != TextToSpeech.LANG_NOT_SUPPORTED) {
                    instance?.setSpeechRate(0.90f)
                    ttsReady = true
                }
            }
        }
        instance
    }
    DisposableEffect(tts) {
        onDispose {
            runCatching {
                tts.stop()
                tts.shutdown()
            }
        }
    }

    var notificationGranted by remember { mutableStateOf(hasNotificationPermission(context)) }
    var pendingTestNotice by remember { mutableStateOf(false) }
    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        notificationGranted = granted || hasNotificationPermission(context)
        if (notificationGranted) {
            val plans = board?.optJSONArray("plans")?.entries().orEmpty()
            val count = scheduleMedicationReminders(context, plans)
            if (pendingTestNotice) {
                pendingTestNotice = false
                showMedicationNotificationNow(context, 99999L, "测试提醒药品", "1 片", "餐后服用", "现在")
                notice = "已发送测试服药通知（请查看手机顶部通知栏），并同步 $count 项每日提醒。"
            } else {
                notice = if (count > 0) {
                    "已开启手机通知权限，并同步 $count 项每日服药提醒。"
                } else {
                    "已开启手机通知权限。"
                }
            }
        } else {
            pendingTestNotice = false
            error = "未授予通知权限，无法在锁屏或后台弹出吃药提醒。"
        }
    }

    fun problem(failure: Exception, fallback: String = "暂时无法连接服务器，请稍后重试。"): String {
        if (failure is CancellationException) throw failure
        if (failure is ApiError && failure.code == "SESSION_EXPIRED") onExpired()
        return if (failure is ApiError) failure.message.orEmpty().ifBlank { fallback } else fallback
    }

    fun applyLoadedBoard(loaded: JSONObject) {
        board = loaded
        selectedMemberId = if (loaded.isNull("selectedMemberId")) null
        else loaded.optLong("selectedMemberId", 0L).takeIf { it > 0L }
        if (hasNotificationPermission(context)) {
            notificationGranted = true
            scheduleMedicationReminders(context, loaded.optJSONArray("plans")?.entries().orEmpty())
        }
    }

    BackHandler(onBack = onBack)

    LaunchedEffect(reload, selectedMemberId) {
        loading = true
        error = ""
        try {
            val path = if (selectedMemberId != null) "/health?member=$selectedMemberId" else "/health"
            applyLoadedBoard(api.get(path))
        } catch (failure: Exception) {
            error = problem(failure, "暂时无法加载健康与用药档案，请刷新重试。")
        } finally {
            loading = false
        }
    }

    fun speakTodaySummary(data: JSONObject) {
        val doses = data.optJSONArray("todayDoses")?.entries().orEmpty()
        val pending = doses.filter { !it.optBoolean("taken", false) }
        val speech = buildString {
            val who = data.field("selectedMemberName").ifBlank { "您" }
            if (doses.isEmpty()) {
                append("${who}当前还没有启用的每日用药计划。")
            } else if (pending.isEmpty()) {
                append("${who}今天的 ${doses.size} 项用药已全部完成，请继续保持。")
            } else {
                append("${who}今日还有 ${pending.size} 项待服药品。")
                pending.forEach { dose ->
                    append(dose.field("periodLabel"))
                    append(dose.field("remindTime"))
                    append("，")
                    append(dose.field("mealTimingLabel"))
                    append("服用")
                    append(dose.field("medicineName"))
                    val doseAmount = dose.field("dosage")
                    if (doseAmount.isNotBlank()) append(doseAmount)
                    append("。")
                }
            }
            data.optJSONObject("latestBp")?.let { bp ->
                append("最近一次血压为高压 ${bp.optInt("systolic")}，低压 ${bp.optInt("diastolic")}，属于${bp.field("levelLabel")}。")
            }
        }
        if (!ttsReady) {
            error = "当前设备语音播报引擎未就绪，请检查系统文字转语音设置。"
            return
        }
        error = ""
        tts.speak(speech, TextToSpeech.QUEUE_FLUSH, null, "health-today-summary")
        notice = "正在语音播报今日用药与血压概况。"
    }

    fun toggleDose(planId: Long, targetTaken: Boolean) {
        if (saving) return
        saving = true
        error = ""
        notice = ""
        scope.launch {
            try {
                val payload = JSONObject().put("taken", targetTaken)
                selectedMemberId?.let { payload.put("memberItemId", it) }
                val updated = api.send("/health/medications/$planId/dose", "POST", payload)
                applyLoadedBoard(updated)
                notice = updated.field("message").ifBlank {
                    if (targetTaken) "已记录今日服药完成。" else "已撤销今日服药打卡。"
                }
            } catch (failure: Exception) {
                error = problem(failure)
            } finally {
                saving = false
            }
        }
    }

    fun submitPlan() {
        if (saving) return
        if (medicineName.isBlank() || dosage.isBlank() || remindTime.isBlank()) {
            error = "请填写药品名称、每次剂量并选择提醒时间。"
            return
        }
        saving = true
        error = ""
        notice = ""
        scope.launch {
            try {
                val payload = JSONObject()
                    .put("medicineName", medicineName.trim())
                    .put("dosage", dosage.trim())
                    .put("mealTiming", mealTiming)
                    .put("remindTime", remindTime.trim())
                    .put("endDate", endDate.trim())
                    .put("note", planNote.trim())
                selectedMemberId?.let { payload.put("memberItemId", it) }
                val updated = api.send("/health/medications", "POST", payload)
                applyLoadedBoard(updated)
                medicineName = ""
                dosage = ""
                planNote = ""
                endDate = ""
                notice = updated.field("message").ifBlank { "已新增每日服药提醒计划。" }
            } catch (failure: Exception) {
                error = problem(failure)
            } finally {
                saving = false
            }
        }
    }

    fun togglePlanActive(planId: Long) {
        if (saving) return
        saving = true
        error = ""
        notice = ""
        scope.launch {
            try {
                val suffix = selectedMemberId?.let { "?member=$it" }.orEmpty()
                val updated = api.send("/health/medications/$planId/toggle-active$suffix", "POST")
                applyLoadedBoard(updated)
                notice = updated.field("message").ifBlank { "已更新用药计划状态。" }
            } catch (failure: Exception) {
                error = problem(failure)
            } finally {
                saving = false
            }
        }
    }

    fun deletePlan(planId: Long) {
        if (saving) return
        saving = true
        error = ""
        notice = ""
        scope.launch {
            try {
                val suffix = selectedMemberId?.let { "?member=$it" }.orEmpty()
                val updated = api.send("/health/medications/$planId/delete$suffix", "POST")
                applyLoadedBoard(updated)
                notice = updated.field("message").ifBlank { "已删除该用药计划。" }
            } catch (failure: Exception) {
                error = problem(failure)
            } finally {
                saving = false
            }
        }
    }

    fun submitBloodPressure() {
        if (saving) return
        val sys = systolicText.trim().toIntOrNull()
        val dia = diastolicText.trim().toIntOrNull()
        val hr = heartRateText.trim().takeIf { it.isNotBlank() }?.toIntOrNull()
        if (sys == null || dia == null) {
            error = "请准确填写收缩压（高压）和舒张压（低压）。"
            return
        }
        saving = true
        error = ""
        notice = ""
        scope.launch {
            try {
                val payload = JSONObject()
                    .put("kind", "BLOOD_PRESSURE")
                    .put("systolic", sys)
                    .put("diastolic", dia)
                    .put("note", bpNote.trim())
                if (hr != null) payload.put("heartRate", hr)
                selectedMemberId?.let { payload.put("memberItemId", it) }
                val updated = api.send("/health/vitals", "POST", payload)
                applyLoadedBoard(updated)
                systolicText = ""
                diastolicText = ""
                heartRateText = ""
                bpNote = ""
                notice = updated.field("message").ifBlank { "已记录本次血压数值。" }
            } catch (failure: Exception) {
                error = problem(failure)
            } finally {
                saving = false
            }
        }
    }

    fun submitBloodGlucose() {
        if (saving) return
        val mmol = runCatching { BigDecimal(glucoseMmolText.trim()) }.getOrNull()
        if (mmol == null) {
            error = "请输入有效的血糖数值（单位 mmol/L，例如 5.8）。"
            return
        }
        saving = true
        error = ""
        notice = ""
        scope.launch {
            try {
                val payload = JSONObject()
                    .put("kind", "BLOOD_GLUCOSE")
                    .put("glucoseMmol", mmol)
                    .put("glucoseTiming", glucoseTiming)
                    .put("note", glucoseNote.trim())
                selectedMemberId?.let { payload.put("memberItemId", it) }
                val updated = api.send("/health/vitals", "POST", payload)
                applyLoadedBoard(updated)
                glucoseMmolText = ""
                glucoseNote = ""
                notice = updated.field("message").ifBlank { "已记录本次血糖数值。" }
            } catch (failure: Exception) {
                error = problem(failure)
            } finally {
                saving = false
            }
        }
    }

    val busy = loading || saving
    val actionHeight = if (elderMode) 54.dp else 46.dp

    Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().imePadding()) {
            PortalTopBar(
                title = "健康与用药守护",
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
                    val members = data.optJSONArray("members")?.entries().orEmpty()
                    val memberChoices = members.map { item ->
                        val key = if (item.isNull("itemId")) ""
                        else item.optLong("itemId", 0L).takeIf { it > 0L }?.toString().orEmpty()
                        key to item.field("label")
                    }
                    val latestBp = data.optJSONObject("latestBp")
                    val latestGlucose = data.optJSONObject("latestGlucose")
                    val memberName = data.field("selectedMemberName").ifBlank { "当前家庭成员" }

                    if (memberChoices.size > 1) {
                        PortalCard {
                            ChoiceMenu(
                                label = "当前守护家人",
                                selected = selectedMemberId?.toString().orEmpty(),
                                choices = memberChoices,
                                enabled = !busy,
                            ) { chosen ->
                                val nextId = chosen.toLongOrNull()?.takeIf { it > 0L }
                                if (nextId != selectedMemberId) {
                                    selectedMemberId = nextId
                                    notice = ""
                                    error = ""
                                }
                            }
                        }
                    }

                    PortalHeroBannerCard {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = "健康与用药守护",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = Color.White.copy(alpha = 0.84f),
                                )
                                Text(
                                    text = memberName,
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = Color.White.copy(alpha = 0.18f),
                                border = BorderStroke(0.6.dp, Color.White.copy(alpha = 0.24f)),
                            ) {
                                Text(
                                    text = "7日依从 ${data.optInt("adherenceTaken7d", 0)}/${data.optInt("adherenceTotal7d", 0)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color.White,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                )
                            }
                        }

                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            PortalHeroMetricTile(
                                label = "今日服药",
                                value = "${data.optInt("takenToday", 0)}/${data.optInt("totalToday", 0)}",
                                modifier = Modifier.weight(1f),
                            )
                            PortalHeroMetricTile(
                                label = "最近血压",
                                value = if (latestBp != null) {
                                    "${latestBp.optInt("systolic")}/${latestBp.optInt("diastolic")}"
                                } else "待记录",
                                modifier = Modifier.weight(1f),
                            )
                            PortalHeroMetricTile(
                                label = "空腹血糖",
                                value = if (latestGlucose != null) {
                                    latestGlucose.field("glucoseMmol")
                                } else "待记录",
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }

                PortalSegmentedTabs(
                    options = HealthTab.entries.map { it to it.label },
                    selected = activeTab,
                    onSelect = { activeTab = it; error = ""; notice = "" },
                    enabled = !saving,
                    scrollable = true,
                )

                PortalTabContent(activeTab) { tab ->
                    val data = board
                    if (data == null) {
                        if (!loading) PortalEmptyCard("正在加载健康与用药守护档案。")
                    } else {
                        val todayDoses = data.optJSONArray("todayDoses")?.entries().orEmpty()
                        val plans = data.optJSONArray("plans")?.entries().orEmpty()
                        val vitals = data.optJSONArray("vitals")?.entries().orEmpty()
                        val bpSeries = data.optJSONArray("bpSeries")?.entries().orEmpty()
                        val glucoseSeries = data.optJSONArray("glucoseSeries")?.entries().orEmpty()
                        val mealTimingChoices = data.optJSONArray("mealTimings")?.entries().orEmpty()
                            .map { it.field("id") to it.field("label") }
                        val glucoseTimingOptions = data.optJSONArray("glucoseTimings")?.entries().orEmpty()
                            .map { it.field("id") to it.field("label") }
                            .ifEmpty {
                                listOf(
                                    "FASTING" to "空腹",
                                    "POST_MEAL" to "餐后2小时",
                                    "RANDOM" to "随机",
                                )
                            }

                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            when (tab) {
                                HealthTab.Today -> {
                                    PortalCard {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            Button(
                                                onClick = { speakTodaySummary(data) },
                                                enabled = !saving,
                                                modifier = Modifier.weight(1.4f).heightIn(min = actionHeight),
                                                shape = RoundedCornerShape(12.dp),
                                            ) {
                                                Text(
                                                    "语音播报今日用药",
                                                    fontWeight = FontWeight.SemiBold,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            }
                                            OutlinedButton(
                                                onClick = { showReminderSettings = !showReminderSettings },
                                                enabled = !saving,
                                                modifier = Modifier.weight(0.95f).heightIn(min = actionHeight),
                                                shape = RoundedCornerShape(12.dp),
                                            ) {
                                                Text(
                                                    if (showReminderSettings) "收起设置" else "提醒设置",
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            }
                                        }
                                        PortalExpandable(showReminderSettings) {
                                            Column(
                                                Modifier.padding(top = 8.dp),
                                                verticalArrangement = Arrangement.spacedBy(8.dp),
                                            ) {
                                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                                if (!notificationGranted) {
                                                    Button(
                                                        onClick = {
                                                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                                                permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                                            } else {
                                                                val synced = scheduleMedicationReminders(context, plans)
                                                                notificationGranted = true
                                                                notice = "已启用本机定时服药提醒（$synced 项）。"
                                                            }
                                                        },
                                                        enabled = !saving,
                                                        modifier = Modifier.fillMaxWidth().heightIn(min = actionHeight),
                                                        shape = RoundedCornerShape(12.dp),
                                                    ) {
                                                        Text("开启本机定时服药提醒", fontWeight = FontWeight.SemiBold)
                                                    }
                                                } else {
                                                    val activeCount = plans.count { it.optBoolean("active", true) }
                                                    OutlinedButton(
                                                        onClick = {
                                                            val synced = scheduleMedicationReminders(context, plans)
                                                            notice = "已同步 $synced 项本机定时服药提醒。"
                                                        },
                                                        enabled = !saving,
                                                        modifier = Modifier.fillMaxWidth().heightIn(min = actionHeight),
                                                        shape = RoundedCornerShape(12.dp),
                                                    ) {
                                                        Text("已启用本机到点通知（同步 $activeCount 项）")
                                                    }
                                                }
                                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !canScheduleExactMedicationAlarms(context)) {
                                                    OutlinedButton(
                                                        onClick = { openExactAlarmSettings(context) },
                                                        enabled = !saving,
                                                        modifier = Modifier.fillMaxWidth().heightIn(min = actionHeight),
                                                        shape = RoundedCornerShape(12.dp),
                                                    ) {
                                                        Text("开启准点闹钟权限（防系统延迟）")
                                                    }
                                                }
                                                OutlinedButton(
                                                    onClick = {
                                                        if (!hasNotificationPermission(context)) {
                                                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                                                pendingTestNotice = true
                                                                permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                                            }
                                                        } else {
                                                            val posted = showMedicationNotificationNow(
                                                                context,
                                                                99999L,
                                                                "测试提醒药品",
                                                                "1 片",
                                                                "餐后服用",
                                                                "现在",
                                                            )
                                                            if (posted) {
                                                                notice = "已发送一条测试服药通知，请下拉或查看手机顶部通知栏。"
                                                            } else {
                                                                error = "当前系统拦截了应用通知，请在系统设置中允许本应用通知。"
                                                            }
                                                        }
                                                    },
                                                    enabled = !saving,
                                                    modifier = Modifier.fillMaxWidth().heightIn(min = actionHeight),
                                                    shape = RoundedCornerShape(12.dp),
                                                ) {
                                                    Text("发送一条测试服药通知")
                                                }
                                            }
                                        }
                                    }

                                    if (todayDoses.isEmpty()) {
                                        PortalEmptyCard("今天暂无启用中的用药计划，可在「用药计划」页签添加常用药提醒。")
                                    } else {
                                        todayDoses.forEach { dose ->
                                            val planId = dose.optLong("planId", 0L)
                                            val taken = dose.optBoolean("taken", false)
                                            PortalCard {
                                                Row(
                                                    modifier = Modifier.fillMaxWidth(),
                                                    horizontalArrangement = Arrangement.SpaceBetween,
                                                    verticalAlignment = Alignment.CenterVertically,
                                                ) {
                                                    Text(
                                                        text = "${dose.field("periodLabel")} · ${dose.field("remindTime")} · ${dose.field("mealTimingLabel")}",
                                                        style = MaterialTheme.typography.labelLarge,
                                                        color = MaterialTheme.colorScheme.primary,
                                                        fontWeight = FontWeight.SemiBold,
                                                    )
                                                    StatusPill(
                                                        text = if (taken) "已服药" else "待服药",
                                                        tone = if (taken) PortalTone.Success else PortalTone.Warning,
                                                    )
                                                }
                                                Text(
                                                    text = dose.field("medicineName"),
                                                    style = MaterialTheme.typography.titleLarge,
                                                    fontWeight = FontWeight.Bold,
                                                )
                                                PortalInfoRow("每次剂量", dose.field("dosage"))
                                                val noteText = dose.field("note")
                                                if (noteText.isNotBlank()) {
                                                    PortalInfoRow("嘱咐", noteText)
                                                }
                                                if (taken) {
                                                    val takenAt = dose.field("takenAt")
                                                    if (takenAt.isNotBlank()) {
                                                        PortalInfoRow("打卡时间", takenAt)
                                                    }
                                                    OutlinedButton(
                                                        onClick = { toggleDose(planId, false) },
                                                        enabled = !saving,
                                                        modifier = Modifier.fillMaxWidth().heightIn(min = actionHeight),
                                                        shape = RoundedCornerShape(12.dp),
                                                    ) {
                                                        Text("误点了，撤销今日打卡")
                                                    }
                                                } else {
                                                    Button(
                                                        onClick = { toggleDose(planId, true) },
                                                        enabled = !saving,
                                                        modifier = Modifier.fillMaxWidth().heightIn(min = actionHeight),
                                                        shape = RoundedCornerShape(12.dp),
                                                    ) {
                                                        Text("我已服药", fontWeight = FontWeight.Bold)
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }

                                HealthTab.Plan -> {
                                    Text(
                                        "每日用药计划管理",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                    if (plans.isEmpty()) {
                                        PortalEmptyCard("暂无每日用药计划，可在下方表单添加常用药提醒。")
                                    } else {
                                        plans.forEach { plan ->
                                            val planId = plan.optLong("id", 0L)
                                            val active = plan.optBoolean("active", true)
                                            PortalCard {
                                                Row(
                                                    modifier = Modifier.fillMaxWidth(),
                                                    horizontalArrangement = Arrangement.SpaceBetween,
                                                    verticalAlignment = Alignment.CenterVertically,
                                                ) {
                                                    Text(
                                                        text = plan.field("medicineName"),
                                                        style = MaterialTheme.typography.titleMedium,
                                                        fontWeight = FontWeight.SemiBold,
                                                    )
                                                    StatusPill(
                                                        text = if (active) "提醒中" else "已停用",
                                                        tone = if (active) PortalTone.Primary else PortalTone.Neutral,
                                                    )
                                                }
                                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                    StatusPill(
                                                        text = "每日 ${plan.field("remindTime")}",
                                                        tone = PortalTone.Neutral,
                                                    )
                                                    val timingLabel = plan.field("mealTimingLabel")
                                                    if (timingLabel.isNotBlank()) {
                                                        StatusPill(
                                                            text = timingLabel,
                                                            tone = PortalTone.Neutral,
                                                        )
                                                    }
                                                }
                                                val until = plan.field("endDate")
                                                if (until.isNotBlank()) {
                                                    PortalInfoRow("截止日期", until)
                                                }
                                                val noteText = plan.field("note")
                                                if (noteText.isNotBlank()) {
                                                    PortalInfoRow("备注", noteText)
                                                }
                                                Row(
                                                    modifier = Modifier.fillMaxWidth(),
                                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                                ) {
                                                    OutlinedButton(
                                                        onClick = { togglePlanActive(planId) },
                                                        enabled = !saving,
                                                        modifier = Modifier.weight(1.4f).heightIn(min = actionHeight),
                                                        shape = RoundedCornerShape(12.dp),
                                                    ) {
                                                        Text(
                                                            text = if (active) "暂停提醒" else "重新启用",
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis,
                                                        )
                                                    }
                                                    OutlinedButton(
                                                        onClick = {
                                                            pendingDeletePlan = planId to plan.field("medicineName")
                                                        },
                                                        enabled = !saving,
                                                        modifier = Modifier.weight(0.9f).heightIn(min = actionHeight),
                                                        shape = RoundedCornerShape(12.dp),
                                                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.55f)),
                                                        colors = ButtonDefaults.outlinedButtonColors(
                                                            contentColor = MaterialTheme.colorScheme.error,
                                                        ),
                                                    ) {
                                                        Text(
                                                            text = "删除",
                                                            fontWeight = FontWeight.Medium,
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis,
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }

                                    val expandAddPlan = showAddPlan || plans.isEmpty()
                                    if (plans.isNotEmpty()) {
                                        OutlinedButton(
                                            onClick = { showAddPlan = !showAddPlan },
                                            enabled = !saving,
                                            modifier = Modifier.fillMaxWidth().heightIn(min = actionHeight),
                                            shape = RoundedCornerShape(12.dp),
                                        ) {
                                            Text(if (showAddPlan) "收起新增用药计划表单" else "＋ 添加每日用药提醒计划")
                                        }
                                    }

                                    PortalExpandable(expandAddPlan) {
                                        PortalCard {
                                            Text(
                                                "添加每日用药提醒计划",
                                                style = MaterialTheme.typography.titleMedium,
                                                fontWeight = FontWeight.SemiBold,
                                            )
                                            OutlinedTextField(
                                                value = medicineName,
                                                onValueChange = { medicineName = it },
                                                label = { Text("药品名称（例如 苯磺酸氨氯地平片）") },
                                                singleLine = true,
                                                enabled = !saving,
                                                modifier = Modifier.fillMaxWidth(),
                                            )
                                            OutlinedTextField(
                                                value = dosage,
                                                onValueChange = { dosage = it },
                                                label = { Text("每次剂量（例如 1片（5mg））") },
                                                singleLine = true,
                                                enabled = !saving,
                                                modifier = Modifier.fillMaxWidth(),
                                            )
                                            if (mealTimingChoices.isNotEmpty()) {
                                                ChoiceMenu(
                                                    label = "服用时段",
                                                    selected = mealTiming,
                                                    choices = mealTimingChoices,
                                                    enabled = !saving,
                                                ) { mealTiming = it }
                                            }
                                            PortalTimeChoice(
                                                label = "每日提醒时间",
                                                value = remindTime,
                                                enabled = !saving,
                                            ) { remindTime = it }
                                            PortalDateChoice(
                                                label = "结束日期（长期服用可不选）",
                                                value = endDate,
                                                enabled = !saving,
                                                earliest = portalToday(),
                                            ) { endDate = it }
                                            if (endDate.isNotBlank()) {
                                                TextButton(
                                                    onClick = { endDate = "" },
                                                    contentPadding = PaddingValues(0.dp),
                                                ) {
                                                    Text("清除结束日期（改为长期每日提醒）")
                                                }
                                            }
                                            OutlinedTextField(
                                                value = planNote,
                                                onValueChange = { planNote = it },
                                                label = { Text("服用注意事项（选填）") },
                                                enabled = !saving,
                                                modifier = Modifier.fillMaxWidth(),
                                            )
                                            Button(
                                                onClick = {
                                                    submitPlan()
                                                    showAddPlan = false
                                                },
                                                enabled = !saving,
                                                modifier = Modifier.fillMaxWidth().heightIn(min = actionHeight),
                                                shape = RoundedCornerShape(12.dp),
                                            ) {
                                                Text("保存用药计划并开启提醒", fontWeight = FontWeight.SemiBold)
                                            }
                                        }
                                    }
                                }

                                HealthTab.Vitals -> {
                                    val latestBp = data.optJSONObject("latestBp")
                                    val latestGlucose = data.optJSONObject("latestGlucose")

                                    PortalCard {
                                        Text(
                                            "记录血压（mmHg）",
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.SemiBold,
                                        )
                                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                            OutlinedTextField(
                                                value = systolicText,
                                                onValueChange = { systolicText = it.filter(Char::isDigit).take(3) },
                                                label = { Text("收缩压(高压)") },
                                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                                singleLine = true,
                                                enabled = !saving,
                                                modifier = Modifier.weight(1f),
                                            )
                                            OutlinedTextField(
                                                value = diastolicText,
                                                onValueChange = { diastolicText = it.filter(Char::isDigit).take(3) },
                                                label = { Text("舒张压(低压)") },
                                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                                singleLine = true,
                                                enabled = !saving,
                                                modifier = Modifier.weight(1f),
                                            )
                                        }
                                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                            OutlinedTextField(
                                                value = heartRateText,
                                                onValueChange = { heartRateText = it.filter(Char::isDigit).take(3) },
                                                label = { Text("心率(选填)") },
                                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                                singleLine = true,
                                                enabled = !saving,
                                                modifier = Modifier.weight(1f),
                                            )
                                            OutlinedTextField(
                                                value = bpNote,
                                                onValueChange = { bpNote = it },
                                                label = { Text("测量备注(选填)") },
                                                singleLine = true,
                                                enabled = !saving,
                                                modifier = Modifier.weight(1.4f),
                                            )
                                        }
                                        Button(
                                            onClick = { submitBloodPressure() },
                                            enabled = !saving,
                                            modifier = Modifier.fillMaxWidth().heightIn(min = actionHeight),
                                            shape = RoundedCornerShape(12.dp),
                                        ) {
                                            Text("保存本次血压记录", fontWeight = FontWeight.SemiBold)
                                        }
                                        if (latestBp != null) {
                                            HorizontalDivider()
                                            VitalEvaluationBox(latestBp)
                                        }
                                    }

                                    PortalCard {
                                        Text(
                                            "记录血糖（mmol/L）",
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.SemiBold,
                                        )
                                        PortalSegmentedTabs(
                                            options = glucoseTimingOptions,
                                            selected = glucoseTiming,
                                            onSelect = { glucoseTiming = it },
                                            enabled = !saving,
                                        )
                                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                            OutlinedTextField(
                                                value = glucoseMmolText,
                                                onValueChange = { raw ->
                                                    glucoseMmolText = raw.filter { it.isDigit() || it == '.' }.take(5)
                                                },
                                                label = { Text("血糖值 (mmol/L)") },
                                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                                singleLine = true,
                                                enabled = !saving,
                                                modifier = Modifier.weight(1f),
                                            )
                                            OutlinedTextField(
                                                value = glucoseNote,
                                                onValueChange = { glucoseNote = it },
                                                label = { Text("备注(选填)") },
                                                singleLine = true,
                                                enabled = !saving,
                                                modifier = Modifier.weight(1.2f),
                                            )
                                        }
                                        Button(
                                            onClick = { submitBloodGlucose() },
                                            enabled = !saving,
                                            modifier = Modifier.fillMaxWidth().heightIn(min = actionHeight),
                                            shape = RoundedCornerShape(12.dp),
                                        ) {
                                            Text("保存本次血糖记录", fontWeight = FontWeight.SemiBold)
                                        }
                                        if (latestGlucose != null) {
                                            HorizontalDivider()
                                            VitalEvaluationBox(latestGlucose)
                                        }
                                    }

                                    BloodPressureChartCard(bpSeries)
                                    BloodGlucoseChartCard(glucoseSeries)
                                }

                                HealthTab.History -> {
                                    Text(
                                        "近期血压与血糖记录",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                    val filteredVitals = if (historyFilter == "ALL") {
                                        vitals
                                    } else {
                                        vitals.filter { it.field("kind") == historyFilter }
                                    }
                                    if (vitals.isNotEmpty()) {
                                        PortalSegmentedTabs(
                                            options = listOf(
                                                "ALL" to "全部",
                                                "BLOOD_PRESSURE" to "仅血压",
                                                "BLOOD_GLUCOSE" to "仅血糖",
                                            ),
                                            selected = historyFilter,
                                            onSelect = { historyFilter = it },
                                            enabled = !saving,
                                        )
                                    }
                                    if (filteredVitals.isEmpty()) {
                                        PortalEmptyCard(
                                            if (vitals.isEmpty()) {
                                                "还没有血压或血糖记录，请切换到「血压与血糖」页签登记。"
                                            } else {
                                                "当前筛选条件下暂无测量记录。"
                                            },
                                        )
                                    } else {
                                        filteredVitals.forEach { vital ->
                                            val isBp = vital.field("kind") == "BLOOD_PRESSURE"
                                            PortalCard {
                                                Row(
                                                    modifier = Modifier.fillMaxWidth(),
                                                    horizontalArrangement = Arrangement.SpaceBetween,
                                                    verticalAlignment = Alignment.CenterVertically,
                                                ) {
                                                    Text(
                                                        text = vital.field("kindLabel"),
                                                        style = MaterialTheme.typography.titleMedium,
                                                        fontWeight = FontWeight.SemiBold,
                                                    )
                                                    StatusPill(
                                                        text = vital.field("levelLabel"),
                                                        tone = vitalLevelTone(vital.field("level")),
                                                    )
                                                }
                                                val headline = if (isBp) {
                                                    val hr = vital.optInt("heartRate", 0)
                                                    val hrPart = if (hr > 0) " · 心率 $hr 次/分" else ""
                                                    "${vital.optInt("systolic")}/${vital.optInt("diastolic")} mmHg$hrPart"
                                                } else {
                                                    "${vital.field("glucoseMmol")} mmol/L · ${vital.field("glucoseTimingLabel")}"
                                                }
                                                Text(
                                                    text = headline,
                                                    style = MaterialTheme.typography.titleLarge,
                                                    fontWeight = FontWeight.Bold,
                                                )
                                                PortalInfoRow("测量时间", vital.field("measuredAt"))
                                                val advice = vital.field("advice")
                                                if (advice.isNotBlank()) {
                                                    Text(advice, style = MaterialTheme.typography.bodyMedium)
                                                }
                                                val noteText = vital.field("note")
                                                if (noteText.isNotBlank()) {
                                                    PortalInfoRow("备注", noteText)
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

    pendingDeletePlan?.let { (planId, planName) ->
        AlertDialog(
            onDismissRequest = { if (!saving) pendingDeletePlan = null },
            title = { Text("删除用药计划") },
            text = {
                Text(
                    "确认删除「${planName.ifBlank { "该用药计划" }}」吗？删除后将停止每日提醒，并一并清除该计划的服药打卡记录。",
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        pendingDeletePlan = null
                        deletePlan(planId)
                    },
                    enabled = !saving,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    ),
                ) {
                    Text("确认删除")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { pendingDeletePlan = null },
                    enabled = !saving,
                ) {
                    Text("取消")
                }
            },
        )
    }
}

@Composable
private fun VitalEvaluationBox(
    vital: JSONObject,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "最近评估：${vital.field("summary")}",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
            )
            StatusPill(
                text = vital.field("levelLabel"),
                tone = vitalLevelTone(vital.field("level")),
            )
        }
        val advice = vital.field("advice")
        if (advice.isNotBlank()) {
            Text(
                text = advice,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun BloodPressureChartCard(
    series: List<JSONObject>,
    modifier: Modifier = Modifier,
) {
    val gridColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
    val bandColor = Color(0xFF22C55E).copy(alpha = 0.14f)
    val sysColor = Color(0xFF2563EB)
    val diaColor = Color(0xFF0D9488)

    PortalCard(modifier = modifier) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "血压变化趋势（近 ${series.size} 次）",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                "绿区 90-140 / 60-90",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (series.isEmpty()) {
            Text(
                "暂无血压趋势数据，保存记录后将自动绘制折线趋势图。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            val sysValues = series.map { it.optDouble("value1", 120.0).toFloat() }
            val diaValues = series.map { it.optDouble("value2", 80.0).toFloat() }
            val labels = series.map { it.field("label") }
            val minV = minOf(50f, diaValues.minOrNull() ?: 60f) - 8f
            val maxV = maxOf(160f, sysValues.maxOrNull() ?: 140f) + 10f

            Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                LegendChip("收缩压(高压)", sysColor)
                LegendChip("舒张压(低压)", diaColor)
            }

            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(176.dp)
                    .padding(top = 4.dp),
            ) {
                val padH = 12.dp.toPx()
                val padV = 10.dp.toPx()
                val w = (size.width - padH * 2).coerceAtLeast(1f)
                val h = (size.height - padV * 2).coerceAtLeast(1f)

                fun yFor(v: Float): Float {
                    val ratio = ((v - minV) / (maxV - minV)).coerceIn(0f, 1f)
                    return padV + h * (1f - ratio)
                }

                // Normal systolic & diastolic band (90..140)
                val bandTop = yFor(140f)
                val bandBottom = yFor(60f)
                drawRect(
                    color = bandColor,
                    topLeft = Offset(padH, bandTop),
                    size = Size(w, (bandBottom - bandTop).coerceAtLeast(1f)),
                )

                listOf(60f, 90f, 120f, 140f).forEach { tick ->
                    val y = yFor(tick)
                    drawLine(gridColor, Offset(padH, y), Offset(padH + w, y), strokeWidth = 1.dp.toPx())
                }

                fun xFor(index: Int): Float =
                    if (series.size <= 1) padH + w / 2f else padH + w * index / (series.size - 1).toFloat()

                drawSeriesLine(sysValues, sysColor, ::xFor, ::yFor)
                drawSeriesLine(diaValues, diaColor, ::xFor, ::yFor)
            }

            ChartLabelsRow(labels)
        }
    }
}

@Composable
private fun BloodGlucoseChartCard(
    series: List<JSONObject>,
    modifier: Modifier = Modifier,
) {
    val gridColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
    val bandColor = Color(0xFF22C55E).copy(alpha = 0.14f)
    val lineColor = Color(0xFFD97706)

    PortalCard(modifier = modifier) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "血糖变化趋势（近 ${series.size} 次）",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                "绿区 3.9-7.8 mmol/L",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (series.isEmpty()) {
            Text(
                "暂无血糖趋势数据，保存记录后将自动绘制折线趋势图。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            val values = series.map { it.optDouble("value1", 5.6).toFloat() }
            val labels = series.map { it.field("label") }
            val minV = minOf(3.0f, values.minOrNull() ?: 3.9f) - 0.5f
            val maxV = maxOf(10.0f, values.maxOrNull() ?: 7.8f) + 0.8f

            LegendChip("血糖值 (mmol/L)", lineColor)

            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(160.dp)
                    .padding(top = 4.dp),
            ) {
                val padH = 12.dp.toPx()
                val padV = 10.dp.toPx()
                val w = (size.width - padH * 2).coerceAtLeast(1f)
                val h = (size.height - padV * 2).coerceAtLeast(1f)

                fun yFor(v: Float): Float {
                    val ratio = ((v - minV) / (maxV - minV)).coerceIn(0f, 1f)
                    return padV + h * (1f - ratio)
                }

                val bandTop = yFor(7.8f)
                val bandBottom = yFor(3.9f)
                drawRect(
                    color = bandColor,
                    topLeft = Offset(padH, bandTop),
                    size = Size(w, (bandBottom - bandTop).coerceAtLeast(1f)),
                )

                listOf(3.9f, 6.1f, 7.8f, 10.0f).forEach { tick ->
                    val y = yFor(tick)
                    drawLine(gridColor, Offset(padH, y), Offset(padH + w, y), strokeWidth = 1.dp.toPx())
                }

                fun xFor(index: Int): Float =
                    if (series.size <= 1) padH + w / 2f else padH + w * index / (series.size - 1).toFloat()

                drawSeriesLine(values, lineColor, ::xFor, ::yFor)
            }

            ChartLabelsRow(labels)
        }
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawSeriesLine(
    values: List<Float>,
    color: Color,
    xFor: (Int) -> Float,
    yFor: (Float) -> Float,
) {
    if (values.isEmpty()) return
    val path = Path()
    values.forEachIndexed { idx, value ->
        val x = xFor(idx)
        val y = yFor(value)
        if (idx == 0) path.moveTo(x, y) else path.lineTo(x, y)
    }
    if (values.size > 1) {
        drawPath(
            path = path,
            color = color,
            style = Stroke(width = 2.6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
    }
    values.forEachIndexed { idx, value ->
        val center = Offset(xFor(idx), yFor(value))
        drawCircle(color = Color.White, radius = 4.6.dp.toPx(), center = center)
        drawCircle(color = color, radius = 3.2.dp.toPx(), center = center)
    }
}

@Composable
private fun LegendChip(
    label: String,
    color: Color,
    modifier: Modifier = Modifier,
) {
    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(Modifier.size(10.dp).clip(CircleShape).background(color))
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun ChartLabelsRow(
    labels: List<String>,
    modifier: Modifier = Modifier,
) {
    val shown = if (labels.size <= 5) labels else listOf(labels.first(), labels[labels.size / 2], labels.last())
    Row(
        modifier = modifier.fillMaxWidth().padding(horizontal = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        shown.forEach { text ->
            Text(
                text = text,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

private fun vitalLevelTone(level: String): PortalTone = when (level.uppercase(Locale.ROOT)) {
    "NORMAL" -> PortalTone.Success
    "ELEVATED", "BORDERLINE", "LOW" -> PortalTone.Warning
    "HIGH", "VERY_HIGH", "CRITICAL" -> PortalTone.Danger
    else -> PortalTone.Neutral
}
