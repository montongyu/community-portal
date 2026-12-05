package com.community.portal.android

import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.json.JSONObject

@Composable
internal fun CareVisitListContent(
    api: AccountApi,
    carer: Boolean,
    refreshTick: Int,
    onOpenTask: (Long) -> Unit,
    onExpired: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var tasks by remember { mutableStateOf<List<JSONObject>?>(null) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf("") }

    LaunchedEffect(api, carer, refreshTick) {
        loading = true
        error = ""
        try {
            val res = api.get(if (carer) "/staff/care-visits" else "/care-visits")
            tasks = res.optJSONArray("tasks")?.entries().orEmpty()
        } catch (failure: Exception) {
            if (failure is CancellationException) throw failure
            if (failure is ApiError && failure.code == "SESSION_EXPIRED") onExpired()
            error = if (failure is ApiError) failure.message.orEmpty() else "暂时无法加载到场核验记录。"
        } finally {
            loading = false
        }
    }

    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (error.isNotBlank()) PortalBanner(error, isError = true)
        val rows = tasks
        if (rows == null && loading) {
            PortalCard {
                Text("正在加载到场核验记录…", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        } else if (rows != null && rows.isEmpty()) {
            PortalEmptyCard(
                if (carer) "暂无已分配的照护核验任务。" else "暂无宠物的到场核验任务。",
            )
        } else {
            rows.orEmpty().forEach { row ->
                val taskId = row.optLong("taskId")
                val proofCount = row.optInt("proofCount", 0)
                val hasCode = row.optBoolean("hasCode", false)
                PortalCard(onClick = { onOpenTask(taskId) }) {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "照护 #$taskId · ${row.field("petName")}",
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.weight(1f),
                        )
                        StatusPill(row.field("stateLabel"), statusTone(row.field("stateLabel")))
                    }
                    PortalInfoRow("服务地址", row.field("address"))
                    PortalInfoRow("预约窗口", "${row.field("windowStart")} 至 ${row.field("windowEnd")}")
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        StatusPill(
                            if (hasCode) "核验码已生成" else "未生成核验码",
                            if (hasCode) PortalTone.Primary else PortalTone.Neutral,
                        )
                        StatusPill(
                            if (proofCount > 0) "已留痕 $proofCount 次" else "待到场核验",
                            if (proofCount > 0) PortalTone.Success else PortalTone.Warning,
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun CareVisitTrailScreen(
    api: AccountApi,
    taskId: Long,
    carer: Boolean,
    onBack: () -> Unit,
    onExpired: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val scroll = rememberScrollState()
    var trail by remember { mutableStateOf<JSONObject?>(null) }
    var qrBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var notice by remember { mutableStateOf("") }

    var tokenInput by remember(taskId) { mutableStateOf("") }
    var noteInput by remember(taskId) { mutableStateOf("") }
    var pickedPhotoUri by remember(taskId) { mutableStateOf<Uri?>(null) }
    var previewPhoto by remember { mutableStateOf<Pair<String, Bitmap>?>(null) }
    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) pickedPhotoUri = uri
    }

    fun problem(failure: Exception, fallback: String = "暂时无法连接服务器，请重试。"): String {
        if (failure is CancellationException) throw failure
        if (failure is ApiError && failure.code == "SESSION_EXPIRED") onExpired()
        return if (failure is ApiError) failure.message.orEmpty() else fallback
    }

    BackHandler { if (!saving) onBack() }

    LaunchedEffect(taskId, carer, reload) {
        loading = true
        error = ""
        try {
            val base = if (carer) "/staff/care-visits" else "/care-visits"
            val loaded = api.get("$base/$taskId")
            trail = loaded
            val cp = loaded.optJSONObject("checkpoint")
            if (carer && tokenInput.isBlank() && cp != null && cp.optBoolean("active", false)) {
                tokenInput = cp.field("token")
            }
            if (!carer && cp != null && cp.optBoolean("active", false)) {
                qrBitmap = runCatching { api.careVisitQr(taskId) }.getOrNull()
            } else if (!carer) {
                qrBitmap = null
            }
        } catch (failure: Exception) {
            error = problem(failure, "暂时无法加载核验详情。")
        } finally {
            loading = false
        }
    }

    fun issueCheckpoint() {
        if (saving) return
        saving = true
        error = ""
        notice = ""
        scope.launch {
            try {
                trail = api.send("/care-visits/$taskId/checkpoint", "POST")
                qrBitmap = runCatching { api.careVisitQr(taskId) }.getOrNull()
                notice = "门口核验码已更新，请向照护人员出示。"
            } catch (failure: Exception) {
                error = problem(failure)
            } finally {
                saving = false
            }
        }
    }

    fun submitCheckIn() {
        val photoUri = pickedPhotoUri
        if (tokenInput.isBlank()) {
            error = "请填写门口核验码。"
            return
        }
        if (photoUri == null) {
            error = "请先选择一张到场现场照片。"
            return
        }
        if (saving) return
        saving = true
        error = ""
        notice = ""
        scope.launch {
            try {
                val fields = buildMap {
                    put("token", tokenInput.trim())
                    if (noteInput.isNotBlank()) put("note", noteInput.trim())
                }
                trail = api.submitCareCheckIn(taskId, fields, photoUri)
                noteInput = ""
                pickedPhotoUri = null
                notice = "到场核验与现场存证已记录。"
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
                title = "到场核验 #$taskId",
                backLabel = "返回",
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

                trail?.let { data ->
                    val chainValid = data.optBoolean("chainValid", true)
                    val brokenSeq = if (data.isNull("brokenSeq")) null else data.optInt("brokenSeq")
                    PortalCard {
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("宠物 · ${data.field("petName")}", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                            StatusPill(data.field("stateLabel"), statusTone(data.field("stateLabel")))
                        }
                        PortalInfoRow("服务地址", data.field("address"))
                        PortalInfoRow("服务窗口", "${data.field("windowStart")} 至 ${data.field("windowEnd")}")
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("存证链校验", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            StatusPill(
                                if (chainValid) "存证链完整" else "第 ${brokenSeq ?: 0} 条异常",
                                if (chainValid) PortalTone.Success else PortalTone.Danger,
                            )
                        }
                    }

                    val cp = data.optJSONObject("checkpoint")
                    if (!carer) {
                        PortalCard {
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text("门口核验码", style = MaterialTheme.typography.titleMedium)
                                StatusPill(
                                    if (cp != null && cp.optBoolean("active", false)) "已启用" else "未生成",
                                    if (cp != null && cp.optBoolean("active", false)) PortalTone.Success else PortalTone.Neutral,
                                )
                            }
                            if (qrBitmap != null) {
                                qrBitmap?.let { bmp ->
                                    Box(
                                        Modifier.fillMaxWidth().padding(vertical = 8.dp),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Surface(
                                            shape = RoundedCornerShape(12.dp),
                                            color = Color.White,
                                            modifier = Modifier.padding(4.dp),
                                        ) {
                                            Image(
                                                bitmap = bmp.asImageBitmap(),
                                                contentDescription = "门口核验二维码",
                                                modifier = Modifier.size(196.dp).padding(8.dp),
                                                contentScale = ContentScale.Fit,
                                            )
                                        }
                                    }
                                }
                            }
                            if (cp != null && cp.field("token").isNotBlank()) {
                                PortalInfoRow("核验口令", cp.field("token"))
                            }
                            Button(
                                onClick = ::issueCheckpoint,
                                enabled = !busy,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                PortalVectorIcon(PortalIconKind.ShieldCheck, MaterialTheme.colorScheme.onPrimary, size = 16.dp)
                                Spacer(Modifier.width(6.dp))
                                Text(if (cp == null) "生成门口核验码" else "重新生成门口核验码")
                            }
                        }
                    } else if (data.optBoolean("canCheckIn", false)) {
                        PortalCard {
                            Text("登记到场核验与现场拍照", style = MaterialTheme.typography.titleMedium)
                            OutlinedTextField(
                                value = tokenInput,
                                onValueChange = { tokenInput = it },
                                label = { Text("门口核验口令") },
                                singleLine = true,
                                enabled = !busy,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            OutlinedTextField(
                                value = noteInput,
                                onValueChange = { if (it.length <= 400) noteInput = it },
                                label = { Text("到场情况说明（选填）") },
                                minLines = 2,
                                enabled = !busy,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            OutlinedButton(
                                onClick = { photoPicker.launch("image/*") },
                                enabled = !busy,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                PortalVectorIcon(PortalIconKind.Image, MaterialTheme.colorScheme.primary, size = 16.dp)
                                Spacer(Modifier.width(6.dp))
                                Text(if (pickedPhotoUri == null) "选择现场核验照片" else "已选好现场照片，点击可更换")
                            }
                            Button(
                                onClick = ::submitCheckIn,
                                enabled = !busy,
                                modifier = Modifier.fillMaxWidth().height(46.dp),
                            ) { Text("提交到场核验") }
                        }
                    }

                    val proofs = data.optJSONArray("proofs")?.entries().orEmpty()
                    Text("到场履约存证记录（${proofs.size}）", style = MaterialTheme.typography.titleMedium)
                    if (proofs.isEmpty()) {
                        PortalEmptyCard("暂未登记到场核验凭据。")
                    } else {
                        proofs.forEach { proof ->
                            val proofId = proof.optLong("id")
                            val hasPhoto = proof.optBoolean("hasPhoto", false)
                            var photoBitmap by remember(taskId, proofId, reload) { mutableStateOf<Bitmap?>(null) }
                            LaunchedEffect(taskId, proofId, hasPhoto, reload) {
                                if (hasPhoto) {
                                    photoBitmap = runCatching { api.careVisitPhoto(taskId, proofId, carer) }.getOrNull()
                                }
                            }
                            PortalCard {
                                Row(
                                    Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text("第 ${proof.optInt("seq")} 条 · ${proof.field("carerName")}", style = MaterialTheme.typography.titleSmall)
                                    Text(
                                        proof.field("visitedAt"),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                if (proof.field("note").isNotBlank()) PortalInfoRow("到场备注", proof.field("note"))
                                if (!proof.isNull("latitude") && !proof.isNull("longitude")) {
                                    val acc = if (proof.isNull("accuracy")) "" else "（误差约 ${proof.optInt("accuracy")} 米）"
                                    PortalInfoRow("位置坐标", "${proof.field("latitude")}, ${proof.field("longitude")}$acc")
                                }
                                if (proof.field("entryHash").isNotBlank()) {
                                    PortalInfoRow("存证摘要", proof.field("entryHash").take(18) + "…")
                                }
                                photoBitmap?.let { bmp ->
                                    Image(
                                        bitmap = bmp.asImageBitmap(),
                                        contentDescription = "到场现场核验照片",
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(max = 220.dp)
                                            .clip(RoundedCornerShape(10.dp))
                                            .clickable { previewPhoto = "第 ${proof.optInt("seq")} 次到场照片" to bmp },
                                        contentScale = ContentScale.Crop,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    previewPhoto?.let { (caption, bmp) ->
        Dialog(onDismissRequest = { previewPhoto = null }) {
            Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surface) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(caption, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Image(
                        bitmap = bmp.asImageBitmap(),
                        contentDescription = caption,
                        modifier = Modifier.fillMaxWidth().heightIn(max = 420.dp),
                        contentScale = ContentScale.Fit,
                    )
                    TextButton(
                        onClick = { previewPhoto = null },
                        modifier = Modifier.align(Alignment.End),
                    ) { Text("关闭") }
                }
            }
        }
    }
}
