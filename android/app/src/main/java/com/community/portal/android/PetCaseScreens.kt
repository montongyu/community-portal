package com.community.portal.android

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.json.JSONObject

@Composable
internal fun PetExtraSection(
    api: AccountApi,
    taskId: Long,
    isResident: Boolean,
    onExpired: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var repBoard by remember(taskId) { mutableStateOf<JSONObject?>(null) }
    var caseBoard by remember(taskId) { mutableStateOf<JSONObject?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var notice by remember { mutableStateOf("") }

    // Replacement inputs
    var selectedCandidate by remember { mutableStateOf("") }
    var repStart by remember { mutableStateOf("09:30") }
    var repReason by remember { mutableStateOf("") }
    var repHandover by remember { mutableStateOf("") }
    val handoverNotes = remember { mutableStateMapOf<Long, String>() }
    var showReplacementForm by remember { mutableStateOf(false) }

    // Review / Report / Appeal inputs
    var rating by remember { mutableStateOf("5") }
    var reviewNote by remember { mutableStateOf("") }
    var reportKind by remember { mutableStateOf("REPORT") }
    var reportNote by remember { mutableStateOf("") }
    val followNotes = remember { mutableStateMapOf<Long, String>() }
    var showReportForm by remember { mutableStateOf(false) }
    var pickedPhoto by remember { mutableStateOf<Uri?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) pickedPhoto = uri
    }

    fun problem(failure: Exception): String {
        if (failure is CancellationException) throw failure
        if (failure is ApiError && failure.code == "SESSION_EXPIRED") onExpired()
        return if (failure is ApiError) failure.message.orEmpty() else "暂时无法连接服务器，请重试。"
    }

    LaunchedEffect(taskId, reload) {
        error = ""
        try {
            repBoard = api.get("/pet-cases/$taskId/replacements")
        } catch (_: Exception) {
            repBoard = null
        }
        try {
            caseBoard = api.get("/pet-cases/$taskId/records")
        } catch (_: Exception) {
            caseBoard = null
        }
    }

    fun postReplacement(path: String, body: JSONObject, okMsg: String) {
        scope.launch {
            saving = true
            error = ""
            notice = ""
            try {
                repBoard = api.send(path, "POST", body)
                notice = okMsg
            } catch (failure: Exception) {
                error = problem(failure)
            } finally {
                saving = false
            }
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (notice.isNotEmpty()) PortalBanner(notice, isError = false)
        if (error.isNotEmpty()) PortalBanner(error, isError = true)

        // 1. 宠物换人
        repBoard?.let { rb ->
            val candidates = rb.optJSONArray("candidates")?.entries().orEmpty()
                .map { it.getLong("id").toString() to it.field("name") }
            val history = rb.optJSONArray("history")?.entries().orEmpty()
            if (rb.optBoolean("canPropose") || history.isNotEmpty()) PortalCard {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("照护换人办理", style = MaterialTheme.typography.titleMedium)
                    if (rb.optBoolean("canPropose") && candidates.isNotEmpty() && history.isNotEmpty()) {
                        TextButton(onClick = { showReplacementForm = !showReplacementForm }, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)) {
                            Text(if (showReplacementForm) "收起提议" else "＋ 发起换人")
                        }
                    }
                }
                if (rb.optBoolean("canPropose") && candidates.isNotEmpty()) {
                    PortalExpandable(showReplacementForm || history.isEmpty()) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            ChoiceMenu("候选照护者", selectedCandidate, candidates, !saving) { selectedCandidate = it }
                            PortalTimeChoice("新照护开始时间", repStart, !saving) { repStart = it }
                            OutlinedTextField(repReason, { repReason = it }, Modifier.fillMaxWidth(), enabled = !saving, label = { Text("换人原因 *") })
                            OutlinedTextField(repHandover, { repHandover = it }, Modifier.fillMaxWidth(), enabled = !saving, label = { Text("交接安排说明") })
                            Button(
                                onClick = {
                                    val cid = selectedCandidate.toLongOrNull()
                                    if (cid == null) error = "请选择候选照护者。"
                                    else {
                                        postReplacement(
                                            "/pet-cases/$taskId/replacements",
                                            JSONObject()
                                                .put("candidateId", cid)
                                                .put("startTime", repStart.trim())
                                                .put("reason", repReason.trim())
                                                .put("handover", repHandover.trim()),
                                            "换人提议已发起，等待双方确认。",
                                        )
                                        repReason = ""
                                        repHandover = ""
                                        showReplacementForm = false
                                    }
                                },
                                enabled = !saving && repReason.isNotBlank(),
                                modifier = Modifier.fillMaxWidth(),
                            ) { Text("发起换人提议") }
                        }
                    }
                }
                if (history.isEmpty() && !rb.optBoolean("canPropose")) {
                    Text("当前暂无可办理的换人记录。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                history.forEach { h ->
                    val rid = h.getLong("id")
                    val handoverInput = handoverNotes[rid].orEmpty()
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("${h.field("former")} → ${h.field("candidate")}", style = MaterialTheme.typography.titleSmall)
                        StatusPill(
                            when {
                                h.field("effectiveAt").isNotBlank() -> "已生效"
                                h.field("withdrawnAt").isNotBlank() -> "已撤回"
                                else -> "待确认"
                            },
                            if (h.optBoolean("pending")) PortalTone.Warning else PortalTone.Success,
                        )
                    }
                    PortalInfoRow("原因", h.field("reason"))
                    if (h.field("handover").isNotBlank()) PortalInfoRow("交接说明", h.field("handover"))
                    if (h.field("keyFollowup").isNotBlank()) PortalInfoRow("钥匙交接记录", h.field("keyFollowup"))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (h.optBoolean("canConfirm")) {
                            Button(
                                onClick = { postReplacement("/pet-cases/$taskId/replacements/$rid/confirm", JSONObject(), "已确认换人方案。") },
                                enabled = !saving,
                                modifier = Modifier.weight(1f),
                            ) { Text("确认换人") }
                        }
                        if (h.optBoolean("canWithdraw")) {
                            OutlinedButton(
                                onClick = { postReplacement("/pet-cases/$taskId/replacements/$rid/withdraw", JSONObject(), "已撤回换人提议。") },
                                enabled = !saving,
                                modifier = Modifier.weight(1f),
                            ) { Text("撤回") }
                        }
                    }
                    if (h.optBoolean("canHandover")) {
                        OutlinedTextField(handoverInput, { handoverNotes[rid] = it }, Modifier.fillMaxWidth(), enabled = !saving, singleLine = true, label = { Text("登记钥匙/入户交接记录") })
                        OutlinedButton(
                            onClick = {
                                postReplacement("/pet-cases/$taskId/replacements/$rid/handover", JSONObject().put("note", handoverInput.trim()), "交接记录已保存。")
                                handoverNotes.remove(rid)
                            },
                            enabled = !saving && handoverInput.isNotBlank(),
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text("保存交接记录") }
                    }
                }
            }
        }

        // 2. 评价、举报与申诉
        caseBoard?.let { cb ->
            val reviews = cb.optJSONArray("reviews")?.entries().orEmpty()
            val reports = cb.optJSONArray("reports")?.entries().orEmpty()

            if ((isResident && cb.optBoolean("canReview")) || reviews.isNotEmpty()) {
                PortalCard {
                    Text("服务验收评价", style = MaterialTheme.typography.titleMedium)
                    reviews.forEach { rev ->
                        PortalInfoRow("${rev.field("writer")} · ${rev.optInt("rating")} 分", "${rev.field("note")}（${rev.field("writtenAt")}）")
                    }
                    if (cb.optBoolean("canReview") && reviews.isEmpty()) {
                        ChoiceMenu("评分", rating, listOf("5" to "5 分 · 非常满意", "4" to "4 分 · 满意", "3" to "3 分 · 一般", "2" to "2 分 · 不满", "1" to "1 分 · 很差"), !saving) { rating = it }
                        OutlinedTextField(reviewNote, { reviewNote = it }, Modifier.fillMaxWidth(), enabled = !saving, label = { Text("评价内容 *") })
                        Button(
                            onClick = {
                                scope.launch {
                                    saving = true
                                    error = ""
                                    notice = ""
                                    try {
                                        caseBoard = api.send("/pet-cases/$taskId/records/review", "POST", JSONObject().put("rating", rating.toInt()).put("note", reviewNote.trim()))
                                        reviewNote = ""
                                        notice = "验收评价已提交。"
                                    } catch (failure: Exception) {
                                        error = problem(failure)
                                    } finally {
                                        saving = false
                                    }
                                }
                            },
                            enabled = !saving && reviewNote.isNotBlank(),
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text("提交服务评价") }
                    }
                }
            }

            if (cb.optBoolean("canWrite") || reports.isNotEmpty()) {
                PortalCard {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("举报、争议与申诉", style = MaterialTheme.typography.titleMedium)
                        if (cb.optBoolean("canWrite") && reports.isNotEmpty()) {
                            TextButton(onClick = { showReportForm = !showReportForm }, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)) {
                                Text(if (showReportForm) "收起表单" else "＋ 发起举报/争议")
                            }
                        }
                    }
                    if (cb.optBoolean("canWrite")) {
                        PortalExpandable(showReportForm || reports.isEmpty()) {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                ChoiceMenu("事项类型", reportKind, listOf("REPORT" to "举报", "DISPUTE" to "争议"), !saving) { reportKind = it }
                                OutlinedTextField(reportNote, { reportNote = it }, Modifier.fillMaxWidth(), enabled = !saving, label = { Text("情况说明 *") })
                                OutlinedButton(
                                    onClick = { picker.launch("image/*") },
                                    enabled = !saving,
                                    modifier = Modifier.fillMaxWidth(),
                                ) { Text(if (pickedPhoto == null) "选择附件照片（可选）" else "已选照片 · 点击重选") }
                                Button(
                                    onClick = {
                                        scope.launch {
                                            saving = true
                                            error = ""
                                            notice = ""
                                            try {
                                                caseBoard = api.submitStaffDish(
                                                    "/pet-cases/$taskId/records/report",
                                                    mapOf("kind" to reportKind, "note" to reportNote.trim()),
                                                    pickedPhoto,
                                                )
                                                reportNote = ""
                                                pickedPhoto = null
                                                showReportForm = false
                                                notice = "已提交举报/争议，并自动关联至异常中心。"
                                            } catch (failure: Exception) {
                                                error = problem(failure)
                                            } finally {
                                                saving = false
                                            }
                                        }
                                    },
                                    enabled = !saving && reportNote.isNotBlank(),
                                    modifier = Modifier.fillMaxWidth(),
                                ) { Text("提交举报 / 争议") }
                            }
                        }
                    }

                    reports.forEach { rep ->
                        val reportId = rep.getLong("id")
                        val entries = rep.optJSONArray("entries")?.entries().orEmpty()
                        val followInput = followNotes[reportId].orEmpty()
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("${rep.field("kindLabel")} #$reportId · 异常 #${rep.getLong("incidentId")}", style = MaterialTheme.typography.titleSmall)
                            StatusPill(if (rep.optBoolean("resolved")) "已处理" else "处理中", if (rep.optBoolean("resolved")) PortalTone.Success else PortalTone.Warning)
                        }
                        if (rep.field("result").isNotBlank()) PortalInfoRow("处理结论", rep.field("result"))
                        entries.forEach { e ->
                            PortalInfoRow("${e.field("kindLabel")}（${e.field("author")}）", "${e.field("note")}（${e.field("recordedAt")}）")
                        }
                        if (cb.optBoolean("canWrite")) {
                            OutlinedTextField(followInput, { followNotes[reportId] = it }, Modifier.fillMaxWidth(), enabled = !saving, label = { Text("补充材料或申诉理由") })
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(
                                    onClick = {
                                        scope.launch {
                                            saving = true
                                            error = ""
                                            notice = ""
                                            try {
                                                caseBoard = api.submitStaffDish(
                                                    "/pet-cases/$taskId/records/$reportId",
                                                    mapOf("kind" to "EVIDENCE", "note" to followInput.trim()),
                                                    pickedPhoto,
                                                )
                                                followNotes.remove(reportId)
                                                pickedPhoto = null
                                                notice = "补充材料已提交。"
                                            } catch (failure: Exception) {
                                                error = problem(failure)
                                            } finally {
                                                saving = false
                                            }
                                        }
                                    },
                                    enabled = !saving && followInput.isNotBlank(),
                                    modifier = Modifier.weight(1f),
                                ) { Text("补充材料") }
                                if (rep.optBoolean("canAppeal")) {
                                    Button(
                                        onClick = {
                                            scope.launch {
                                                saving = true
                                                error = ""
                                                notice = ""
                                                try {
                                                    caseBoard = api.submitStaffDish(
                                                        "/pet-cases/$taskId/records/$reportId",
                                                        mapOf("kind" to "APPEAL", "note" to followInput.trim()),
                                                        pickedPhoto,
                                                    )
                                                    followNotes.remove(reportId)
                                                    pickedPhoto = null
                                                    notice = "申诉已提交管理员复核。"
                                                } catch (failure: Exception) {
                                                    error = problem(failure)
                                                } finally {
                                                    saving = false
                                                }
                                            }
                                        },
                                        enabled = !saving && followInput.isNotBlank(),
                                        modifier = Modifier.weight(1f),
                                    ) { Text("提交申诉") }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun AdminPetAppealSection(
    api: AccountApi,
    incidentId: Long,
    onExpired: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var board by remember(incidentId) { mutableStateOf<JSONObject?>(null) }
    val reviewNotes = remember { mutableStateMapOf<Long, String>() }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var notice by remember { mutableStateOf("") }

    LaunchedEffect(incidentId) {
        board = runCatching { api.get("/pet-cases/admin/incidents/$incidentId") }.getOrNull()
    }

    val reports = board?.optJSONArray("reports")?.entries().orEmpty()
    if (reports.isEmpty()) return

    PortalCard {
        Text("关联宠物举报与申诉复核", style = MaterialTheme.typography.titleMedium)
        if (notice.isNotEmpty()) PortalBanner(notice, isError = false)
        if (error.isNotEmpty()) PortalBanner(error, isError = true)
        reports.forEach { rep ->
            val entries = rep.optJSONArray("entries")?.entries().orEmpty()
            entries.forEach { e ->
                val eid = e.getLong("id")
                PortalInfoRow("${e.field("kindLabel")}（${e.field("author")}）", "${e.field("note")}（${e.field("recordedAt")}）")
                if (e.field("kind") == "APPEAL" && !e.optBoolean("reviewed")) {
                    val noteVal = reviewNotes[eid].orEmpty()
                    OutlinedTextField(noteVal, { reviewNotes[eid] = it }, Modifier.fillMaxWidth(), enabled = !saving, label = { Text("申诉复核结论") })
                    Button(
                        onClick = {
                            scope.launch {
                                saving = true
                                error = ""
                                notice = ""
                                try {
                                    board = api.send(
                                        "/pet-cases/admin/incidents/$incidentId/appeals/$eid/review",
                                        "POST",
                                        JSONObject().put("note", noteVal.trim().ifBlank { "管理员已完成申诉复核" }),
                                    )
                                    reviewNotes.remove(eid)
                                    notice = "申诉复核结论已登记。"
                                } catch (failure: Exception) {
                                    if (failure is CancellationException) throw failure
                                    if (failure is ApiError && failure.code == "SESSION_EXPIRED") onExpired()
                                    error = if (failure is ApiError) failure.message.orEmpty() else "提交失败。"
                                } finally {
                                    saving = false
                                }
                            }
                        },
                        enabled = !saving,
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("登记申诉复核结论") }
                }
            }
        }
    }
}
